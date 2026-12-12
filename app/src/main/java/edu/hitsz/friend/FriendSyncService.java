package edu.hitsz.friend;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.List;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * @brief 好友同步的编排：监听入站、按需出站、握手、交换快照、落库。
 * <p>
 * 三条设计约束（改之前先看这里）：
 * <ol>
 *   <li><b>谁主动连</b>：本次进页面，谁先发现谁就发起，同一对只连一次
 *       （见 {@code syncedPeers}）。原来约定「字典序小的一方发起」，但那条约定
 *       在「一方页面一直开着、另一方重新进页面」时会死锁：老页面早已发现过对方、
 *       不再重复上报，新页面又不发起，两边都不动，只能靠用户手点。</li>
 *   <li><b>校验码在被连方校验</b>：发起方把对方屏幕上那四位数字放进 hello，
 *       被连方比对自己的校验码。它防的是"同一局域网里连错了人"，不是攻击。</li>
 *   <li><b>连接是短命的</b>：交换完就断，不做保活。所以"刷新纪录就推送"只在
 *       双方恰好都开着页面时成立，没连着的时候由下次同步补齐。</li>
 * </ol>
 * <p>
 * 本类不 import 任何 Android 类型：发现层与存储都通过接口注入，
 * 因此可以用假发现层 + 内存存储在 JVM 单测里跑完整条链路。
 */
public final class FriendSyncService {

    /** @brief 监听端口。固定值：手动输地址的兜底路径只有 IP，没法知道动态端口。 */
    public static final int PORT = 8899;

    /** @brief 等握手回应的超时。 */
    private static final int HANDSHAKE_TIMEOUT_MILLIS = 3000;
    /** @brief 等快照的超时。 */
    private static final int SYNC_TIMEOUT_MILLIS = 10000;
    /** @brief 主动关闭前留给 TCP 把最后一行推出去的时间。 */
    private static final int FLUSH_MILLIS = 120;
    /** @brief 同时进行的连接上限，避免热点下把对方打满。 */
    private static final int MAX_CONCURRENT = 4;

    /** @brief 队列里的"连接已断"标记，与正常报文区分。 */
    private static final Object CLOSED = new Object();

    /**
     * @brief 本机三模式最高分的来源。
     */
    public interface ScoreSource {

        /**
         * @brief 读本机三个模式的历史最高分。
         *
         * @return 分数列表，可以为空
         */
        List<FriendScore> load();
    }

    /**
     * @brief 同步结果回调，全部在网络线程上触发，界面需自行 post 回主线程。
     */
    public interface Listener {

        /**
         * @brief 与某人成功交换并落库。
         *
         * @param deviceId 设备标识
         * @param nickname 昵称
         */
        void onSynced(String deviceId, String nickname);

        /**
         * @brief 对方拒绝（校验码不对 / 忙）。
         *
         * @param deviceId 设备标识
         * @param error    原因
         */
        void onRejected(String deviceId, String error);

        /**
         * @brief 连接或协议失败。
         *
         * @param message 人话描述
         */
        void onFailed(String message);

        /**
         * @brief 广播里发现了一台设备（无论最终由谁发起连接都上报一次）。
         * <p>
         * 界面靠它把对方昵称放进「发现」列表，{@code host} 用于手动点击连接。
         *
         * @param deviceId 设备标识
         * @param nickname 昵称
         * @param host     对方地址
         */
        void onPeerFound(String deviceId, String nickname, String host);

        /**
         * @brief 发现过程的进展（搜索已开始、发现 N 个服务、解析失败…）。
         * <p>
         * 界面把它当作「卡在哪一步」的唯一线索——mDNS 失败通常不报错，
         * 只是永远没结果。给默认空实现，测试里的假发现层不必关心。
         *
         * @param stage 人话描述
         */
        default void onDiscoveryProgress(String stage) {
            // 默认忽略。
        }
    }

    private final String deviceId;
    private final String nickname;
    private final String checkCode;
    private final FriendSink sink;

    /**
     * @brief 本次进页面后已经同步成功的好友。
     * <p>
     * 只用于「同一次页面会话内别反复连同一个好友」——离开页面这个对象就没了，
     * 下次进来会重新自动同步一次，正好满足「打完一局回来看最新成绩」。
     * 用并发集合：出站线程与入站线程都会写。
     */
    private final Set<String> syncedPeers = ConcurrentHashMap.newKeySet();
    private final ScoreSource scoreSource;
    private final PeerDiscovery discovery;
    private final Listener listener;

