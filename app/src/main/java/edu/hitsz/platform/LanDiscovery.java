package edu.hitsz.platform;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.util.Log;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import edu.hitsz.friend.PeerDiscovery;

/**
 * @brief 局域网发现层：注册本机服务 + 发现他人（mDNS）。
 * <p>
 * 三个必须做对的点，错一个就表现为"列表永远是空的且不报错"：
 * <ol>
 *   <li><b>多播锁</b>：Android 为省电默认过滤多播包，不持有
 *       {@code MulticastLock} 就收不到别人的广播，而且不会有任何异常。</li>
 *   <li><b>服务名</b>：服务名有字符与长度限制，直接用中文昵称可能注册失败。
 *       所以服务名用设备短码，昵称放进 TXT 记录。</li>
 *   <li><b>设备标识提前拿到</b>：TXT 里带设备 ID，接收方在建立 TCP 之前就能
 *       判断"该谁主动连"，不必先连上再协商。</li>
 * </ol>
 * <p>
 * 本类只管发现，不做连接：拿到地址就交给 {@code FriendSyncService}。
 */
public final class LanDiscovery implements PeerDiscovery {

    private static final String TAG = "AircraftWar";

    /** @brief mDNS 服务类型，必须是 {@code _名称._协议} 形式。 */
    private static final String SERVICE_TYPE = "_aircraftwar._tcp";
    /** @brief TXT：昵称。 */
    private static final String TXT_NICKNAME = "nick";
    /** @brief TXT：设备标识。 */
    private static final String TXT_DEVICE_ID = "did";

    private final NsdManager nsdManager;
    private final WifiManager wifiManager;
    private final String deviceId;

    private NsdManager.RegistrationListener registrationListener;
    private NsdManager.DiscoveryListener discoveryListener;
    private WifiManager.MulticastLock multicastLock;

    /** @brief 已上报过的设备，避免同一次发现里重复回调。 */
    private final Set<String> reported = new HashSet<>();

    /** @brief 本轮发现里收到的服务数，只用于向界面汇报进展。 */
    private int foundCount;

    private Callback callback;
    private boolean running;
    private String registeredName = "";

    /**
     * @brief 创建发现层。
     *
     * @param context 任意 Context，内部转成 ApplicationContext
     */
    public LanDiscovery(Context context) {
        Context app = context.getApplicationContext();
        this.nsdManager = (NsdManager) app.getSystemService(Context.NSD_SERVICE);
        this.wifiManager = (WifiManager) app.getSystemService(Context.WIFI_SERVICE);
        this.deviceId = DeviceIdentity.id(app);
    }

    /**
     * @brief 本机设备标识。
     *
     * @return 非空标识
     */
    public String deviceId() {
        return deviceId;
    }

    // ***********************
    // 生命周期
    // ***********************

    /**
     * @brief 注册服务并开始发现。
     *
     * @param nickname 本机昵称，写进 TXT 供对方显示
     * @param port     本机监听的 TCP 端口
     * @param callback 发现结果回调
     */
    @Override
    public void start(String nickname, int port, Callback callback) {
        if (running) {
            return;
        }
        if (nsdManager == null) {
            callback.onDiscoveryError("本机不支持服务发现，请手动输入对方地址");
            return;
        }
        this.callback = callback;
        this.running = true;
        this.foundCount = 0;
        acquireMulticastLock();
        registerService(nickname, port);
        startDiscovery();
    }

    /**
     * @brief 停止发现并注销服务。可重复调用。
     */
    @Override
    public void stop() {
        running = false;
        stopDiscovery();
        unregisterService();
        releaseMulticastLock();
        reported.clear();
    }

    // ***********************
    // 注册
    // ***********************

