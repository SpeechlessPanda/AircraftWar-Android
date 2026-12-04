package edu.hitsz.platform;

import android.content.Context;

import edu.hitsz.application.PlayerNameRules;

/**
 * @brief 用户名持久化。
 * <p>
 * 全项目唯一直接接触 {@code SharedPreferences} 的地方。这样 {@code Game}
 * 这类纯逻辑层不必为了一个名字去 import Android，JVM 单测才能照常跑。
 * <p>
 * 读写两个方向都经过 {@link PlayerNameRules#sanitize(String)}：写入时清洗，
 * 保证落盘的内容合法；读取时再清洗一次，防止旧版本写进去的脏数据
 * （例如带英文逗号的名字）破坏排行榜格式。
 */
public final class PlayerNameStore {

    /** @brief 应用偏好文件名，静音开关与旧数据清理标记也共用这一个文件。 */
    public static final String PREFS_NAME = "aircraft_war";

    /** @brief 用户名在偏好文件里的键。 */
    private static final String KEY_PLAYER_NAME = "player_name";

    /** @brief 工具类不允许实例化。 */
    private PlayerNameStore() {
    }

    /**
     * @brief 读出用户名，未设置时返回空串。
     * <p>
     * 第二个参数 {@code ""} 是默认值。{@code MODE_PRIVATE} 表示只有本应用
     * 可读写，与 SQLite 数据库同属应用沙箱。
     *
     * @param context 任意 Context
     * @return 清洗后的用户名，可能为空串
     */
    public static String load(Context context) {
        String stored = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_PLAYER_NAME, "");
        return PlayerNameRules.sanitize(stored);
    }

    /**
     * @brief 写入用户名，落盘前统一清洗。
     * <p>
     * 用 {@code apply()} 而不是 {@code commit()}：偏好写入不需要知道结果，
     * 异步落盘不阻塞调用线程。
     *
     * @param context    任意 Context
     * @param playerName 原始用户名，可以为 {@code null}
     */
    public static void save(Context context, String playerName) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_PLAYER_NAME, PlayerNameRules.sanitize(playerName))
                .apply();
    }
}
