package edu.hitsz.platform;

import android.content.Context;

import java.util.Map;

/**
 * @brief 特殊挑战的本机账本：每个挑战已用次数、本机最好成绩、上传状态。
 * <p>
 * 单独一个偏好文件，键是「挑战标识」，与玩家名、静音开关分开：
 * 这些数据只在挑战页读写，混进主偏好会让 {@code PlayerNameStore} 之类
 * 的类承担不相关的职责。
 * <p>
 * 次数为什么两处记录（本机 + 远端分片）：本机记录保证断网也能立刻扣次数，
 * 远端记录保证换设备/重装不会凭空刷新次数。合并规则见
 * {@code LeaderboardService#uploadChallenge}：取较大值。
 */
public final class ChallengeStore {

    /** @brief 偏好文件名。 */
    private static final String PREFS = "aircraft_war_challenge";
    /** @brief 次数前缀。 */
    private static final String KEY_ATTEMPTS = "attempts_";
    /** @brief 最好成绩前缀。 */
    private static final String KEY_BEST = "best_";
    /** @brief 最好成绩时间前缀。 */
    private static final String KEY_BEST_TIME = "best_time_";
    /** @brief 是否已上传成功前缀。 */
    private static final String KEY_UPLOADED = "uploaded_";
    /** @brief 已确认没有新成绩需要上传前缀。 */
    private static final String KEY_SYNCED_AT = "synced_at_";

    /** @brief 工具类不允许实例化。 */
    private ChallengeStore() {
    }

    /**
     * @brief 读取某个挑战已用次数。
     *
     * @param context 任意 Context
     * @param id      挑战标识
     * @return 次数，未记录时为 0
     */
    public static int attempts(Context context, String id) {
        return prefs(context).getInt(KEY_ATTEMPTS + id, 0);
    }

    /**
     * @brief 写入某个挑战已用次数。
     *
     * @param context  任意 Context
     * @param id       挑战标识
     * @param attempts 次数，负数按 0 处理
     */
    public static void setAttempts(Context context, String id, int attempts) {
        prefs(context).edit().putInt(KEY_ATTEMPTS + id, Math.max(0, attempts)).apply();
    }

    /**
     * @brief 消耗一次挑战机会并返回消耗后的次数。
     *
     * @param context 任意 Context
     * @param id      挑战标识
     * @return 消耗后的次数
     */
    public static int consumeAttempt(Context context, String id) {
        int next = attempts(context, id) + 1;
        setAttempts(context, id, next);
        return next;
    }

    /**
     * @brief 记录本机在某挑战的最好成绩。只在更高时写入。
     *
     * @param context  任意 Context
     * @param id       挑战标识
     * @param score    分数
     * @param time     达成时间
     * @return {@code true} 表示刷新了本机纪录
     */
    public static boolean recordBest(Context context, String id, int score, String time) {
        int current = prefs(context).getInt(KEY_BEST + id, -1);
        if (score <= current) {
            return false;
        }
        prefs(context).edit()
                .putInt(KEY_BEST + id, score)
                .putString(KEY_BEST_TIME + id, time)
                .putBoolean(KEY_UPLOADED + id, false)
                .apply();
        return true;
    }

    /**
     * @brief 读取本机在某挑战的最好成绩。
     *
     * @param context 任意 Context
     * @param id      挑战标识
     * @return 分数，未挑战过时返回 -1
     */
    public static int best(Context context, String id) {
        return prefs(context).getInt(KEY_BEST + id, -1);
    }

    /**
     * @brief 读取本机最好成绩的达成时间。
     *
     * @param context 任意 Context
     * @param id      挑战标识
     * @return 时间文本，没有记录时返回空串
     */
    public static String bestTime(Context context, String id) {
        String value = prefs(context).getString(KEY_BEST_TIME + id, "");
        return value == null ? "" : value;
    }

    /**
     * @brief 标记某挑战的成绩是否已成功上传。
     *
     * @param context  任意 Context
     * @param id       挑战标识
     * @param uploaded 是否已上传
     */
    public static void setUploaded(Context context, String id, boolean uploaded) {
        prefs(context).edit().putBoolean(KEY_UPLOADED + id, uploaded).apply();
    }

    /**
     * @brief 某挑战的成绩是否已上传。
     *
     * @param context 任意 Context
     * @param id      挑战标识
     * @return 已上传时返回 {@code true}
     */
    public static boolean isUploaded(Context context, String id) {
        return prefs(context).getBoolean(KEY_UPLOADED + id, false);
    }

    /**
     * @brief 与远端合并次数：取较大值，避免重装应用刷新次数。
     *
     * @param context  任意 Context
     * @param id       挑战标识
     * @param remote   远端记录，{@code null} 表示未知
     * @param maxLimit 上限
     */
    public static void mergeAttempts(Context context, String id, Integer remote, int maxLimit) {
        if (remote == null) {
            return;
        }
        int local = attempts(context, id);
        if (remote > local) {
            setAttempts(context, id, Math.min(remote, Math.max(0, maxLimit)));
        }
    }

    /**
     * @brief 清除所有挑战账本，仅供测试与「重置数据」使用。
     *
     * @param context 任意 Context
     */
    public static void clear(Context context) {
        prefs(context).edit().clear().apply();
    }

    /**
     * @brief 返回偏好实例。
     *
     * @param context 任意 Context
     * @return 偏好实例
     */
    private static android.content.SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /**
     * @brief 本机所有挑战记录的调试视图，用于日志与测试。
     *
     * @param context 任意 Context
     * @return 键值映射
     */
    public static Map<String, ?> dump(Context context) {
        return prefs(context).getAll();
    }
}
