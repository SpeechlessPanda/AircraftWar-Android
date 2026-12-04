package edu.hitsz.ui;

import edu.hitsz.dao.ScoreRecord;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * @brief 把 {@link ScoreRecord} 映射成排行榜行数据。
 * <p>
 * 名次从 1 开始，顺序沿用 DAO 的排序结果，时间用固定格式。本类不依赖 Android，
 * 可以在 JVM 单测里直接验证——这也是它单独存在的原因：名次计算与文本格式
 * 属于数据变形，放在 Adapter 里就只能靠仪器测试覆盖。
 */
public final class LeaderboardRows {

    /** @brief 工具类不允许实例化。 */
    private LeaderboardRows() {
    }

    /**
     * @brief 一行排行榜的展示数据。
     * <p>
     * 只读：构造后不可修改，名次在映射时一次算好。字段都是值类型或字符串，
     * 因此 Adapter 复用行视图时不会互相影响。
     */
    public static final class Row {
        /** @brief 名次，从 1 开始。 */
        private final int rank;
        /** @brief 玩家名。 */
        private final String playerName;
        /** @brief 分数。 */
        private final int score;
        /** @brief 已格式化的时间文本。 */
        private final String formattedTime;

        /**
         * @brief 创建一行。
         *
         * @param rank          名次
         * @param playerName    玩家名
         * @param score         分数
         * @param formattedTime 格式化后的时间
         */
        Row(int rank, String playerName, int score, String formattedTime) {
            this.rank = rank;
            this.playerName = playerName;
            this.score = score;
            this.formattedTime = formattedTime;
        }

        /**
         * @brief 返回名次。
         * @return 名次
         */
        public int getRank() {
            return rank;
        }

        /**
         * @brief 返回玩家名。
         * @return 玩家名
         */
        public String getPlayerName() {
            return playerName;
        }

        /**
         * @brief 返回分数。
         * @return 分数
         */
        public int getScore() {
            return score;
        }

        /**
         * @brief 返回格式化后的时间。
         * @return 时间文本
         */
        public String getFormattedTime() {
            return formattedTime;
        }

        /**
         * @brief 拼成单行文本，供日志或纯文本展示使用。
         * @return 形如 {@code 1.  名字    980    2026-12-04 10:00:00}
         */
        public String toDisplayLine() {
            return rank + ".  " + playerName + "    " + score + "    " + formattedTime;
        }
    }

    /**
     * @brief 批量映射记录。
     * <p>
     * 用下标加一作为名次：DAO 已经排好序，位置就是名次。{@code null} 或空列表
     * 返回 {@link Collections#emptyList()}，调用方不必再判空。
     *
     * @param records 已排序的记录，可以为 {@code null}
     * @return 行数据列表
     */
    public static List<Row> fromRecords(List<ScoreRecord> records) {
        if (records == null || records.isEmpty()) {
            return Collections.emptyList();
        }
        List<Row> rows = new ArrayList<>(records.size());
        for (int i = 0; i < records.size(); i++) {
            ScoreRecord record = records.get(i);
            rows.add(new Row(i + 1, record.getPlayerName(), record.getScore(), record.getFormattedTime()));
        }
        return rows;
    }

    /**
     * @brief 生成结算页的成就描述。
     * <p>
     * 三种情况都归到“暂无成就”：{@code null}、空白串、以及已经写着“暂无成就”。
     * 第三种是幂等处理，避免调用方重复包一层前缀。
     *
     * @param achievementSummary 成就摘要，可以为 {@code null}
     * @return 带“成就：”前缀的文本
     */
    public static String formatAchievementSummary(String achievementSummary) {
        if (achievementSummary == null || achievementSummary.trim().isEmpty()
                || achievementSummary.trim().equals("暂无成就")) {
            return "成就：暂无成就";
        }
        return "成就：" + achievementSummary.trim();
    }
}
