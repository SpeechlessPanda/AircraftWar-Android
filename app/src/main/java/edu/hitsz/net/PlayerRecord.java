package edu.hitsz.net;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * @brief 一位玩家在一个分片里的记录：展示名、各模式最好成绩、已用次数。
 * <p>
 * 与仓库文件的 {@code players[key]} 对应。{@code attempts} 只对特殊挑战有意义，
 * 为 {@code null} 时序列化时不写这个字段。
 */
public final class PlayerRecord {

    /** @brief 分片键。 */
    private final String key;
    /** @brief 展示名。 */
    private String name;
    /** @brief 模式 → 最好成绩。 */
    private final Map<String, BestScore> best;
    /** @brief 特殊挑战已用次数；{@code null} 表示不适用。 */
    private Integer attempts;

    /**
     * @brief 创建记录。
     *
     * @param key  分片键
     * @param name 展示名
     */
    public PlayerRecord(String key, String name) {
        this.key = key;
        this.name = name;
        this.best = new LinkedHashMap<>();
    }

    /**
     * @brief 返回分片键。
     * @return 16 位十六进制键
     */
    public String key() {
        return key;
    }

    /**
     * @brief 返回展示名。
     * @return 名字
     */
    public String name() {
        return name;
    }

    /**
     * @brief 改写展示名。
     * <p>
     * 键由名字哈希决定，改名时键与名字要一起换；这个方法只改名字部分，
     * 键的迁移由调用方处理（它需要跨分片）。
     *
     * @param newName 新名字
     */
    public void rename(String newName) {
        this.name = newName;
    }

    /**
     * @brief 返回已用次数。
     * @return 次数，未记录时为 {@code null}
     */
    public Integer attempts() {
        return attempts;
    }

    /**
     * @brief 设置已用次数。
     *
     * @param attempts 次数，负数按 0 处理
     */
    public void setAttempts(Integer attempts) {
        this.attempts = attempts == null ? null : Math.max(0, attempts);
    }

    /**
     * @brief 取某模式的最好成绩。
     *
     * @param mode 模式键
     * @return 成绩或 {@code null}
     */
    public BestScore best(String mode) {
        return best.get(mode);
    }

    /**
     * @brief 提交一条成绩，只在更高时才替换。
     *
     * @param mode  模式键
     * @param score 本次得分
     * @param time  达成时间，格式 {@code yyyy-MM-dd HH:mm:ss}
     * @return {@code true} 表示记录被更新
     */
    public boolean submit(String mode, int score, String time) {
        BestScore current = best.get(mode);
        if (current == null || score > current.score()) {
            best.put(mode, new BestScore(score, time));
            return true;
        }
        return false;
    }

    /**
     * @brief 直接写入一条最好成绩（合并他人数据时使用）。
     *
     * @param mode  模式键
     * @param score 分数
     * @param time  时间
     */
    public void put(String mode, int score, String time) {
        best.put(mode, new BestScore(score, time));
    }

    /**
     * @brief 序列化成 JSON 对象文本。
     *
     * @return 单行 JSON
     */
    String toJson() {
        StringBuilder out = new StringBuilder(160);
        out.append("{\"name\": ").append(Json.quote(name)).append(", \"best\": {");
        boolean first = true;
        for (Map.Entry<String, BestScore> entry : best.entrySet()) {
            out.append(first ? "" : ", ");
            first = false;
            out.append(Json.quote(entry.getKey())).append(": ")
                    .append(entry.getValue().toJson());
        }
        out.append("}");
        if (attempts != null) {
            out.append(", \"attempts\": ").append(attempts.intValue());
        }
        out.append("}");
        return out.toString();
    }

    /**
     * @brief 从仓库文件的对象解析。
     *
     * @param key   分片键
     * @param value 对象
     * @param modes 需要解析的模式
     * @return 记录；名字非法时返回 {@code null}
     */
    static PlayerRecord parse(String key, Map<?, ?> value, List<String> modes) {
        Object nameValue = value.get("name");
        if (!(nameValue instanceof String) || ((String) nameValue).trim().isEmpty()) {
            return null;
        }
        PlayerRecord record = new PlayerRecord(key, ((String) nameValue).trim());
        Object bestValue = value.get("best");
        if (bestValue instanceof Map) {
            for (String mode : modes) {
                Object entry = ((Map<?, ?>) bestValue).get(mode);
                if (entry instanceof Map) {
                    Object score = ((Map<?, ?>) entry).get("s");
                    Object time = ((Map<?, ?>) entry).get("t");
                    if (score instanceof Number) {
                        record.best.put(mode, new BestScore(
                                ((Number) score).intValue(), time instanceof String ? (String) time : ""));
                    }
                }
            }
        }
        Object attemptsValue = value.get("attempts");
        if (attemptsValue instanceof Number) {
            record.setAttempts(((Number) attemptsValue).intValue());
        }
        return record;
    }
}
