package edu.hitsz.platform;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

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

    /** @brief 热点类网卡常见的名字前缀，用来在多个私网地址里挑出「别人能连的那个」。 */
    private static final String[] HOTSPOT_HINTS = {"ap", "softap", "wlan1", "swlan", "p2p"};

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
     * @brief 从本机网卡里挑一个「对手能连到」的 IPv4 私网地址。
     * <p>
     * 手机同时挂着移动数据与 WiFi 时会有多个私网地址，其中只有热点/WiFi 那个
     * 对同一局域网内的对手可见。策略是：先按网卡名认出热点（{@code ap0} /
     * {@code softap0} / {@code wlan1} 等），认不出再退回第一个私网地址。
     * <p>
     * 取不到不抛异常——界面会提示房主手动核对地址，而不是让开房整个失败。
     *
     * @return IPv4 地址字符串；一个都没有时为空串
     */
    private static String detectLanAddress() {
        List<String> private4 = new ArrayList<>();
        String hotspot = null;
        try {
            for (NetworkInterface nif : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!nif.isUp() || nif.isLoopback()) {
                    continue;
                }
                String name = nif.getName() == null ? "" : nif.getName().toLowerCase(Locale.ROOT);
                boolean hotspotLike = isHotspotLike(name);
                for (InetAddress address : Collections.list(nif.getInetAddresses())) {
                    if (!(address instanceof Inet4Address)
                            || address.isLoopbackAddress()
                            || !address.isSiteLocalAddress()) {
                        continue;
                    }
                    String ip = address.getHostAddress();
                    if (ip == null || ip.isEmpty()) {
                        continue;
                    }
                    private4.add(ip);
                    if (hotspotLike && hotspot == null) {
                        hotspot = ip;
                    }
                }
            }
        } catch (SocketException e) {
            // 网卡列表读不到时退回空串，由界面提示用户手动确认地址。
            return "";
        }
        if (hotspot != null) {
            return hotspot;
        }
        return private4.isEmpty() ? "" : private4.get(0);
    }

    private static boolean isHotspotLike(String interfaceName) {
        for (String hint : HOTSPOT_HINTS) {
            if (interfaceName.startsWith(hint) || interfaceName.contains(hint)) {
                return true;
            }
        }
        return false;
    }
}
