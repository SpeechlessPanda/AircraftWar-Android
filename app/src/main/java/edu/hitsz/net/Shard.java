package edu.hitsz.net;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * @brief 一个分片的解析结果：玩家记录 + 各模式 Top 列表。
 * <p>
 * 与仓库文件一一对应（见 {@code docs/PROTOCOL.md}）。解析容错：缺字段、
 * 类型不对、多余的模式键都退回安全默认值，绝不抛异常——线上数据可能被
 * 手工改坏，客户端不能因此崩溃。
 * <p>
 * {@code top} 里的键顺序就是名次顺序（由写入方按「分数降序、同分时间升序」
 * 排好）。
 */
public final class Shard {

    /** @brief 该分片承载的模式键。 */
    private final List<String> modes;
    /** @brief 玩家键 → 记录。 */
    private final Map<String, PlayerRecord> players;
    /** @brief 模式 → 玩家键列表，已排序。 */
    private final Map<String, List<String>> top;
    /** @brief 正文非空但无法解析：调用方据此提示「数据不完整」。 */
    private boolean malformed;

    /**
     * @brief 创建空分片。
     *
     * @param modes 模式键
     */
    public Shard(List<String> modes) {
        this.modes = Collections.unmodifiableList(new ArrayList<>(modes));
        this.players = new LinkedHashMap<>();
        this.top = new LinkedHashMap<>();
        for (String mode : modes) {
            top.put(mode, new ArrayList<>());
        }
    }

    /**
     * @brief 正文非空但解析失败。
     * <p>
     * 区分「文件不存在」（空正文，正常）与「文件坏了」（非空但读不懂，异常）：
     * 后者会悄悄少掉一批玩家，界面必须能提示出来。
     *
     * @return 解析失败时返回 {@code true}
     */
    public boolean malformed() {
        return malformed;
    }

    /**
     * @brief 返回模式键列表。
     * @return 不可修改的模式列表
     */
    public List<String> modes() {
        return modes;
    }

    /**
     * @brief 返回所有玩家记录。
     * @return 玩家键 → 记录，可修改（写入流程会往里并数据）
     */
    public Map<String, PlayerRecord> players() {
        return players;
    }

    /**
     * @brief 返回某模式的 Top 键列表。
     *
     * @param mode 模式键
     * @return 玩家键列表，模式不存在时返回空列表
     */
    public List<String> top(String mode) {
        List<String> list = top.get(mode);
        return list == null ? Collections.<String>emptyList() : list;
    }

    /**
     * @brief 取某玩家的记录，不存在时返回 {@code null}。
     *
     * @param key 玩家键
     * @return 记录或 {@code null}
     */
    public PlayerRecord record(String key) {
        return players.get(key);
    }

    /**
     * @brief 按「分数降序、同分时间升序」重算所有模式的 Top，并裁掉无人引用者。
     * <p>
     * 裁剪是保证文件体积恒定的关键：一个分片只保留各模式前 100 的玩家，
     * 没进任何 Top 的记录立即丢弃。
     *
     * @return 本对象，便于链式调用
     */
    public Shard recomputeTop() {
        java.util.Set<String> referenced = new java.util.HashSet<>();
        for (String mode : modes) {
            List<PlayerRecord> ranked = new ArrayList<>();
            for (PlayerRecord record : players.values()) {
                if (record.best(mode) != null) {
                    ranked.add(record);
                }
            }
            Collections.sort(ranked, (a, b) -> compare(a.best(mode), b.best(mode)));
            List<String> keys = new ArrayList<>(Math.min(ranked.size(), NetConfig.TOP_LIMIT));
            for (int i = 0; i < ranked.size() && i < NetConfig.TOP_LIMIT; i++) {
                keys.add(ranked.get(i).key());
            }
            top.put(mode, keys);
            referenced.addAll(keys);
        }
        players.keySet().retainAll(referenced);
        return this;
    }