    private void registerService(String nickname, int port) {
        NsdServiceInfo info = new NsdServiceInfo();
        // 服务名用短码：昵称可能含中文/空格，直接当服务名有风险。
        info.setServiceName("AW-" + shortId());
        info.setServiceType(SERVICE_TYPE);
        info.setPort(port);
        info.setAttribute(TXT_NICKNAME, nickname == null ? "" : nickname);
        info.setAttribute(TXT_DEVICE_ID, deviceId);

        registrationListener = new NsdManager.RegistrationListener() {
            @Override
            public void onServiceRegistered(NsdServiceInfo serviceInfo) {
                // 系统可能给服务名加后缀去重，记下来注销时用。
                registeredName = serviceInfo.getServiceName();
                Log.i(TAG, "friend service registered as " + registeredName);
            }

            @Override
            public void onRegistrationFailed(NsdServiceInfo serviceInfo, int errorCode) {
                Log.w(TAG, "friend service registration failed: " + errorCode);
                if (callback != null) {
                    callback.onDiscoveryError("注册服务失败（错误码 " + errorCode + "），可手动输入对方地址");
                }
            }

            @Override
            public void onServiceUnregistered(NsdServiceInfo serviceInfo) {
                registeredName = "";
            }

            @Override
            public void onUnregistrationFailed(NsdServiceInfo serviceInfo, int errorCode) {
                Log.w(TAG, "friend service unregister failed: " + errorCode);
            }
        };
        nsdManager.registerService(info, NsdManager.PROTOCOL_DNS_SD, registrationListener);
    }

    private void unregisterService() {
        if (registrationListener == null) {
            return;
        }
        try {
            nsdManager.unregisterService(registrationListener);
        } catch (IllegalArgumentException e) {
            // 没注册成功就注销会抛这个，忽略即可。
            Log.w(TAG, "unregister skipped: " + e.getMessage());
        }
        registrationListener = null;
        registeredName = "";
    }

    // ***********************
    // 发现
    // ***********************

