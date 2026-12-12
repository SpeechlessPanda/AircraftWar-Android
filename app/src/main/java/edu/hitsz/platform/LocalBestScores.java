package edu.hitsz.platform;

import android.content.Context;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import edu.hitsz.dao.ScoreRecord;
import edu.hitsz.dao.ScoreRecordDaoFactory;
import edu.hitsz.net.BestScore;

/**
 * @brief 从本机排行榜里取出三模式历史最好成绩，作为上传总榜的数据源。
 * <p>
 * 上传的是「历史最好」而不是「本局成绩」：玩家点一次按钮就把三种模式的最好
 * 成绩一起同步，不需要每种模式分别点上传。
 * <p>
 * 只依赖 {@link ScoreRecordDaoFactory} 与 {@code ScoreRecord}，不直接接触
 * SQLite：DAO 由工厂按介质选择，单测可以注入文件实现。
 */
public final class LocalBestScores {

    /** @brief 时间格式，与仓库协议一致。 */
    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** @brief 工具类不允许实例化。 */
    private LocalBestScores() {
    }

    /**
     * @brief 读取某个玩家在三种模式下的本机最好成绩。
     * <p>
     * <b>必须按玩家名过滤</b>：本机排行榜里可能有多个人（同一台设备换过名字，
     * 或测试时手动加过记录）。取「榜单第一条」会把别人的高分当成自己的传上去。
     * <p>
     * 某个模式没有该玩家的记录时，结果里不出现该模式——上传逻辑会跳过它，
     * 不会把「0 分」当成成绩顶到榜上。
     *
     * @param playerName 玩家名，按 {@link edu.hitsz.application.PlayerNameRules} 清洗后比较
     * @param modes      模式键
     * @return 模式 → 最好成绩
     */
    public static Map<String, BestScore> read(String playerName, List<String> modes) {
        Map<String, BestScore> result = new LinkedHashMap<>();
        String target = edu.hitsz.application.PlayerNameRules.sanitize(playerName);
        if (!edu.hitsz.application.PlayerNameRules.isUsable(target)) {
            return result;
        }
        for (String mode : modes) {
            List<ScoreRecord> records = ScoreRecordDaoFactory.create(mode).getAllSorted();
            ScoreRecord best = null;
            for (ScoreRecord record : records) {
                if (!target.equals(record.getPlayerName())) {
                    continue;
                }
                // getAllSorted 已按分数降序，第一个匹配的就是该玩家的最好成绩。
                best = record;
                break;
            }
            if (best == null || best.getScore() <= 0) {
                continue;
            }
            result.put(mode, new BestScore(best.getScore(), best.getRecordTime().format(FORMATTER)));
        }
        return result;
    }

    /**
     * @brief 三种模式的固定顺序。
     *
     * @return 不可修改的列表
     */
    public static List<String> modes() {
        return edu.hitsz.net.NetConfig.MODES;
    }

    /**
     * @brief 当前时间，按协议格式。
     *
     * @return {@code yyyy-MM-dd HH:mm:ss}
     */
    public static String now() {
        return LocalDateTime.now().format(FORMATTER);
    }

    /**
     * @brief 某个模式下该玩家本机是否有成绩。
     *
     * @param playerName 玩家名
     * @param mode       模式键
     * @return 有该玩家的记录且分数大于 0 时返回 {@code true}
     */
    public static boolean hasScore(String playerName, String mode) {
        return best(playerName, mode) > 0;
    }

    /**
     * @brief 该玩家某模式本机最好成绩。
     *
     * @param playerName 玩家名
     * @param mode       模式键
     * @return 分数，没有记录时返回 0
     */
    public static int best(String playerName, String mode) {
        String target = edu.hitsz.application.PlayerNameRules.sanitize(playerName);
        if (!edu.hitsz.application.PlayerNameRules.isUsable(target)) {
            return 0;
        }
        for (ScoreRecord record : ScoreRecordDaoFactory.create(mode).getAllSorted()) {
            if (target.equals(record.getPlayerName())) {
                return Math.max(0, record.getScore());
            }
        }
        return 0;
    }

    /**
     * @brief 卸载注入的 Context，恢复到文件实现。仅供测试清理。
     */
    public static void detach(Context ignored) {
        ScoreRecordDaoFactory.install(null);
    }
}
