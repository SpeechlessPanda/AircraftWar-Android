package edu.hitsz.application;

/**
 * 用户名的清洗与校验规则。
 * <p>
 * 纯逻辑、不依赖 Android，可以直接在 JVM 单测里验证。
 * <p>
 * <b>为什么必须换掉英文逗号：</b>排行榜存档格式是 {@code 名字,分数,时间}，
 * 按英文逗号切成三段。如果名字里出现英文逗号，分数会被挤到第二段之外，
 * 整条记录解析失败并被丢弃。
 */
public final class PlayerNameRules {

    /** 名字最长 20 个字符，超出部分截断。 */
    public static final int MAX_LENGTH = 20;

    private PlayerNameRules() {
    }

    /**
     * 清洗用户输入：换行压成空格、英文逗号换成中文逗号、去首尾空白、超长截断。
     */
    public static String sanitize(String raw) {
        if (raw == null) {
            return "";
        }
        String cleaned = raw.replace('\n', ' ')
                .replace('\r', ' ')
                .replace(',', '，')
                .trim();
        if (cleaned.length() > MAX_LENGTH) {
            cleaned = cleaned.substring(0, MAX_LENGTH).trim();
        }
        return cleaned;
    }

    /** 名字是否可用：非 null 且不是一串空白。 */
    public static boolean isUsable(String name) {
        return name != null && !name.trim().isEmpty();
    }
}
