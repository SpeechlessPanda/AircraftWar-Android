package edu.hitsz.battle;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * @brief 联机对战客户端：建连、收发、把报文翻译成回调。
 * <p>
 * <b>三条线程，职责严格分开</b>：
 * <pre>
 * 连接线程  建连（5 秒超时）→ 拉起读线程与写线程 → 回调 onConnected
 * 读线程    readLine() → 分派 → BattleListener（界面层自己 post 回主线程）
 * 写线程    queue.take() → println
 * </pre>
 * <p>
 * 为什么发送要单独的写线程、而不是在 {@code onFrame()} 里直接 {@code println}：
 * 绘制线程每帧都要推进游戏，而 {@code println} 在 socket 缓冲区满或网络卡住时
 * <b>会阻塞</b>。一旦它卡在绘制线程上，画面立刻定住。用队列隔开后，
 * 发送再慢也只影响自己那条线程，帧率不受牵连。
 * <p>
 * 本类不 import 任何 Android 类型，因此可以进 JVM 单测。
 */
public final class BattleClient {

    /** @brief 建连超时（毫秒）。局域网 RTT 只有 1–2ms，5 秒足够，超时说明服务器没开。 */
    private static final int CONNECT_TIMEOUT_MILLIS = 5000;

    /** @brief 主动退出时给 TCP 栈推送报文的时间（毫秒）。 */
    private static final int LEAVE_FLUSH_MILLIS = 150;

    private final String host;
    private final int port;
    private final BattleListener listener;
    /** @brief 待发报文队列：绘制线程只入队，绝不阻塞。 */
    private final LinkedBlockingQueue<String> outbox = new LinkedBlockingQueue<>();

    private volatile boolean running;
    /** @brief 主动关闭中：此时读线程退出不再报「连接断开」。 */
    private volatile boolean closing;
    private volatile Socket socket;
    private volatile PrintWriter out;
    private BufferedReader in;

    /**
     * @brief 创建客户端，尚未建连。
     *
     * @param host     服务端地址
     * @param port     服务端端口
     * @param listener 回调，所有方法在网络线程上被调用
     */
    public BattleClient(String host, int port, BattleListener listener) {
        this.host = host;
        this.port = port;
        this.listener = listener;
    }

    // ***********************
    // 连接与关闭
    // ***********************

    /**
     * @brief 异步建连。
     * <p>
     * 不阻塞调用方：主线程调用它之后界面仍然能响应。建连结果通过
     * {@link BattleListener#onConnected()} 或 {@link BattleListener#onError} 返回。
     * 重复调用（例如失败后重试）是安全的。
     */
    public void connect() {
        if (running) {
            return;
        }
        running = true;
        closing = false;
        Thread thread = new Thread(this::doConnect, "battle-connect");
        thread.setDaemon(true);
        thread.start();
    }

