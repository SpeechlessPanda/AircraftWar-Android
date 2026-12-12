package edu.hitsz.platform;

import java.io.IOException;

import edu.hitsz.server.BattleServer;

/**
 * @brief 房主模式：把服务端跑在本机进程里，并告诉界面对手该连哪个地址。
 * <p>
 * 与 {@link BattleConfigStore} 的分工：那个类管「去连谁」，本类管「别人连我」。
 * 两者都只在 {@code platform} 包里接触平台能力，{@code battle} 包保持零 Android 依赖。
 * <p>
 * <b>为什么先 bind 再 start</b>：房主点「开房」之后要立刻去连 {@code 127.0.0.1}，
 * 如果监听套接字还没 bind，回环连接会先撞 connection refused。{@code bind} 是同步的，
 * 失败（端口被占）会直接抛给调用方，界面能说人话；accept 循环才丢到后台线程。
 * <p>
 * <b>地址为什么需要探测</b>：房主开热点时本机是网关，但网关地址每台机器都不一样
 * （常见 192.168.43.1 / 192.168.137.1 / 172.20.10.1），不能像电脑那样写死。
 */
public final class HostServerRuntime {

    /** @brief 真正的服务端；内部自带线程，这里只负责起停。 */
    private final BattleServer server = new BattleServer();

    /** @brief 本次监听端口。 */
    private int port = BattleConfigStore.DEFAULT_PORT;
    /** @brief 探测到的本机局域网地址，探测失败为空串。 */
    private String lanAddress = "";

    /**
     * @brief 绑定端口并在后台开始接受连接。
     *
     * @param port 监听端口
     * @throws IOException 端口被占用或无权监听时抛出
     */
    public void start(int port) throws IOException {
        this.port = port;
        // bind 内部已经处理「重复 bind 先停旧的」，所以重复开房是安全的。
        server.bind(port);
        server.start();
        lanAddress = detectLanAddress();
    }

    /**
     * @brief 停服并释放端口。
     * <p>
     * 房主退出房间、返回首页、结算后都必须调一次：不停的话端口一直被占着，
     * 第二次开房会撞 {@code Address already in use}。
     */
    public void stop() {
        server.stop();
    }

    /**
     * @brief 服务端是否在监听。
     *
     * @return {@code true} 表示正在等对手连接
     */
    public boolean isRunning() {
        return server.isRunning();
    }

    /**
     * @brief 探测到的本机局域网地址。
     *
     * @return 形如 {@code 192.168.43.1}；取不到时为空串
     */
    public String lanAddress() {
        return lanAddress;
    }

    /**
     * @brief 本次监听端口。
     *
     * @return 端口号
     */
    public int port() {
        return port;
    }

    /**
     * @brief 挑一个「对手能连到」的 IPv4 私网地址。
     * <p>
     * 具体规则在 {@link LanAddress}：它同时服务于好友页（显示本机地址）与
     * 房主模式（告诉加入方连哪个地址）。两处必须共用同一份规则，否则会出现
     * 「房间页显示的地址和好友页显示的地址不一样」这种没法解释的现象。
     *
     * @return IPv4 地址字符串；一个都没有时为空串
     */
    private static String detectLanAddress() {
        return LanAddress.detect();
    }
}
