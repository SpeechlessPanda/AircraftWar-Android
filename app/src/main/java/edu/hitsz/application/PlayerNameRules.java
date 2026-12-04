package edu.hitsz.application;

/**
 * @brief 用户名的清洗与校验规则。
 * <p>
 * 纯逻辑、不依赖 Android，可以直接在 JVM 单测里验证。
 * <p>
 * <b>为什么必须换掉英文逗号：</b>文本存档格式是 {@code 名字,分数,时间}，
 * 按英文逗号切成三段。如果名字里出现英文逗号，分数会被挤到第二段之外，
 * 整条记录解析失败并被丢弃。换成中文逗号既保留了玩家的书写意图，
 * 又不会破坏分隔符。
 */
public final class PlayerNameRules {

    /** @brief 名字最长 20 个字符，超出部分截断。 */
    public static final int MAX_LENGTH = 20;

    /** @brief 工具类不允许实例化。 */
    private PlayerNameRules() {
    }

    /**
     * @brief 清洗用户输入。
     * <p>
     * 四步依次执行：换行压成空格（否则排行榜一行会断成两行）、英文逗号换成
     * 中文逗号（保护存档格式）、去首尾空白、超长截断。截断后再 trim 一次，
     * 是因为截断点可能正好落在空格上。
     *
     * @param raw 原始输入，可以为 {@code null}
     * @return 清洗后的名字，{@code null} 输入返回空串；可能为空串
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

    /**
     * @brief 名字是否可用。
     * <p>
     * 只判断“非空且不是一串空白”，不检查字符集。空名字会让排行榜出现
     * 无名记录，因此界面上必须先过这一关。
     *
     * @param name 待检查的名字，可以为 {@code null}
     * @return {@code true} 表示可以入库展示
     */
    public static boolean isUsable(String name) {
        return name != null && !name.trim().isEmpty();
    }
}
