package edu.hitsz.platform;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * @brief 开发者模式开关的唯一读写点。
 * <p>
 * 与 {@link PlayerNameStore} 同构：把 Android 的 {@link SharedPreferences} 关在平台层，
 * {@code Game} 之类的纯 Java 类只接收一个布尔值，不 import 任何 Android 类型。
 * <p>
 * 开关本身由难度页的隐藏手势（连点英雄机五次）切换。
 */
public final class DeveloperModeStore {

    /** @brief 偏好文件名，与用户名共用。 */
    private static final String PREFS_NAME = "aircraft_war";
    /** @brief 开发者模式在偏好文件里的键。 */
    private static final String PREF_DEVELOPER_MODE = "developer_mode";

    /** @brief 工具类不允许实例化。 */
    private DeveloperModeStore() {
    }

    /**
     * @brief 读取开关。
     * <p>
     * {@code context} 为 {@code null} 时返回 {@code false}，而不是抛空指针：
     * 调用方可能在没有 Context 的测试环境里查询它。
     *
     * @param context 任意 Context，可以为 {@code null}
     * @return {@code true} 表示已开启
     */
    public static boolean isEnabled(Context context) {
        if (context == null) {
            return false;
        }
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(PREF_DEVELOPER_MODE, false);
    }

    /**
     * @brief 写入开关。
     *
     * @param context 任意 Context，为 {@code null} 时什么也不做
     * @param enabled 是否开启
     */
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
