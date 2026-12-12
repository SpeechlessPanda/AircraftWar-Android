package edu.hitsz.friend;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * @brief 好友同步用的时间格式：{@code yyyy-MM-dd HH:mm:ss}。
 * <p>
 * 为什么用这个格式而不是毫秒数：与排行榜表里的 {@code time} 列保持一致，
 * 而且它的字典序就是时间序——比较"谁更早达成"不需要解析成时间戳。
 * <p>
 * {@link SimpleDateFormat} 不是线程安全的，所以每次调用都新建一个：
 * 这个类只在"同步完成"这种低频时刻被用到，不值得为它做缓存。
 */
public final class FriendTime {

    /** @brief 时间格式。 */
    private static final String PATTERN = "yyyy-MM-dd HH:mm:ss";

    private FriendTime() {
    }

    /**
     * @brief 当前时刻。
     *
     * @return 形如 {@code 2026-12-12 22:30:00}
     */
    public static String now() {
        return format(System.currentTimeMillis());
    }

    /**
     * @brief 把毫秒时间戳格式化。
     *
     * @param millis 毫秒时间戳
     * @return 格式化后的时间
     */
    public static String format(long millis) {
        return new SimpleDateFormat(PATTERN, Locale.CHINA).format(new Date(millis));
    }
}
