package edu.hitsz.platform;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 开发者模式开关的唯一读写点。
 * <p>
 * 与 {@link PlayerNameStore} 同构：把 Android 的 {@link SharedPreferences} 关在平台层，
 * {@code Game} 之类的纯 Java 类只接收一个布尔值，不 import 任何 Android 类型。
 */
public final class DeveloperModeStore {

    private static final String PREFS_NAME = "aircraft_war";
    private static final String PREF_DEVELOPER_MODE = "developer_mode";

    private DeveloperModeStore() {
    }

    public static boolean isEnabled(Context context) {
        if (context == null) {
            return false;
        }
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(PREF_DEVELOPER_MODE, false);
    }

    public static void setEnabled(Context context, boolean enabled) {
        if (context == null) {
            return;
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(PREF_DEVELOPER_MODE, enabled)
                .apply();
    }
}
