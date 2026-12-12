package edu.hitsz.platform;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * @brief 本机局域网 IPv4 地址探测。
 * <p>
 * 手机常同时挂着移动数据、Wi-Fi 与热点，网卡列表里会出现多个私网地址，
 * 但「同一局域网内的对手能连到的」通常只有一个。策略是：先按网卡名认出
 * 热点/Wi-Fi（{@code ap0} / {@code softap0} / {@code wlan1} 等），认不出再
 * 退回第一个私网地址。
 * <p>
 * 抽成独立类的原因：两个功能都要用同一份逻辑——房主模式要告诉加入方
 * 「连我哪个地址」，好友页要显示「本机地址」供对方手动输入兜底。
 * 复制两份会导致两边认错网卡的规则慢慢跑偏。
 */
public final class LanAddress {

    /** @brief 热点类网卡常见的名字片段。 */
    private static final String[] HOTSPOT_HINTS = {"ap", "softap", "wlan1", "swlan", "p2p"};

    private LanAddress() {
    }

    /**
     * @brief 挑一个「对手能连到」的 IPv4 私网地址。
     * <p>
     * 取不到不抛异常——调用方据此在界面上提示用户手动核对，而不是让整个流程失败。
     *
     * @return 形如 {@code 192.168.43.1}；一个都没有时为空串
     */
    public static String detect() {
        List<String> privates = new ArrayList<>();
        String hotspot = "";
        try {
            for (NetworkInterface nif : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (nif == null || !nif.isUp() || nif.isLoopback()) {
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
                    privates.add(ip);
                    if (hotspotLike && hotspot.isEmpty()) {
                        hotspot = ip;
                    }
                }
            }
        } catch (SocketException e) {
            // 网卡列表读不到时退回空串，由界面提示用户手动确认地址。
            return "";
        }
        if (!hotspot.isEmpty()) {
            return hotspot;
        }
        return privates.isEmpty() ? "" : privates.get(0);
    }

    /**
     * @brief 本机全部私网 IPv4 地址，按网卡顺序。
     * <p>
     * 仅用于诊断：当 {@link #detect()} 挑错网卡（例如只显示出了移动数据的地址），
     * 把它打进日志就能看出到底有几张网卡、各自是什么。
     *
     * @return 地址列表，可能为空
     */
    public static List<String> detectAll() {
        List<String> all = new ArrayList<>();
        try {
            for (NetworkInterface nif : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (nif == null || !nif.isUp() || nif.isLoopback()) {
                    continue;
                }
                for (InetAddress address : Collections.list(nif.getInetAddresses())) {
                    if (!(address instanceof Inet4Address)
                            || address.isLoopbackAddress()
                            || !address.isSiteLocalAddress()) {
                        continue;
                    }
                    String ip = address.getHostAddress();
                    if (ip != null && !ip.isEmpty()) {
                        all.add(nif.getName() + ":" + ip);
                    }
                }
            }
        } catch (SocketException e) {
            return all;
        }
        return all;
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
