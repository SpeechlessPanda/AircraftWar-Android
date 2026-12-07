package edu.hitsz.net;

/**
 * @brief 一条模式最好成绩：分数与达成时间。
 * <p>
 * 时间用定长字符串 {@code yyyy-MM-dd HH:mm:ss} 存储而不是 {@code LocalDateTime}：
 * 同分排序直接按字符串比较即可，与仓库里的 JSON 也完全一致，不需要时区处理。
 */
public final class BestScore {

    /** @brief 分数。 */
    private final int score;
    /** @brief 达成时间。 */
    private final String time;

    /**
     * @brief 创建成绩。
     *
     * @param score 分数
     * @param time  达成时间，不能为 {@code null}
     */
    public BestScore(int score, String time) {
        this.score = score;
        this.time = time == null ? "" : time;
    }

    /**
     * @brief 返回分数。
     * @return 分数
     */
    public int score() {
        return score;
    }

    /**
     * @brief 返回达成时间。
     * @return {@code yyyy-MM-dd HH:mm:ss} 形式的时间
     */
    public String time() {
        return time;
    }

    /**
     * @brief 序列化成 {@code {"s":分数,"t":"时间"}}。
     *
     * @return JSON 文本
     */
    String toJson() {
        return "{\"s\": " + score + ", \"t\": " + Json.quote(time) + "}";
    }
}