    private void doConnect() {
        Socket candidate = new Socket();
        try {
            // 显式超时：默认是无限等待，服务器没开时界面会永远停在「连接中」。
            candidate.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MILLIS);
            candidate.setTcpNoDelay(true);
            socket = candidate;
            out = new PrintWriter(new OutputStreamWriter(
                    candidate.getOutputStream(), StandardCharsets.UTF_8), true);
            in = new BufferedReader(new InputStreamReader(
                    candidate.getInputStream(), StandardCharsets.UTF_8));
            startWriter();
            startReader();
            listener.onConnected();
        } catch (IOException e) {
            running = false;
            closeQuietly(candidate);
            if (!closing) {
                listener.onError("CONNECT_FAILED",
                        "连不上 " + host + ":" + port + "，请确认对方已开房、两台手机在同一个 WiFi");
            }
        }
    }

    /**
     * @brief 是否已连上服务端。
     *
     * @return {@code true} 表示连接可用
     */
    public boolean isConnected() {
        return running && socket != null && !socket.isClosed();
    }

    /**
     * @brief 主动退出房间并关闭连接。
     * <p>
     * 先发一帧 {@code LEAVE} 让服务端立刻通知对端（判胜），再关 socket。
     * 关闭动作放到后台线程里做，避免主线程为了等 TCP 栈推送而卡住。
     */
    public void leave() {
        if (!running) {
            return;
        }
        closing = true;
        sendRaw(BattleProtocol.leave());
        Thread thread = new Thread(() -> {
            sleepQuietly(LEAVE_FLUSH_MILLIS);
            shutdown();
        }, "battle-leave");
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * @brief 直接关闭连接，不发任何报文。
     * <p>
     * 页面销毁时调用。对端会看到连接断开，由服务端判胜。
     */
    public void close() {
        closing = true;
        shutdown();
    }

    private void shutdown() {
        running = false;
        outbox.clear();
        closeQuietly(socket);
        socket = null;
        out = null;
    }

    // ***********************
    // 发送（全部非阻塞）
    // ***********************

    /**
     * @brief 建房。
     *
     * @param name       房主名字
     * @param difficulty 难度
     */
    public void createRoom(String name, String difficulty) {
        enqueue(BattleProtocol.create(name, difficulty));
    }

    /**
     * @brief 加入房间。
     *
     * @param name 加入方名字
     * @param code 四位房间号
     */
    public void joinRoom(String name, String code) {
        enqueue(BattleProtocol.join(name, code));
    }

    /**
     * @brief 准备 / 取消准备。
     *
     * @param value {@code true} 表示准备
     */
    public void setReady(boolean value) {
        enqueue(BattleProtocol.ready(value));
    }

    /**
     * @brief 上报本方分数。
     *
     * @param score 当前分数
     */
    public void sendScore(int score) {
        enqueue(BattleProtocol.score(score));
    }

    /**
     * @brief 上报本方英雄机位置。
     *
     * @param position 本方英雄机位置
     */
    public void sendState(RivalPosition position) {
        enqueue(BattleProtocol.state(position));
    }

    /**
     * @brief 上报本方阵亡。
     *
     * @param score 最终分数
     */
    public void sendDead(int score) {
        enqueue(BattleProtocol.dead(score));
    }

    private void enqueue(String line) {
        if (!running) {
            return;
        }
        outbox.offer(line);
    }

    private void sendRaw(String line) {
        PrintWriter writer = out;
        if (writer == null) {
            return;
        }
        // PrintWriter 的 println 内部有锁，逐行原子，不会和写线程的报文交错。
        writer.println(line);
    }

    // ***********************
    // 线程
    // ***********************

    private void startWriter() {
        Thread thread = new Thread(() -> {
            while (running) {
                String line;
                try {
                    line = outbox.poll(200, TimeUnit.MILLISECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
                if (line == null) {
                    continue;
                }
                PrintWriter writer = out;
                if (writer == null) {
                    return;
                }
                writer.println(line);
                if (writer.checkError()) {
                    return;
                }
            }
        }, "battle-writer");
        thread.setDaemon(true);
        thread.start();
    }

    private void startReader() {
        Thread thread = new Thread(() -> {
            try {
                String line;
                while (running && (line = in.readLine()) != null) {
                    if (!line.trim().isEmpty()) {
                        dispatch(line);
                    }
                }
            } catch (IOException e) {
                // 连接被断开，走下面的统一处理，不在这里单独报错。
            }
            if (!closing && running) {
                running = false;
                listener.onError("DISCONNECTED", "与服务器的连接已断开");
            }
        }, "battle-reader");
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * @brief 把一行报文翻译成回调。
     * <p>
     * 整段包在 try/catch 里：一条格式异常的报文不该让读线程死掉，
     * 否则后面的分数与结算全部收不到，表现像「卡住」。
     *
     * @param line 一行报文
     */
    private void dispatch(String line) {
        try {
            Map<String, String> msg = BattleProtocol.parse(line);
            switch (BattleProtocol.type(msg)) {
                case BattleProtocol.TYPE_ROOM:
                    listener.onRoom(BattleProtocol.room(msg));
                    break;
                case BattleProtocol.TYPE_START:
                    listener.onStart(BattleProtocol.str(msg, "side"),
                            BattleProtocol.str(msg, "rival"),
                            BattleProtocol.str(msg, "diff"));
                    break;
                case BattleProtocol.TYPE_SCORE:
                    listener.onRivalScore(BattleProtocol.num(msg, "score", 0));
                    break;
                case BattleProtocol.TYPE_STATE:
                    listener.onRivalPosition(BattleProtocol.position(msg));
                    break;
                case BattleProtocol.TYPE_RESULT:
                    listener.onResult(BattleProtocol.result(msg));
                    break;
                case BattleProtocol.TYPE_CLOSED:
                    listener.onClosed();
                    break;
                case BattleProtocol.TYPE_ERROR:
                    listener.onError(BattleProtocol.str(msg, "code"),
                            BattleProtocol.str(msg, "msg"));
                    break;
                default:
                    break;
            }
        } catch (RuntimeException e) {
            // 坏报文只丢这一条，连接继续用。
            listener.onError("BAD_MESSAGE", "收到无法解析的报文：" + line);
        }
    }

    private static void closeQuietly(Socket target) {
        if (target == null) {
            return;
        }
        try {
            target.close();
        } catch (IOException ignored) {
            // 关闭失败没有补救动作。
        }
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
