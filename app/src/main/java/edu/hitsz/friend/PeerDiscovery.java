package edu.hitsz.friend;

/**
 * @brief 局域网发现层的最小接口，由 {@code platform/LanDiscovery} 实现。
 * <p>
 * 抽象出来是为了让 {@link FriendSyncService} 能被 JVM 单测驱动：
 * 测试里塞一个"立刻报告某个 Peer"的假发现层，就能把握手、合并、落库整条链路跑完，
 * 不需要真的开 mDNS。
 */
public interface PeerDiscovery {

    /**
     * @brief 开始注册本机服务并发现他人。
     *
     * @param nickname 本机昵称，会随广播发出去，供对方列表显示
     * @param port     本机监听的 TCP 端口
     * @param callback 发现结果回调，全部在系统回调线程
     */
    void start(String nickname, int port, Callback callback);

    /**
     * @brief 停止发现并注销服务。可重复调用。
     */
    void stop();

    /**
     * @brief 发现回调。
     */
    interface Callback {

        /**
         * @brief 发现一台开着好友页的设备。
         *
         * @param peer 对端信息
         */
        void onPeerFound(Peer peer);

        /**
         * @brief 某台设备从广播里消失。
         *
         * @param deviceId 设备标识
         */
        void onPeerLost(String deviceId);

        /**
         * @brief 发现层出错（注册失败、权限被拒等）。
         *
         * @param message 人话描述
         */
        void onDiscoveryError(String message);

        /**
         * @brief 发现过程的进展（注册成功、搜索已开始、发现 N 个服务…）。
         * <p>
         * 存在的理由：mDNS 失败时往往<b>不报错</b>，只是永远没结果。
         * 没有这串进展，用户看到的就只是「一直在搜」——分不清是没开始搜、
         * 搜到了解析不了、还是多播根本没通。
         * <p>
         * 给默认空实现，测试里的假发现层不必关心它。
         *
         * @param stage 人话描述
         */
        default void onDiscoveryProgress(String stage) {
            // 默认忽略。
        }
    }

    /**
     * @brief 一台被发现的设备：设备标识、昵称、地址、端口。
     * <p>
     * {@code deviceId} 来自服务注册的 TXT 记录，因此在建立 TCP 之前就能判断
     * 「该谁主动连」，不必先连上再协商。
     */
    final class Peer {

        private final String deviceId;
        private final String nickname;
        private final String host;
        private final int port;

        /**
         * @brief 构造一台对端设备。
         *
         * @param deviceId 设备标识
         * @param nickname 昵称
         * @param host     地址
         * @param port     端口
         */
        public Peer(String deviceId, String nickname, String host, int port) {
            this.deviceId = deviceId == null ? "" : deviceId;
            this.nickname = nickname == null ? "" : nickname;
            this.host = host == null ? "" : host;
            this.port = port;
        }

        public String deviceId() {
            return deviceId;
        }

        public String nickname() {
            return nickname;
        }

        public String host() {
            return host;
        }

        public int port() {
            return port;
        }
    }
}
