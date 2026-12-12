package edu.hitsz.server;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * @brief 一条客户端连接。
 * <p>
 * 持有 socket、读写流、玩家名、阵营与所在房间。读由一个专门的线程在
 * {@link BattleServer#handle} 里循环，写则可能来自多个线程
 * （房间广播、分数转发），因此 {@link #send} 内部加锁，
 * 保证一行报文不会被另一行截断。
 */
public final class ClientSession {

    private final int id;
    private final Socket socket;
    private final BufferedReader in;
    private final PrintWriter out;

    private volatile String name = "";
    private volatile boolean ready;
    private volatile boolean dead;
    private volatile int score;
    private volatile Room room;

    /**
     * @brief 包装一个已建立的连接。
     *
     * @param id     连接序号，仅用于日志
     * @param socket 已 accept 的 socket
     * @throws IOException 取流失败时抛出
     */
    public ClientSession(int id, Socket socket) throws IOException {
        this.id = id;
        this.socket = socket;
        this.in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
        this.out = new PrintWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true);
    }

    /**
     * @brief 读一行报文，阻塞直到有数据、或对端关闭。
     *
     * @return 一行内容；对端关闭时返回 {@code null}
     * @throws IOException 连接异常时抛出
     */
    public String readLine() throws IOException {
        return in.readLine();
    }

    /**
     * @brief 发一行报文。
     * <p>
     * 加锁是因为广播与转发可能并发：两行内容交错会让对端解析出半截 JSON。
     *
     * @param json 一行报文，{@code null} 时忽略
     */
    public void send(String json) {
        if (json == null) {
            return;
        }
        synchronized (this) {
            out.println(json);
        }
    }

    /**
     * @brief 关闭底层连接，释放读线程。
     */
    public void close() {
        try {
            socket.close();
        } catch (IOException ignored) {
            // 关闭失败没有补救动作，忽略。
        }
    }

    public int id() {
        return id;
    }

    public String remote() {
        return String.valueOf(socket.getRemoteSocketAddress());
    }

    public String name() {
        return name;
    }

    public void setName(String name) {
        this.name = name == null ? "" : name;
    }

    public boolean ready() {
        return ready;
    }

    public void setReady(boolean ready) {
        this.ready = ready;
    }

    public boolean isDead() {
        return dead;
    }

    public void setDead(boolean dead) {
        this.dead = dead;
    }

    public int score() {
        return score;
    }

    public void setScore(int score) {
        this.score = score;
    }

    public Room room() {
        return room;
    }

    public void bind(Room room) {
        this.room = room;
    }
}
