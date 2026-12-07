package edu.hitsz.net;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * @brief 特殊挑战的定义：种子、难度、补给系数、次数上限。
 * <p>
 * 与仓库的 {@code challenges/<年>/<id>.json} 对应。种子决定整局随机序列，
 * 因此所有玩家在同一挑战下的敌机行为完全一致。
 */
public final class Challenge {

    /** @brief 挑战标识，通常就是日期 {@code yyyy-MM-dd}。 */
    private final String id;
    /** @brief 展示标题。 */
    private final String title;
    /** @brief 难度键。 */
    private final String difficulty;
    /** @brief 随机种子。 */
    private final long seed;
    /** @brief 补给掉率系数，1.0 表示与常规对局相同。 */
    private final double supplyMultiplier;
    /** @brief 次数上限。 */
    private final int maxAttempts;
    /** @brief 创建时间。 */
    private final String createdAt;
    /** @brief 玩家可见的规则条目。 */
    private final List<String> rules;

    /**
     * @brief 创建挑战。
     *
     * @param id               标识
     * @param title            标题
     * @param difficulty       难度键
     * @param seed             随机种子
     * @param supplyMultiplier 补给系数
     * @param maxAttempts      次数上限
     * @param createdAt        创建时间
     * @param rules            规则条目
     */
    public Challenge(String id, String title, String difficulty, long seed,
            double supplyMultiplier, int maxAttempts, String createdAt, List<String> rules) {
        this.id = id;
        this.title = title;
        this.difficulty = difficulty;
        this.seed = seed;
        this.supplyMultiplier = supplyMultiplier;
        this.maxAttempts = maxAttempts;
        this.createdAt = createdAt;
        this.rules = Collections.unmodifiableList(new ArrayList<>(rules));
    }

    /**
     * @brief 返回挑战标识。
     * @return 标识
     */
    public String id() {
        return id;
    }

    /**
     * @brief 返回标题。
     * @return 标题
     */
    public String title() {
        return title;
    }

    /**
     * @brief 返回难度键。
     * @return {@code easy} / {@code normal} / {@code hard}
     */
    public String difficulty() {
        return difficulty;
    }

    /**
     * @brief 返回随机种子。
     * @return 种子
     */
    public long seed() {
        return seed;
    }

    /**
     * @brief 返回补给掉率系数。
     * @return 系数
     */
    public double supplyMultiplier() {
        return supplyMultiplier;
    }

    /**
     * @brief 返回次数上限。
     * @return 上限，默认 3
     */
    public int maxAttempts() {
        return maxAttempts;
    }

    /**
     * @brief 返回创建时间。
     * @return {@code yyyy-MM-dd HH:mm:ss}
     */
    public String createdAt() {
        return createdAt;
    }

    /**
     * @brief 返回规则条目。
     * @return 不可修改的列表
     */
    public List<String> rules() {
        return rules;
    }

    /**
     * @brief 挑战定义的仓库路径。
     * @return 相对路径
     */
    public String path() {
        return challengePath(id);
    }

    /**
     * @brief 某分片的仓库路径。
     *
     * @param index 分片下标
     * @return 相对路径
     */
    public String shardPath(int index) {
        String year = id.length() >= 4 ? id.substring(0, 4) : id;
        return "challenges/" + year + "/" + id + "/shards/" + index + ".json";
    }

    /**
     * @brief 把一个挑战标识换算成定义文件路径。
     *
     * @param id 标识
     * @return 相对路径
     */
    public static String challengePath(String id) {
        String year = id.length() >= 4 ? id.substring(0, 4) : id;
        return "challenges/" + year + "/" + id + ".json";
    }

    /**
     * @brief 解析挑战定义文件。
     *
     * @param text 正文
     * @return 挑战；缺少必要字段时返回 {@code null}
     */
    public static Challenge parse(String text) {
        if (text == null || text.trim().isEmpty()) {
            return null;
        }
        Map<String, Object> root;
        try {
            root = Json.parseObject(text);
        } catch (RuntimeException e) {
            return null;
        }
        Object idValue = root.get("id");
        if (!(idValue instanceof String) || ((String) idValue).trim().isEmpty()) {
            return null;
        }
        String id = ((String) idValue).trim();
        String title = root.get("title") instanceof String ? (String) root.get("title") : id;
        String difficulty = root.get("difficulty") instanceof String
                ? normalizeDifficulty((String) root.get("difficulty")) : "normal";
        long seed = root.get("seed") instanceof Number ? ((Number) root.get("seed")).longValue() : 0L;
        double supply = root.get("supplyDropMultiplier") instanceof Number
                ? ((Number) root.get("supplyDropMultiplier")).doubleValue() : 1.0;
        int maxAttempts = root.get("maxAttempts") instanceof Number
                ? Math.max(1, ((Number) root.get("maxAttempts")).intValue()) : 3;
        String createdAt = root.get("createdAt") instanceof String ? (String) root.get("createdAt") : "";
        List<String> rules = new ArrayList<>();
        if (root.get("rules") instanceof List) {
            for (Object item : (List<?>) root.get("rules")) {
                if (item instanceof String) {
                    rules.add((String) item);
                }
            }
        }
        return new Challenge(id, title, difficulty, seed, supply, maxAttempts, createdAt, rules);
    }

    /**
     * @brief 规范化难度键。
     *
     * @param raw 原始值
     * @return 三个合法值之一
     */
    private static String normalizeDifficulty(String raw) {
        String value = raw == null ? "" : raw.trim().toLowerCase();
        if ("easy".equals(value) || "hard".equals(value) || "normal".equals(value)) {
            return value;
        }
        return "normal";
    }
}
