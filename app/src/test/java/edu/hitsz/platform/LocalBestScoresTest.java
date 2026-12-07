package edu.hitsz.platform;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Map;

import edu.hitsz.application.PlayerNameRules;
import edu.hitsz.dao.ScoreRecord;
import edu.hitsz.dao.ScoreRecordDaoFactory;
import edu.hitsz.dao.ScoreStorage;
import edu.hitsz.net.BestScore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 上传数据源的行为契约：只取「当前玩家」的历史最好成绩。
 * <p>
 * 这条规则曾经出过错：早期实现直接取榜单第一条，把同设备上别人的高分
 * 当成本人的成绩传了上去。下面的用例专门守住这一点。
 */
class LocalBestScoresTest {

    /** 临时存储目录。 */
    @TempDir
    Path tempDir;

    /**
     * 把 DAO 切回文件实现并指到临时目录。
     * <p>
     * 单测里不注入 Context，{@code ScoreRecordDaoFactory} 会回落到文件实现；
     * 这里显式清一次，避免别的用例残留的 Context 影响结果。
     */
    @BeforeEach
    void useFileStorage() {
        ScoreRecordDaoFactory.install(null);
        ScoreStorage.setBaseDir(tempDir);
    }

    /**
     * 清理注入状态。
     */
    @AfterEach
    void cleanup() {
        ScoreRecordDaoFactory.install(null);
    }

    @Test
    void readIgnoresOtherPlayersHigherScores() {
        ScoreRecordDaoFactory.create("easy").add(record("Bob", 865, "2026-12-04 01:04:13"));
        ScoreRecordDaoFactory.create("easy").add(record("Carol", 742, "2026-12-04 01:05:07"));
        ScoreRecordDaoFactory.create("easy").add(record("Tester", 240, "2026-12-07 13:57:15"));

        Map<String, BestScore> best = LocalBestScores.read("Tester", Arrays.asList("easy"));

        assertEquals(1, best.size());
        assertEquals(240, best.get("easy").score());
        assertEquals("2026-12-07 13:57:15", best.get("easy").time());
    }

    @Test
    void readSkipsModesWithoutPlayerRecords() {
        ScoreRecordDaoFactory.create("easy").add(record("Tester", 240, "2026-12-07 13:57:15"));
        ScoreRecordDaoFactory.create("normal").add(record("Bob", 900, "2026-12-07 13:57:15"));

        Map<String, BestScore> best = LocalBestScores.read("Tester", Arrays.asList("easy", "normal", "hard"));

        assertEquals(1, best.size());
        assertTrue(best.containsKey("easy"));
        assertFalse(best.containsKey("normal"));
    }

    @Test
    void readSkipsZeroScores() {
        ScoreRecordDaoFactory.create("hard").add(record("Tester", 0, "2026-12-07 13:57:15"));

        Map<String, BestScore> best = LocalBestScores.read("Tester", Arrays.asList("hard"));

        assertTrue(best.isEmpty());
    }

    @Test
    void readReturnsEmptyForBlankName() {
        ScoreRecordDaoFactory.create("easy").add(record("Tester", 240, "2026-12-07 13:57:15"));

        assertTrue(LocalBestScores.read("", Arrays.asList("easy")).isEmpty());
        assertTrue(LocalBestScores.read("   ", Arrays.asList("easy")).isEmpty());
    }

    @Test
    void readMatchesSanitizedName() {
        // 玩家名里的英文逗号会被清洗成中文逗号；存储里也是清洗后的形式。
        String raw = "a,b";
        String stored = PlayerNameRules.sanitize(raw);
        ScoreRecordDaoFactory.create("easy").add(record(stored, 123, "2026-12-07 13:57:15"));

        Map<String, BestScore> best = LocalBestScores.read(raw, Arrays.asList("easy"));

        assertEquals(123, best.get("easy").score());
    }

    @Test
    void bestAndHasScoreAlsoFilterByPlayer() {
        ScoreRecordDaoFactory.create("normal").add(record("Bob", 900, "2026-12-07 13:57:15"));
        ScoreRecordDaoFactory.create("normal").add(record("Tester", 50, "2026-12-07 13:57:15"));

        assertEquals(50, LocalBestScores.best("Tester", "normal"));
        assertEquals(0, LocalBestScores.best("Nobody", "normal"));
        assertTrue(LocalBestScores.hasScore("Tester", "normal"));
        assertFalse(LocalBestScores.hasScore("Nobody", "normal"));
    }

    /**
     * @brief 造一条记录。
     *
     * @param name  玩家名
     * @param score 分数
     * @param time  时间
     * @return 记录
     */
    private static ScoreRecord record(String name, int score, String time) {
        return new ScoreRecord(name, score, LocalDateTime.parse(time.replace(' ', 'T')));
    }
}
