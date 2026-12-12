package edu.hitsz.net;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * @brief 合并后的全服榜单：每模式前 100 名。
 * <p>
 * 由 {@link LeaderboardService#loadGlobal()} 产出，交给界面直接渲染。
 * 名次就是列表下标加一，不再二次计算。
 */
public final class GlobalLeaderboard {

    /** @brief 一行：名次由下标决定，这里只带数据。 */
    public static final class Row {
        /** @brief 玩家名。 */
        public final String name;
        /** @brief 分数。 */
        public final int score;
        /** @brief 达成时间。 */
        public final String time;
        /** @brief 是否就是当前玩家。 */
        public final boolean self;

        /**
         * @brief 创建一行。
         *
         * @param name  玩家名
         * @param score 分数
         * @param time  达成时间
         * @param self  是否当前玩家
         */
        Row(String name, int score, String time, boolean self) {
            this.name = name;
            this.score = score;
            this.time = time;
            this.self = self;
        }
    }

    /** @brief 模式 → 行列表。 */
    private final Map<String, List<Row>> rows;

    /**
     * @brief 创建榜单。
     *
     * @param rows 模式 → 行
     */
    GlobalLeaderboard(Map<String, List<Row>> rows) {
        this.rows = Collections.unmodifiableMap(rows);
    }

    /**
     * @brief 取某模式的行。
     *
     * @param mode 模式键
     * @return 行列表，模式不存在时返回空列表
     */
    public List<Row> rows(String mode) {
        List<Row> list = rows.get(mode);
        return list == null ? Collections.<Row>emptyList() : list;
    }

    /**
     * @brief 当前玩家在某模式的名次。
     *
     * @param mode 模式键
     * @return 名次（从 1 开始），未上榜时返回 0
     */
    public int rankOfSelf(String mode) {
        List<Row> list = rows(mode);
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).self) {
                return i + 1;
            }
        }
        return 0;
    }

    /**
     * @brief 当前玩家在某模式的成绩行。
     *
     * @param mode 模式键
     * @return 行，未上榜时返回 {@code null}
     */
    public Row selfRow(String mode) {
        for (Row row : rows(mode)) {
            if (row.self) {
                return row;
            }
        }
        return null;
    }

    /**
     * @brief 合并若干分片为全服榜单。
     * <p>
     * 每个玩家在每个模式只保留最高分，然后按「分数降序、同分时间升序」
     * 排序取前 {@link NetConfig#TOP_LIMIT} 名。
     * <p>
     * 正确性：某个玩家若进入全服前 100，则分数不低于他的人不足 100；
     * 他所在分片里分数不低于他的人只会更少，所以他一定在该分片的前 100，
     * 不会被分片裁剪丢弃。因此「并集再截断」与「全量排序再截断」等价。
     *
     * @param shards    各分片
     * @param modes     模式键
     * @param selfName  当前玩家名，用于标记自己，可以为 {@code null}
     * @return 合并结果
     */
    public static GlobalLeaderboard merge(List<Shard> shards, List<String> modes, String selfName) {
        String selfKey = selfName == null || selfName.trim().isEmpty()
                ? null : PlayerKey.of(selfName);
        Map<String, PlayerRecord> merged = new LinkedHashMap<>();
        for (Shard shard : shards) {
            if (shard == null) {
                continue;
            }
            for (PlayerRecord record : shard.players().values()) {
                PlayerRecord target = merged.get(record.key());
                if (target == null) {
                    target = new PlayerRecord(record.key(), record.name());
                    merged.put(record.key(), target);
                }
                for (String mode : modes) {
                    BestScore incoming = record.best(mode);
                    if (incoming == null) {
                        continue;
                    }
                    BestScore current = target.best(mode);
                    if (current == null || Shard.compare(incoming, current) < 0) {
                        target.put(mode, incoming.score(), incoming.time());
                    }
                }
            }
        }
        Map<String, List<Row>> rows = new LinkedHashMap<>();
        for (String mode : modes) {
            List<PlayerRecord> ranked = new ArrayList<>();
            for (PlayerRecord record : merged.values()) {
                if (record.best(mode) != null) {
                    ranked.add(record);
                }
            }
            Collections.sort(ranked, (a, b) -> Shard.compare(a.best(mode), b.best(mode)));
            List<Row> list = new ArrayList<>(Math.min(ranked.size(), NetConfig.TOP_LIMIT));
            for (int i = 0; i < ranked.size() && i < NetConfig.TOP_LIMIT; i++) {
                PlayerRecord record = ranked.get(i);
                BestScore score = record.best(mode);
                list.add(new Row(record.name(), score.score(), score.time(),
                        selfKey != null && selfKey.equals(record.key())));
            }
            rows.put(mode, Collections.unmodifiableList(list));
        }
        return new GlobalLeaderboard(rows);
    }
}
