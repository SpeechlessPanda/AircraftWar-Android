package edu.hitsz.server;

/**
 * @brief 对战房间的状态机。
 * <p>
 * 一个房间最多两人：房主（host）与加入方（guest）。服务端<b>不模拟游戏</b>，
 * 房间只负责三件事：广播房间状态、把报文转给对端、裁决胜负。
 * <p>
 * 状态迁移：
 * <pre>
 * WAITING ──有人加入──► READY_CHECK ──双方准备──► PLAYING ──双方阵亡/断线──► CLOSED
 *    ▲                       │
 *    └────加入方退出──────────┘
 * </pre>
 * 所有公开方法都是 {@code synchronized}：广播与转发来自不同连接的读线程，
 * 没有锁会让「准备状态」和「结算」互相覆盖。
 */
public final class Room {

    /** @brief 只有房主，等待加入。 */
    public static final int WAITING = 0;
    /** @brief 两人已到齐，等待双方点准备。 */
    public static final int READY_CHECK = 1;
    /** @brief 已开局。 */
    public static final int PLAYING = 2;
    /** @brief 已销毁，不再接受任何报文。 */
    public static final int CLOSED = 3;

    private final String code;
    private final String difficulty;
    private final ClientSession host;
    /** @brief 房间销毁时回调，把房间号从注册表里摘掉。 */
    private final Runnable onClosed;

    private ClientSession guest;
    private boolean hostReady;
    private boolean guestReady;
    private boolean hostDead;
    private boolean guestDead;
    private int hostScore;
    private int guestScore;
    private int state = WAITING;
    private boolean closedHandled;

    /**
     * @brief 创建一个只有房主的房间。
     *
     * @param code       四位数房间号
     * @param difficulty 难度，由房主建房时选定
     * @param host       房主连接
     * @param onClosed   销毁回调
     */
    public Room(String code, String difficulty, ClientSession host, Runnable onClosed) {
        this.code = code;
        this.difficulty = difficulty;
        this.host = host;
        this.onClosed = onClosed;
        host.bind(this);
    }

    /**
     * @brief 把房间状态广播给房内所有人。
     * <p>
     * 全量广播而不是发增量事件：客户端只需要「照着这条报文重绘」，
     * 不需要自己维护状态机，少一半同步 bug。
     */
    public synchronized void publish() {
        publishLocked();
    }

    /**
     * @brief 加入方进房。
     *
     * @param session 加入方连接
     * @return {@code true} 表示加入成功；房间已满或已开局返回 {@code false}
     */
    public synchronized boolean join(ClientSession session) {
        if (state != WAITING || guest != null) {
            return false;
        }
        guest = session;
        session.bind(this);
        state = READY_CHECK;
        publishLocked();
        return true;
    }

    /**
     * @brief 某人点了准备或取消准备。
     * <p>
     * 状态变化后立刻广播；若双方都已准备则立即开局。
     *
     * @param session 操作者
     * @param value   {@code true} 表示准备，{@code false} 表示取消
     */
    public synchronized void onReady(ClientSession session, boolean value) {
        if (state != WAITING && state != READY_CHECK) {
            return;
        }
        if (session == host) {
            hostReady = value;
        } else if (session == guest) {
            guestReady = value;
        } else {
            return;
        }
        publishLocked();
        if (guest != null && hostReady && guestReady) {
            startLocked();
        }
    }

    /**
     * @brief 把一行报文转发给对端。
     * <p>
     * {@code SCORE} 与 {@code STATE} 都走这里，服务端不解析内容。
     *
     * @param from 发送方
     * @param raw  原始报文
     */
    public synchronized void forward(ClientSession from, String raw) {
        if (state != PLAYING) {
            return;
        }
        ClientSession to = peerOf(from);
        if (to != null) {
            to.send(raw);
        }
    }

    /**
     * @brief 某人阵亡。双方都阵亡时立即结算。
     *
     * @param session 阵亡方
     * @param value   该方最终分数
     */
    public synchronized void onDead(ClientSession session, int value) {
        if (state != PLAYING) {
            return;
        }
        if (session == host) {
            hostDead = true;
            hostScore = value;
        } else if (session == guest) {
            guestDead = true;
            guestScore = value;
        } else {
            return;
        }
        if (hostDead && guestDead) {
            settleLocked();
        }
    }

    /**
     * @brief 某人离开（主动退出或连接断开）。
     * <p>
     * 三种情况分开处理：<br>
     * ① 对局中离开 → 对端判胜，房间销毁；<br>
     * ② 房主在未开局时离开 → 房间销毁，通知加入方；<br>
     * ③ 加入方在未开局时离开 → 房间回到等待，房主可继续等。
     *
     * @param session 离开方
     */
    public synchronized void onLeave(ClientSession session) {
        if (state == CLOSED) {
            return;
        }
        if (state == PLAYING) {
            ClientSession other = peerOf(session);
            if (other != null && !other.isDead()) {
                other.send(Protocol.result(true, other.score(), session.score(), "rival_left"));
            }
            closeLocked();
            return;
        }
        if (session == host) {
            if (guest != null) {
                guest.send(Protocol.closed());
            }
            closeLocked();
            return;
        }
        if (session != guest) {
            return;
        }
        session.bind(null);
        guest = null;
        guestReady = false;
        guestDead = false;
        guestScore = 0;
        state = WAITING;
        publishLocked();
    }

    public String code() {
        return code;
    }

    public String difficulty() {
        return difficulty;
    }

    public synchronized int state() {
        return state;
    }

    public ClientSession host() {
        return host;
    }

    public synchronized ClientSession guest() {
        return guest;
    }

    // ***********************
    // 内部实现（调用方必须已持有锁）
    // ***********************

    private void publishLocked() {
        if (state == CLOSED) {
            return;
        }
        host.send(Protocol.room(code, difficulty, nameOf(host), hostReady, nameOf(guest), guestReady, "A"));
        if (guest != null) {
            guest.send(Protocol.room(code, difficulty, nameOf(host), hostReady, nameOf(guest), guestReady, "B"));
        }
    }

    private void startLocked() {
        state = PLAYING;
        host.send(Protocol.start("A", nameOf(guest), difficulty));
        guest.send(Protocol.start("B", nameOf(host), difficulty));
    }

    private void settleLocked() {
        boolean draw = hostScore == guestScore;
        String reason = draw ? "draw" : "both_dead";
        host.send(Protocol.result(!draw && hostScore > guestScore, hostScore, guestScore, reason));
        if (guest != null) {
            guest.send(Protocol.result(!draw && guestScore > hostScore, guestScore, hostScore, reason));
        }
        closeLocked();
    }

    private void closeLocked() {
        if (closedHandled) {
            return;
        }
        closedHandled = true;
        state = CLOSED;
        // 先摘房间号，再关连接：读线程随后会进 onLeave，必须已经是 CLOSED。
        onClosed.run();
        host.close();
        if (guest != null) {
            guest.close();
        }
    }

    private ClientSession peerOf(ClientSession session) {
        if (session == host) {
            return guest;
        }
        if (session == guest) {
            return host;
        }
        return null;
    }

    private static String nameOf(ClientSession session) {
        if (session == null) {
            return "";
        }
        String name = session.name();
        return name == null || name.isEmpty() ? "玩家" : name;
    }
}