    /** @brief 正在连接的地址，用于去重与限流。 */
    private final Set<String> inFlight = ConcurrentHashMap.newKeySet();

    private volatile ServerSocket server;
    private volatile boolean running;

    /**
     * @brief 创建同步服务。
     *
     * @param deviceId    本机设备标识
     * @param nickname    本机昵称
     * @param checkCode   本机当前四位校验码，别人要输对这个才能连进来
     * @param sink        好友存储
     * @param scoreSource 本机最高分来源
     * @param discovery   发现层
     * @param listener    结果回调
     */
    public FriendSyncService(String deviceId, String nickname, String checkCode,
                             FriendSink sink, ScoreSource scoreSource,
                             PeerDiscovery discovery, Listener listener) {
        this.deviceId = deviceId == null ? "" : deviceId;
        this.nickname = nickname == null ? "" : nickname;
        this.checkCode = checkCode == null ? "" : checkCode;
        this.sink = sink;
        this.scoreSource = scoreSource;
        this.discovery = discovery;
        this.listener = listener;
    }

    /**
     * @brief 开始监听并启动发现。
     *
     * @param port 监听端口
     * @throws IOException 端口被占用时抛出（界面据此提示"端口被占"）
     */
    public void start(int port) throws IOException {
        if (running) {
            return;
        }
        server = new ServerSocket(port);
        running = true;
        Thread acceptor = new Thread(this::acceptLoop, "friend-accept");
        acceptor.setDaemon(true);
        acceptor.start();

        discovery.start(nickname, port, new PeerDiscovery.Callback() {
            @Override
            public void onPeerFound(PeerDiscovery.Peer peer) {
                maybeConnect(peer);
            }

            @Override
            public void onPeerLost(String lostDeviceId) {
                // 对方关掉页面不影响已同步的数据，无需处理。
            }

            @Override
            public void onDiscoveryError(String message) {
                listener.onFailed(message);
            }

            @Override
            public void onDiscoveryProgress(String stage) {
                // 原样往上传，本层不解释文案。
                listener.onDiscoveryProgress(stage);
            }
        });
    }

    /**
     * @brief 停止监听与发现。可重复调用。
     */
    public void stop() {
        running = false;
        ServerSocket local = server;
        server = null;
        if (local != null) {
            try {
                local.close();
            } catch (IOException ignored) {
                // 关闭失败没有补救动作，忽略。
            }
        }
        discovery.stop();
    }

    /**
     * @brief 手动连一个地址（发现失败时的兜底路径）。
     *
     * @param host 对方地址
     * @param port 对方端口
     */
    public void connectTo(String host, int port, String peerCode) {
        if (!running) {
            return;
        }
        String code = peerCode == null ? "" : peerCode.trim();
        Thread worker = new Thread(() -> outbound(host, port, "", code), "friend-manual");
        worker.setDaemon(true);
        worker.start();
    }

    // ***********************
    // 出站
    // ***********************

    /**
     * @brief 发现到一台设备后判断该不该由本机发起连接。
     *
     * @param peer 对端
     */
    private void maybeConnect(PeerDiscovery.Peer peer) {
        if (peer == null || peer.host().isEmpty() || peer.deviceId().isEmpty()) {
            return;
        }
        if (deviceId.equals(peer.deviceId())) {
            return;
        }
        // 先上报给界面：不管最后由谁发起连接，对方都该出现在「发现」列表里。
        listener.onPeerFound(peer.deviceId(), peer.nickname(), peer.host());
        // 只对「已是好友」的设备自动连：加过一次就不用再输校验码（对端有同样的白名单判断）。
        // 陌生设备不自动连——握手要出示对方屏幕上的四位码，自动连必然被判 bad_code。
        if (sink.find(peer.deviceId()) == null) {
            return;
        }
        // 本次进页面已经和它同步过就不再连：mDNS 会周期性重复回调同一服务，
        // 不去重会变成每隔几秒连一次。
        //
        // 这里<b>不再</b>用「字典序小的一方发起」来决定谁开火。那条约定基于
        // 「双方同时发现对方」，但它有个会死锁的场景：A 的页面一直开着、B 重新
        // 进页面时，A 早就发现过 B（广播去重集合里有记录，B 重新上线不会再次上报），
        // 而 B 若字典序较大又不发起 —— 两边都不动，只能靠用户手点一下。
        // 现在改成「谁在本次会话里先发现谁就连」，双连也是幂等的（各自只更新
        // 对方那份数据），用 syncedPeers 保证同一对只连一次。
        if (syncedPeers.contains(peer.deviceId())) {
            return;
        }
        Thread worker = new Thread(
                () -> outbound(peer.host(), peer.port(), peer.deviceId(), ""), "friend-out");
        worker.setDaemon(true);
        worker.start();
    }

