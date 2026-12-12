package edu.hitsz.friend;

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * @brief 一条好友连接：建连、按行收发、超时关闭。
 * <p>
 * 与实验五的 {@code BattleClient} 用同一套三线程思路：读线程负责 {@code readLine}，
 * 写线程从队列取报文，调用方只入队、绝不阻塞。区别在于本类更简单——没有帧推进、
 * 没有位置同步，一问一答后即断。
 * <p>
 * 为什么发送要单独一条线程：{@code println} 在对端不读、缓冲区满时会阻塞。
 * 一旦它卡在界面线程或绘制线程上，页面立刻定住。
 * <p>
 * 本类不 import 任何 Android 类型，可以进 JVM 单测（用内存 socket 对或本地回环）。
 */
public final class FriendLink implements Closeable {

    /** @brief 建连超时（毫秒）。局域网内 5 秒足够；超时说明对方没开页面。 */
    private static final int CONNECT_TIMEOUT_MILLIS = 5000;
    /** @brief 默认读超时（毫秒）。等不到下一行就认为连接已死。 */
    private static final int READ_TIMEOUT_MILLIS = 10000;

    /**
     * @brief 链路事件回调，全部在网络线程上触发。
     * <p>
     * 界面层要自己 {@code post} 回主线程，与实验五的约定一致。
     */
    public interface Listener {

        /**
         * @brief 收到一行报文。
         *
         * @param line 一行 JSON
         */
        void onLine(String line);

        /**
         * @brief 连接已关闭（对方断开、读超时或本端主动关闭之外的原因）。
         *
         * @param reason 关闭原因
         */
        void onClosed(String reason);
    }

    private final Socket socket;
    private final BufferedReader in;
    private final PrintWriter out;
    /** @brief 待发报文队列：调用方只入队。 */
    private final LinkedBlockingQueue<String> outbox = new LinkedBlockingQueue<>();

    private volatile boolean running;
    /** @brief 本端主动关闭中：此时不再报「连接断开」。 */
    private volatile boolean closing;

    private FriendLink(Socket socket) throws IOException {
        this.socket = socket;
        socket.setTcpNoDelay(true);
        socket.setSoTimeout(READ_TIMEOUT_MILLIS);
        this.in = new BufferedReader(new InputStreamReader(
                socket.getInputStream(), StandardCharsets.UTF_8));
        this.out = new PrintWriter(new OutputStreamWriter(
                socket.getOutputStream(), StandardCharsets.UTF_8), true);
    }

    /**
     * @brief 主动连接对方。
     *
     * @param host          对方地址
     * @param port          对方监听端口
     * @param timeoutMillis 建连超时，{@code <= 0} 用默认值
     * @return 已连接但尚未启动读写的链路
     * @throws IOException 连不上或超时
     */
    public static FriendLink connect(String host, int port, int timeoutMillis) throws IOException {
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(host, port),
                    timeoutMillis > 0 ? timeoutMillis : CONNECT_TIMEOUT_MILLIS);
            return new FriendLink(socket);
        } catch (IOException e) {
            closeQuietly(socket);
            throw e;
        }
    }

    /**
     * @brief 包装一个已经被 {@code accept} 的 socket。
     *
     * @param socket 已连接的 socket
     * @return 链路
     * @throws IOException 取流失败
     */
    public static FriendLink of(Socket socket) throws IOException {
        return new FriendLink(socket);
    }

    /**
     * @brief 启动读写线程。
     *
     * @param listener 事件回调，可以为 {@code null}
     */
    public void start(Listener listener) {
        if (running) {
            return;
        }
        running = true;
        Thread writer = new Thread(this::writeLoop, "friend-writer");
        writer.setDaemon(true);
        writer.start();
        Thread reader = new Thread(() -> readLoop(listener), "friend-reader");
        reader.setDaemon(true);
        reader.start();
    }

    /**
     * @brief 把一行报文排进发送队列。
     *
     * @param line 一行 JSON，{@code null} 或已关闭时忽略
     */
    public void send(String line) {
        if (line != null && !line.isEmpty() && running) {
            outbox.offer(line);
        }
    }

    /**
     * @brief 调整读超时。
     * <p>
     * 握手只需要等几秒，等待快照可以等久一点，两者用同一个超时会有一头不合适。
     *
     * @param millis 毫秒，{@code <= 0} 表示不限
     */
    public void setReadTimeout(int millis) {
        try {
            socket.setSoTimeout(Math.max(0, millis));
        } catch (IOException ignored) {
            // 设置失败说明 socket 已关，后续读写会自己报错。
        }
    }

    /**
     * @brief 连接是否可用。
     *
     * @return {@code true} 表示还可以收发
     */
    public boolean isOpen() {
        return running && !socket.isClosed();
    }

    /**
     * @brief 对端地址，仅用于日志。
     *
     * @return 对端地址字符串
     */
    public String remote() {
        return String.valueOf(socket.getRemoteSocketAddress());
    }

    /**
     * @brief 关闭连接。可重复调用。
     */
    @Override
    public void close() {
        closing = true;
        running = false;
        closeQuietly(socket);
        // 唤醒可能阻塞在 take() 的写线程。
        outbox.offer("");
    }

    private void writeLoop() {
        try {
            while (running) {
                String line = outbox.take();
                if (!running || line.isEmpty()) {
                    return;
                }
                out.println(line);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void readLoop(Listener listener) {
        String reason = "closed";
        try {
            String line;
            while (running && (line = in.readLine()) != null) {
                if (line.isEmpty()) {
                    continue;
                }
                if (listener != null) {
                    listener.onLine(line);
                }
            }
        } catch (IOException e) {
            // 读超时或对端重置：都按连接结束处理，原因留给日志。
            reason = e.getMessage() == null ? "io" : e.getMessage();
        } finally {
            boolean notify = running && !closing;
            running = false;
            closeQuietly(socket);
            if (notify && listener != null) {
                listener.onClosed(reason);
            }
        }
    }

    private static void closeQuietly(Socket socket) {
        try {
            socket.close();
        } catch (IOException ignored) {
            // 关闭失败没有补救动作，忽略。
        }
    }
}