    /**
     * @brief 两条成绩的比较规则。
     *
     * @param a 成绩 a
     * @param b 成绩 b
     * @return 负数表示 a 应排在 b 前
     */
    static int compare(BestScore a, BestScore b) {
        int byScore = Integer.compare(b.score(), a.score());
        if (byScore != 0) {
            return byScore;
        }
        return a.time().compareTo(b.time());
    }

    /**
     * @brief 把分片序列化成仓库文件文本。
     *
     * @return JSON 文本
     */
    public String toJson() {
        StringBuilder out = new StringBuilder(512);
        out.append("{\n  \"schema\": 1,\n  \"modes\": [");
        for (int i = 0; i < modes.size(); i++) {
            if (i > 0) {
                out.append(", ");
            }
            out.append(Json.quote(modes.get(i)));
        }
        out.append("],\n  \"players\": {");
        boolean firstPlayer = true;
        for (PlayerRecord record : players.values()) {
            out.append(firstPlayer ? "\n" : ",\n");
            firstPlayer = false;
            out.append("    ").append(Json.quote(record.key())).append(": ")
                    .append(record.toJson());
        }
        out.append(firstPlayer ? "},\n" : "\n  },\n");
        out.append("  \"top\": {");
        boolean firstMode = true;
        for (String mode : modes) {
            out.append(firstMode ? "\n" : ",\n");
            firstMode = false;
            out.append("    ").append(Json.quote(mode)).append(": [");
            List<String> keys = top(mode);
            for (int i = 0; i < keys.size(); i++) {
                if (i > 0) {
                    out.append(", ");
                }
                out.append(Json.quote(keys.get(i)));
            }
            out.append("]");
        }
        out.append(firstMode ? "}\n}\n" : "\n  }\n}\n");
        return out.toString();
    }

    /**
     * @brief 解析仓库文件。
     *
     * @param text 文件正文
     * @param fallbackModes 文件缺少 modes 时使用的模式
     * @return 分片；正文为空或非法时返回空分片
     */
    public static Shard parse(String text, List<String> fallbackModes) {
        List<String> modes = new ArrayList<>(fallbackModes);
        Shard shard = new Shard(modes);
        if (text == null || text.trim().isEmpty()) {
            return shard;
        }
        Map<String, Object> root;
        try {
            root = Json.parseObject(text);
        } catch (RuntimeException e) {
            shard.malformed = true;
            return shard;
        }
        Object modesValue = root.get("modes");
        if (modesValue instanceof List) {
            List<String> parsed = new ArrayList<>();
            for (Object item : (List<?>) modesValue) {
                if (item instanceof String) {
                    parsed.add((String) item);
                }
            }
            if (!parsed.isEmpty()) {
                modes = parsed;
                shard = new Shard(modes);
            }
        }
        Object playersValue = root.get("players");
        if (playersValue instanceof Map) {
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) playersValue).entrySet()) {
                if (!(entry.getKey() instanceof String) || !(entry.getValue() instanceof Map)) {
                    continue;
                }
                PlayerRecord record = PlayerRecord.parse(
                        (String) entry.getKey(), (Map<?, ?>) entry.getValue(), modes);
                if (record != null) {
                    shard.players.put(record.key(), record);
                }
            }
        }
        Object topValue = root.get("top");
        if (topValue instanceof Map) {
            for (String mode : modes) {
                Object list = ((Map<?, ?>) topValue).get(mode);
                List<String> keys = new ArrayList<>();
                if (list instanceof List) {
                    for (Object item : (List<?>) list) {
                        if (item instanceof String && shard.players.containsKey(item)) {
                            keys.add((String) item);
                        }
                    }
                }
                shard.top.put(mode, keys);
            }
        }
        // 文件里的 top 可能过期或缺失；用 players 重算一次最稳妥，
        // 但不能裁剪：未引用的记录可能正是因为别的模式满了才没进 top。
        return shard;
    }
}