    /**
     * @brief 主动建立一条连接并完成交换。
     *
     * @param host     对方地址
     * @param port     对方端口
     * @param expectId 期望的设备标识，手动路径传空串
     */
    private void outbound(String host, int port, String expectId, String peerCode) {
        if (inFlight.size() >= MAX_CONCURRENT || !inFlight.add(host)) {
            return;
        }
        FriendLink link = null;
        try {
            link = FriendLink.connect(host, port, 0);
            link.setReadTimeout(HANDSHAKE_TIMEOUT_MILLIS);
            BlockingQueue<Object> inbox = new LinkedBlockingQueue<>();
            link.start(new QueueListener(inbox));

            // 这里必须发「对方屏幕上的校验码」，不是本机自己的码：
            // 对端收到后会拿它和自己的 checkCode 比对。发自己的码永远对不上，
            // 结果是每一次握手都被判 bad_code。
            link.send(FriendProtocol.hello(deviceId, nickname, peerCode));
            FriendProtocol.Msg ack = await(inbox, HANDSHAKE_TIMEOUT_MILLIS);
            if (ack == null || !FriendProtocol.T_ACK.equals(ack.type())) {
                listener.onFailed("对方没有回应握手");
                return;
            }
            if (!ack.ok()) {
                String error = ack.error().isEmpty() ? FriendProtocol.E_BAD_CODE : ack.error();
                listener.onRejected(ack.deviceId().isEmpty() ? expectId : ack.deviceId(), error);
                return;
            }

            // 握手通过：先把自己的快照发过去，再等对方的。
            link.setReadTimeout(SYNC_TIMEOUT_MILLIS);
            link.send(FriendProtocol.sync(deviceId, nickname, FriendTime.now(), loadScores()));
            FriendProtocol.Msg sync = await(inbox, SYNC_TIMEOUT_MILLIS);
            if (sync == null || !FriendProtocol.T_SYNC.equals(sync.type())) {
                listener.onFailed("对方没有发来成绩");
                return;
            }
            storeSnapshot(sync.deviceId(), sync.nickname(), sync.scores());
            listener.onSynced(sync.deviceId(), sync.nickname());
        } catch (IOException e) {
            listener.onFailed("连不上 " + host + "：" + e.getMessage());
        } finally {
            inFlight.remove(host);
            closeGracefully(link);
        }
    }

    // ***********************
    // 入站
    // ***********************

    private void acceptLoop() {
        while (running) {
            ServerSocket local = server;
            if (local == null) {
                return;
            }
            try {
                Socket socket = local.accept();
                Thread worker = new Thread(() -> inbound(socket), "friend-in");
                worker.setDaemon(true);
                worker.start();
            } catch (IOException e) {
                if (running) {
                    listener.onFailed("监听异常：" + e.getMessage());
                }
                return;
            }
        }
    }

