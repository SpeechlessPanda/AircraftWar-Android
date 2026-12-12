package edu.hitsz.server;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.time.LocalTime;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * @brief 游戏服务端入口。
 * <p>
 * 一个 accept 循环 + 每连接一个读线程。收到一行报文后按 {@code type} 分派，
 * 其余职责都交给 {@link Room} 与 {@link RoomRegistry}。
 * <p>
 * 启动方式：
 * <pre>
 * ./gradlew :server:run          // 默认 8888
 * ./gradlew :server:run --args="9000"
 * </pre>
 * <p>
 * 服务端<b>不模拟游戏</b>：它不知道场上有几只敌机、不判碰撞、不算分。
 */
public final class BattleServer {

    /** @brief 默认端口，与实验指导书一致。 */
    private static final int DEFAULT_PORT = 8888;

    private final RoomRegistry registry = new RoomRegistry();
    private final AtomicInteger connectionSeq = new AtomicInteger();

    /**
     * @brief 程序入口。
     *
     * @param args 可选：第一个参数为端口号
     */
    public static void main(String[] args) {
        int port = DEFAULT_PORT;
        if (args.length > 0) {
            try {
                port = Integer.parseInt(args[0].trim());
            } catch (NumberFormatException e) {
                log("端口参数无法解析，使用默认 " + DEFAULT_PORT);
            }
        }
        new BattleServer().serve(port);
    }

    /**
     * @brief 监听并循环接受连接。
     *
     * @param port 监听端口
     */
    private void serve(int port) {
        log("战斗服务端启动，监听 0.0.0.0:" + port);
        try (ServerSocket server = new ServerSocket(port)) {
            while (true) {
                Socket socket = server.accept();
                int id = connectionSeq.incrementAndGet();
                ClientSession session = new ClientSession(id, socket);
                log("新连接 #" + id + " 来自 " + session.remote());
                Thread worker = new Thread(() -> handle(session), "conn-" + id);
                worker.setDaemon(true);
                worker.start();
            }
        } catch (IOException e) {
            log("服务端异常退出：" + e.getMessage());
        }
    }

    /**
     * @brief 一条连接的生命周期：不断读、分派，直到对端关闭。
     *
     * @param session 连接
     */
    private void handle(ClientSession session) {
        try {
            String line;
            while ((line = session.readLine()) != null) {
                if (line.trim().isEmpty()) {
                    continue;
                }
                dispatch(session, line);
            }
        } catch (IOException e) {
            log("连接 #" + session.id() + " 读异常：" + e.getMessage());
        } finally {
            log("连接 #" + session.id() + " 断开");
            Room room = session.room();
            if (room != null) {
                room.onLeave(session);
            }
            session.close();
        }
    }

    /**
     * @brief 按报文类型分派。
     *
     * @param session 发送方
     * @param line    原始报文，转发时原样送出
     */
    private void dispatch(ClientSession session, String line) {
        Map<String, String> msg = Protocol.parse(line);
        String type = Protocol.type(msg);
        switch (type) {
            case "CREATE":
                onCreate(session, msg);
                break;
            case "JOIN":
                onJoin(session, msg);
                break;
            case "READY":
                onReady(session, msg);
                break;
            case "SCORE":
                onScore(session, msg, line);
                break;
            case "STATE":
                forward(session, line);
                break;
            case "DEAD":
                onDead(session, msg);
                break;
            case "LEAVE":
                onLeave(session);
                break;
            default:
                session.send(Protocol.error("BAD_TYPE", "未知报文类型：" + type));
                break;
        }
    }

    private void onCreate(ClientSession session, Map<String, String> msg) {
        if (session.room() != null) {
            session.send(Protocol.error("ALREADY_IN_ROOM", "已在房间中"));
            return;
        }
        String name = Protocol.str(msg, "name");
        session.setName(name);
        String difficulty = normalizeDifficulty(Protocol.str(msg, "diff"));
        Room room = registry.create(session, difficulty);
        log("房间 " + room.code() + " 创建，房主=「" + name + "」，难度=" + difficulty
                + "，当前房间数=" + registry.size());
        room.publish();
    }

    private void onJoin(ClientSession session, Map<String, String> msg) {
        String code = Protocol.str(msg, "code");
        Room room = registry.find(code);
        if (room == null || room.state() == Room.CLOSED) {
            session.send(Protocol.error("NO_ROOM", "房间号不存在"));
            log("加入失败：房间 " + code + " 不存在");
            return;
        }
        String name = Protocol.str(msg, "name");
        session.setName(name);
        if (!room.join(session)) {
            session.send(Protocol.error("ROOM_FULL", "房间已满"));
            log("加入失败：房间 " + code + " 已满");
            return;
        }
        log("房间 " + code + " 加入，玩家=「" + name + "」");
    }

    private void onReady(ClientSession session, Map<String, String> msg) {
        Room room = session.room();
        if (room == null) {
            session.send(Protocol.error("NO_ROOM", "不在房间中"));
            return;
        }
        boolean ready = Protocol.bool(msg, "ready", true);
        session.setReady(ready);
        room.onReady(session, ready);
        log("房间 " + room.code() + " 准备状态："
                + session.name() + "=" + (ready ? "已准备" : "取消"));
    }

    /**
     * @brief 分数变化：先记到连接上，再转给对端。
     * <p>
     * 记录下来是为了断线判胜时能带出「对手最后一个分数」——
     * 只透传不记录的话，断线结算里对手分永远是 0。
     *
     * @param session 发送方
     * @param msg     已解析的报文
     * @param line    原始报文
     */
    private void onScore(ClientSession session, Map<String, String> msg, String line) {
        session.setScore(Protocol.num(msg, "score", session.score()));
        forward(session, line);
    }

    private void onDead(ClientSession session, Map<String, String> msg) {
        int score = Protocol.num(msg, "score", session.score());
        session.setScore(score);
        session.setDead(true);
        log("连接 #" + session.id() + "（" + session.name() + "）阵亡，分数=" + score);
        Room room = session.room();
        if (room != null) {
            room.onDead(session, score);
        }
    }

    /**
     * @brief 把报文原样转给对端。
     * <p>
     * {@code STATE} 里有敌机数组，服务端不解析——位置格式将来怎么改，
     * 服务端都不用动。
     *
     * @param session 发送方
     * @param line    原始报文
     */
    private void forward(ClientSession session, String line) {
        Room room = session.room();
        if (room != null) {
            room.forward(session, line);
        }
    }

    private void onLeave(ClientSession session) {
        Room room = session.room();
        if (room != null) {
            room.onLeave(session);
            session.bind(null);
        }
        session.close();
    }

    private static String normalizeDifficulty(String raw) {
        if (raw == null) {
            return "normal";
        }
        String value = raw.trim().toLowerCase();
        if ("easy".equals(value) || "hard".equals(value)) {
            return value;
        }
        return "normal";
    }

    private static void log(String message) {
        System.out.println("[" + LocalTime.now().withNano(0) + "] " + message);
    }
}
