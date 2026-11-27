package edu.hitsz.platform;

import android.content.Context;

import edu.hitsz.application.PlayerNameRules;

/**
 * 用户名持久化。
 * <p>
 * 全项目唯一直接接触 {@code SharedPreferences} 的地方。这样 {@code Game}
 * 这类纯逻辑层不必为了一个名字去 import Android，58 个 JVM 单测才能照常跑。
 */
public final class PlayerNameStore {

    /** 应用偏好文件名，静音开关也共用这一个文件。 */
    public static final String PREFS_NAME = "aircraft_war";

    private static final String KEY_PLAYER_NAME = "player_name";

    private PlayerNameStore() {
    }

    /** 读出用户名，未设置时返回空串（已清洗）。 */
    public static String load(Context context) {
        String stored = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_PLAYER_NAME, "");
        return PlayerNameRules.sanitize(stored);
    }

    /** 写入用户名，落盘前统一清洗。 */
    public static void save(Context context, String playerName) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_PLAYER_NAME, PlayerNameRules.sanitize(playerName))
                .apply();
    }
}