    private void startDiscovery() {
        discoveryListener = new NsdManager.DiscoveryListener() {
            @Override
            public void onDiscoveryStarted(String serviceType) {
                Log.i(TAG, "friend discovery started, type=" + serviceType);
                reportProgress("搜索已开始，等待同一 Wi-Fi 下的同学…");
            }

            @Override
            public void onServiceFound(NsdServiceInfo serviceInfo) {
                String type = serviceInfo == null ? null : serviceInfo.getServiceType();
                // 这里原来用 serviceType 精确 equals 过滤，是个致命的静默 bug：
                // NsdManager 在不同系统/ROM 上返回的类型可能带尾部点
                // （"_aircraftwar._tcp" vs "_aircraftwar._tcp."），一旦格式不一致，
                // 所有结果都会被丢掉——表现为「永远搜不到人、日志里也没有任何线索」。
                // 改成去尾点 + 忽略大小写后比较。
                if (!sameServiceType(type)) {
                    Log.i(TAG, "skip service " + nameOf(serviceInfo) + " type=" + type);
                    return;
                }
                foundCount++;
                Log.i(TAG, "found service " + nameOf(serviceInfo) + " type=" + type
                        + " total=" + foundCount);
                reportProgress("发现 " + foundCount + " 个服务，正在解析地址…");
                resolve(serviceInfo);
            }

            @Override
            public void onServiceLost(NsdServiceInfo serviceInfo) {
                String lostId = attribute(serviceInfo, TXT_DEVICE_ID);
                if (lostId.isEmpty()) {
                    return;
                }
                reported.remove(lostId);
                if (callback != null) {
                    callback.onPeerLost(lostId);
                }
            }

            @Override
            public void onDiscoveryStopped(String serviceType) {
                Log.i(TAG, "friend discovery stopped");
            }

            @Override
            public void onStartDiscoveryFailed(String serviceType, int errorCode) {
                Log.w(TAG, "start discovery failed: " + errorCode);
                if (callback != null) {
                    callback.onDiscoveryError("开始搜索失败（错误码 " + errorCode + "），可手动输入对方地址");
                }
            }

            @Override
            public void onStopDiscoveryFailed(String serviceType, int errorCode) {
                Log.w(TAG, "stop discovery failed: " + errorCode);
            }
        };
        nsdManager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discoveryListener);
    }

    private void stopDiscovery() {
        if (discoveryListener == null) {
            return;
        }
        try {
            nsdManager.stopServiceDiscovery(discoveryListener);
        } catch (IllegalArgumentException e) {
            Log.w(TAG, "stop discovery skipped: " + e.getMessage());
        }
        discoveryListener = null;
    }

    /**
     * @brief 解析服务信息，拿到地址、端口与 TXT 里的昵称/设备 ID。
     * <p>
     * Android 14 起 {@code resolveService} 已标记废弃，新接口是
     * {@code registerServiceInfoCallback}；这里暂时沿用旧接口（仍然可用），
     * 升级到只支持新接口的系统时再换。
     *
     * @param info 发现到的服务
     */
    @SuppressWarnings("deprecation")
    private void resolve(NsdServiceInfo info) {
        nsdManager.resolveService(info, new NsdManager.ResolveListener() {
            @Override
            public void onResolveFailed(NsdServiceInfo serviceInfo, int errorCode) {
                Log.w(TAG, "resolve failed: " + errorCode + " on " + nameOf(serviceInfo));
                // 解析失败也要说话：否则界面只看到「发现 N 个服务」却永远出不来人，
                // 分不清是解析不了还是连接不了。
                reportProgress("发现服务但解析地址失败（错误码 " + errorCode + "）");
            }

            @Override
            public void onServiceResolved(NsdServiceInfo resolved) {
                if (!running) {
                    return;
                }
                String host = resolved.getHost() == null
                        ? "" : resolved.getHost().getHostAddress();
                String peerId = attribute(resolved, TXT_DEVICE_ID);
                String nickname = attribute(resolved, TXT_NICKNAME);
                if (host.isEmpty()) {
                    Log.w(TAG, "resolved without host: " + nameOf(resolved));
                    reportProgress("解析到服务但没拿到 IP 地址");
                    return;
                }
                if (peerId.isEmpty() || peerId.equals(deviceId)) {
                    return;
                }
                synchronized (reported) {
                    if (!reported.add(peerId)) {
                        return;
                    }
                }
                if (callback != null) {
                    callback.onPeerFound(new Peer(peerId, nickname, host, resolved.getPort()));
                }
            }
        });
    }

    // ***********************
    // 平台细节
    // ***********************

    /**
     * @brief 持有 WiFi 多播锁。
     * <p>
     * 不持有它，系统会静默丢弃多播包——表现就是"能注册、永远发现不到人、
     * 也没有任何报错"。这是本功能最容易漏掉的一行。
     */
    private void acquireMulticastLock() {
        if (wifiManager == null) {
            return;
        }
        if (multicastLock == null) {
            multicastLock = wifiManager.createMulticastLock("aw-friend");
            multicastLock.setReferenceCounted(false);
        }
        if (!multicastLock.isHeld()) {
            multicastLock.acquire();
            Log.i(TAG, "multicast lock acquired");
        }
    }

    private void releaseMulticastLock() {
        if (multicastLock != null && multicastLock.isHeld()) {
            multicastLock.release();
            Log.i(TAG, "multicast lock released");
        }
    }

    private String shortId() {
        return deviceId.length() <= 8 ? deviceId : deviceId.substring(0, 8);
    }

    /**
     * @brief 判断系统回报的服务类型是不是我们要找的那个。
     * <p>
     * 不做精确字符串比较，因为 {@code NsdServiceInfo.getServiceType()} 的返回格式
     * 在不同 Android 版本与厂商 ROM 上并不统一：有的带尾部点
     * （{@code _aircraftwar._tcp.}），有的不带；大小写也可能有差异。
     * 精确比较会让所有结果被静默丢弃，且不产生任何异常。
     *
     * @param type 系统回报的类型
     * @return {@code true} 表示是本服务的类型
     */
    private static boolean sameServiceType(String type) {
        if (type == null) {
            return false;
        }
        return trimDot(type).toLowerCase(Locale.ROOT)
                .equals(trimDot(SERVICE_TYPE).toLowerCase(Locale.ROOT));
    }

    private static String trimDot(String raw) {
        int end = raw.length();
        while (end > 0 && raw.charAt(end - 1) == '.') {
            end--;
        }
        return raw.substring(0, end);
    }

    private static String nameOf(NsdServiceInfo info) {
        if (info == null || info.getServiceName() == null) {
            return "(null)";
        }
        return info.getServiceName();
    }

    /**
     * @brief 把发现进展报给界面。
     * <p>
     * 只是「让人看得见」——mDNS 出错时通常不抛异常，没有这串状态，
     * 用户无法区分「没开始搜」和「搜了但一个都没收到」。
     *
     * @param stage 人话描述
     */
    private void reportProgress(String stage) {
        Log.i(TAG, "discovery: " + stage);
        if (callback != null) {
            callback.onDiscoveryProgress(stage);
        }
    }

    /**
     * @brief 读一条 TXT 记录。
     *
     * @param info 服务信息
     * @param key  键
     * @return 值；不存在时为空串
     */
    private static String attribute(NsdServiceInfo info, String key) {
        if (info == null) {
            return "";
        }
        Map<String, byte[]> attributes = info.getAttributes();
        if (attributes == null) {
            return "";
        }
        byte[] raw = attributes.get(key);
        return raw == null ? "" : new String(raw, StandardCharsets.UTF_8);
    }
}
