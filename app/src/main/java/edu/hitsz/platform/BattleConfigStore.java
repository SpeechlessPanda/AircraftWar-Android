package edu.hitsz.platform;

import android.content.Context;

/**
 * @brief 联机服务器地址的持久化。
 * <p>
 * 默认值 {@code 192.168.137.1:8888} 对应「电脑开移动热点」这套部署形态：
 * 电脑自己是网关 {@code 192.168.137.1}，服务端就跑在这台电脑上，
 * 两台手机连上这个热点后直接访问它。
 * <p>
 * 地址之所以做成可改，是因为演示现场的网络不由我们决定：一旦现场换了
 * 路由器、换了网段，只改这一处就能继续跑，不需要重新打包。
 * <p>
 * 与 {@link PlayerNameStore} 同构：全项目只有这里（和 {@link #PREFS_NAME}）
 * 接触 {@code SharedPreferences}，{@code battle} 包因此保持零 Android 依赖。
 */
public final class BattleConfigStore {

    /**
     * @brief 默认地址：空字符串。
     * <p>
     * 服务端搬到房主手机后，地址不再有固定值——房主开热点/连 WiFi 后由大厅界面
     * 显示，加入方手填，填过一次就记进偏好。刻意留空而不是沿用早期「电脑开热点」
     * 时代的网关 {@code 192.168.137.1}：预填一个当前网络里不存在的地址，
     * 只会让第一次加入必失败一次。
     */
    public static final String DEFAULT_HOST = "";

    /** @brief 默认端口，与实验指导书一致。 */
    public static final int DEFAULT_PORT = 8888;

    /** @brief 服务器地址在偏好文件里的键。 */
    private static final String KEY_HOST = "battle_host";
    /** @brief 服务器端口在偏好文件里的键。 */
    private static final String KEY_PORT = "battle_port";

    /** @brief 工具类不允许实例化。 */
    private BattleConfigStore() {
    }

    /**
     * @brief 读出服务器地址，未设置时用默认值。
     *
     * @param context 任意 Context
     * @return 服务器地址，保证非空
     */
    public static String loadHost(Context context) {
        String stored = context.getSharedPreferences(PlayerNameStore.PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_HOST, DEFAULT_HOST);
        return stored == null || stored.trim().isEmpty() ? DEFAULT_HOST : stored.trim();
    }

    /**
     * @brief 读出服务器端口，未设置或非法时用默认值。
     *
     * @param context 任意 Context
     * @return 端口，保证在 1–65535 之间
     */
    public static int loadPort(Context context) {
        int stored = context.getSharedPreferences(PlayerNameStore.PREFS_NAME, Context.MODE_PRIVATE)
                .getInt(KEY_PORT, DEFAULT_PORT);
        return stored <= 0 || stored > 65535 ? DEFAULT_PORT : stored;
    }

    /**
     * @brief 写入服务器地址，空值回退到默认地址。
     *
     * @param context 任意 Context
     * @param host    地址，可以为 {@code null}
     */
    public static void saveHost(Context context, String host) {
        String value = host == null || host.trim().isEmpty() ? DEFAULT_HOST : host.trim();
        context.getSharedPreferences(PlayerNameStore.PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_HOST, value)
                .apply();
    }

    /**
     * @brief 写入服务器端口，非法值回退到默认端口。
     *
     * @param context 任意 Context
     * @param port    端口
     */
    public static void savePort(Context context, int port) {
        int value = port <= 0 || port > 65535 ? DEFAULT_PORT : port;
        context.getSharedPreferences(PlayerNameStore.PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putInt(KEY_PORT, value)
                .apply();
    }
}
