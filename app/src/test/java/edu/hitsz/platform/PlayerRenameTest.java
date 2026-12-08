package edu.hitsz.platform;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

import edu.hitsz.dao.ScoreRecord;
import edu.hitsz.dao.ScoreRecordDaoFactory;
import edu.hitsz.dao.ScoreStorage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 改名的本机部分：三档难度一起改，成绩与时间不动，其他玩家不受影响。
 * <p>
 * 这是「一个客户端只有一个用户」的核心约束。失败时会出现新旧两个名字在榜上并存，
 * 从界面上看像是两个人，很难察觉。
 */
class PlayerRenameTest {

    /** 三档难度键。 */
    private static final List<String> MODES = Arrays.asList("easy", "normal", "hard");

    /** 临时存储目录。 */
    @TempDir
    Path tempDir;

    /** 切到文件实现并把存储指到临时目录。 */
    @BeforeEach
    void useFileStorage() {
        ScoreRecordDaoFactory.install(null);
        ScoreStorage.setBaseDir(tempDir);
    }

    /** 清理注入状态。 */
    @AfterEach
    void cleanup() {
        ScoreRecordDaoFactory.install(null);
    }

    /**
     * @brief 三档难度里属于旧名字的记录全部改到新名字。
     */
    @Test
    void renamesAcrossAllDifficulties() {
        for (String mode : MODES) {
            ScoreRecordDaoFactory.create(mode).add(record("OldName", 100, "2026-12-08 10:00:00"));
        }

        int changed = PlayerRename.renameLocal(null, MODES, "OldName", "NewName");

        assertEquals(3, changed);
        for (String mode : MODES) {
            List<ScoreRecord> rows = ScoreRecordDaoFactory.create(mode).getAllSorted();
            assertEquals(1, rows.size());
            assertEquals("NewName", rows.get(0).getPlayerName());
        }
    }

    /**
     * @brief 成绩与达成时间必须原样保留：改名不是改分。
     */
    @Test
    void keepsScoreAndTime() {
        ScoreRecordDaoFactory.create("easy").add(record("OldName", 240, "2026-12-08 10:00:00"));

        PlayerRename.renameLocal(null, MODES, "OldName", "NewName");

        ScoreRecord row = ScoreRecordDaoFactory.create("easy").getAllSorted().get(0);
        assertEquals(240, row.getScore());
        assertEquals("2026-12-08 10:00:00", row.getFormattedTime());
        assertEquals("NewName", row.getPlayerName());
    }

    /**
     * @brief 其他玩家的记录不受影响。
     */
    @Test
    void leavesOtherPlayersAlone() {
        ScoreRecordDaoFactory.create("easy").add(record("OldName", 100, "2026-12-08 10:00:00"));
        ScoreRecordDaoFactory.create("easy").add(record("SomeoneElse", 300, "2026-12-08 09:00:00"));

        PlayerRename.renameLocal(null, MODES, "OldName", "NewName");

        List<ScoreRecord> rows = ScoreRecordDaoFactory.create("easy").getAllSorted();
        assertEquals(2, rows.size());
        // 降序：300 在前。
        assertEquals("SomeoneElse", rows.get(0).getPlayerName());
        assertEquals("NewName", rows.get(1).getPlayerName());
    }

    /**
     * @brief 新旧同名、空名、非法名都不做任何事。
     */
    @Test
    void ignoresNoOpOrInvalidRenames() {
        ScoreRecordDaoFactory.create("easy").add(record("OldName", 100, "2026-12-08 10:00:00"));

        assertEquals(0, PlayerRename.renameLocal(null, MODES, "OldName", "OldName"));
        assertEquals(0, PlayerRename.renameLocal(null, MODES, "", "NewName"));
        assertEquals(0, PlayerRename.renameLocal(null, MODES, "OldName", ""));

        assertEquals("OldName",
                ScoreRecordDaoFactory.create("easy").getAllSorted().get(0).getPlayerName());
    }

    /**
     * @brief 名字里的英文逗号会被清洗成中文逗号，与排行榜格式保持一致。
     */
    @Test
    void sanitizesCommaInNewName() {
        ScoreRecordDaoFactory.create("easy").add(record("OldName", 100, "2026-12-08 10:00:00"));

        PlayerRename.renameLocal(null, MODES, "OldName", "A,B");

        String name = ScoreRecordDaoFactory.create("easy").getAllSorted().get(0).getPlayerName();
        assertTrue(name.contains("，"), "逗号应被替换成中文逗号，实际：" + name);
        assertFalse(name.contains(","), "不应残留英文逗号，实际：" + name);
    }

    /**
     * @brief 造一条记录。
     *
     * @param name  玩家名
     * @param score 分数
     * @param time  达成时间
     * @return 记录
     */
    private static ScoreRecord record(String name, int score, String time) {
        return new ScoreRecord(name, score, LocalDateTime.parse(time.replace(' ', 'T')));
    }
}