    /**
     * @brief 处理一条入站连接：验码、回 ack、双向交换快照。
     *
     * @param socket 已 accept 的 socket
     */
    private void inbound(Socket socket) {
        FriendLink link = null;
        try {
            link = FriendLink.of(socket);
            link.setReadTimeout(HANDSHAKE_TIMEOUT_MILLIS);
            BlockingQueue<Object> inbox = new LinkedBlockingQueue<>();
            link.start(new QueueListener(inbox));

            FriendProtocol.Msg hello = await(inbox, HANDSHAKE_TIMEOUT_MILLIS);
            if (hello == null || !FriendProtocol.T_HELLO.equals(hello.type())) {
                return;
            }
            // 已是好友的设备不再校验码：加过一次就记住，之后进好友页就自动同步。
            // 代价是「知道 deviceId 就能拉走成绩」——deviceId 在 mDNS 广播里是公开的；
            // 但成绩本身不是敏感数据，这个取舍换掉的是「每次都要念四位数字」。
            boolean knownFriend = sink.find(hello.deviceId()) != null;
            if (!knownFriend && (checkCode.isEmpty() || !checkCode.equals(hello.code()))) {
                link.send(FriendProtocol.ack(deviceId, nickname, false, FriendProtocol.E_BAD_CODE));
                flushDelay();
                listener.onRejected(hello.deviceId(), FriendProtocol.E_BAD_CODE);
                return;
            }
            link.send(FriendProtocol.ack(deviceId, nickname, true, ""));
            link.setReadTimeout(SYNC_TIMEOUT_MILLIS);
            link.send(FriendProtocol.sync(deviceId, nickname, FriendTime.now(), loadScores()));

            FriendProtocol.Msg sync = await(inbox, SYNC_TIMEOUT_MILLIS);
            if (sync == null || !FriendProtocol.T_SYNC.equals(sync.type())) {
                return;
            }
            String peerName = sync.nickname().isEmpty() ? hello.nickname() : sync.nickname();
            storeSnapshot(hello.deviceId(), peerName, sync.scores());
            listener.onSynced(hello.deviceId(), peerName);
        } catch (IOException e) {
            listener.onFailed("接入异常：" + e.getMessage());
        } finally {
            closeGracefully(link);
        }
    }

    // ***********************
    // 内部
    // ***********************

    /**
     * @brief 把收到的快照合并进本地，并刷新好友的同步时间。
     *
     * @param peerId   对端设备标识
     * @param peerName 对端昵称
     * @param incoming 收到的快照
     */
    private void storeSnapshot(String peerId, String peerName, List<FriendScore> incoming) {
        if (peerId == null || peerId.isEmpty() || deviceId.equals(peerId)) {
            return;
        }
        // 以收到的快照为准：传 null 表示不保留本地旧值。
        // 这样对方在本机删掉某条高分后，同步过来这边也会跟着降/消失，
        // 而不是被「取较大」挡回旧分数。
        sink.replaceScores(peerId, FriendScoreMerger.mergeAll(null, incoming));
        // 记下来：本次进页面已经和它同步过，别再自动连第二遍。
        syncedPeers.add(peerId);
        Friend existing = sink.find(peerId);
        String now = FriendTime.now();
        String addedAt = existing == null ? now : existing.addedAt();
        String name = peerName == null || peerName.isEmpty()
                ? (existing == null ? "" : existing.nickname())
                : peerName;
        sink.save(new Friend(peerId, name, addedAt, now));
    }

    private List<FriendScore> loadScores() {
        List<FriendScore> scores = scoreSource.load();
        return scores == null ? new java.util.ArrayList<FriendScore>() : scores;
    }

    /**
     * @brief 等队列里的下一条消息。
     *
     * @param inbox   消息队列
     * @param timeout 超时毫秒
     * @return 解析后的报文；超时或连接断开时返回 {@code null}
     */
    private static FriendProtocol.Msg await(BlockingQueue<Object> inbox, int timeout) {
        try {
            Object item = inbox.poll(timeout, TimeUnit.MILLISECONDS);
            return item instanceof FriendProtocol.Msg ? (FriendProtocol.Msg) item : null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    /**
     * @brief 关闭前等一小会儿，让对方把最后一行读完。
     * <p>
     * 与实验五 {@code BattleClient} 的 LEAVE_FLUSH_MILLIS 同一思路：
     * 立刻 close 有可能让对端把「校验码错误」读成「连接被重置」。
     */
    private static void flushDelay() {
        try {
            Thread.sleep(FLUSH_MILLIS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void closeGracefully(FriendLink link) {
        if (link == null) {
            return;
        }
        link.send(FriendProtocol.bye());
        flushDelay();
        link.close();
    }

    /**
     * @brief 把报文流变成阻塞队列，供流程代码"等下一步"。
     */
    private static final class QueueListener implements FriendLink.Listener {

        private final BlockingQueue<Object> inbox;

        QueueListener(BlockingQueue<Object> inbox) {
            this.inbox = inbox;
        }

        @Override
        public void onLine(String line) {
            FriendProtocol.Msg msg = FriendProtocol.parse(line);
            inbox.offer(msg == null ? CLOSED : msg);
        }

        @Override
        public void onClosed(String reason) {
            inbox.offer(CLOSED);
        }
    }
}
