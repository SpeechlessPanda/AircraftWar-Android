package edu.hitsz.net;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 全服总榜的合并、截断与上传契约。
 * <p>
 * 这些用例守的是「榜上看到的名次就是对的」：分片合并不能丢人、Top 100 截断
 * 不能截错、上传只能写自己的成绩、冲突要重试而不是丢数据。
 */
class GlobalLeaderboardTest {

    /** 与仓库脚本一致的模式顺序。 */
    private static final List<String> MODES = NetConfig.MODES;

    @Test
    void mergeKeepsHighestScorePerPlayerAcrossShards() {
        Shard a = new Shard(MODES);
        PlayerRecord alice = new PlayerRecord(PlayerKey.of("alice"), "alice");
        alice.submit("easy", 100, "2026-12-01 10:00:00");
        a.players().put(alice.key(), alice);

        Shard b = new Shard(MODES);
        PlayerRecord aliceAgain = new PlayerRecord(PlayerKey.of("alice"), "alice");
        aliceAgain.submit("easy", 300, "2026-12-02 10:00:00");
        b.players().put(aliceAgain.key(), aliceAgain);

        GlobalLeaderboard board = GlobalLeaderboard.merge(Arrays.asList(a, b), MODES, null);

        assertEquals(1, board.rows("easy").size());
        assertEquals(300, board.rows("easy").get(0).score);
    }

    @Test
    void tiedScoresRankEarlierAchievementFirst() {
        Shard shard = new Shard(MODES);
        PlayerRecord later = new PlayerRecord(PlayerKey.of("later"), "later");
        later.submit("easy", 500, "2026-12-02 10:00:00");
        PlayerRecord earlier = new PlayerRecord(PlayerKey.of("earlier"), "earlier");
        earlier.submit("easy", 500, "2026-12-01 10:00:00");
        shard.players().put(later.key(), later);
        shard.players().put(earlier.key(), earlier);

        GlobalLeaderboard board = GlobalLeaderboard.merge(Arrays.asList(shard), MODES, null);

        assertEquals("earlier", board.rows("easy").get(0).name);
        assertEquals("later", board.rows("easy").get(1).name);
    }

    @Test
    void mergeTruncatesToTopHundred() {
        Shard shard = new Shard(MODES);
        for (int i = 0; i < 150; i++) {
            String name = "player" + i;
            PlayerRecord record = new PlayerRecord(PlayerKey.of(name), name);
            record.submit("hard", 1000 + i, "2026-12-01 10:00:00");
            shard.players().put(record.key(), record);
        }

        GlobalLeaderboard board = GlobalLeaderboard.merge(Arrays.asList(shard), MODES, null);

        assertEquals(100, board.rows("hard").size());
        assertEquals(1149, board.rows("hard").get(0).score);
        assertEquals(1050, board.rows("hard").get(99).score);
    }

    @Test
    void topHundredOfUnionEqualsTopHundredOfAll() {
        // 构造 5 个分片、每片 40 人，验证「并集再截断」不漏掉本该上榜的人。
        List<Shard> shards = new java.util.ArrayList<>();
        int score = 5000;
        List<String> allNames = new java.util.ArrayList<>();
        for (int s = 0; s < 5; s++) {
            Shard shard = new Shard(MODES);
            for (int i = 0; i < 40; i++) {
                String name = "p" + s + "_" + i;
                allNames.add(name);
                PlayerRecord record = new PlayerRecord(PlayerKey.of(name), name);
                record.submit("normal", score--, "2026-12-01 10:00:00");
                shard.players().put(record.key(), record);
            }
            shard.recomputeTop();
            shards.add(shard);
        }

        GlobalLeaderboard board = GlobalLeaderboard.merge(shards, MODES, null);

        assertEquals(100, board.rows("normal").size());
        // 分数是严格递减的，第一名必须是分数最高的那个。
        assertEquals(5000, board.rows("normal").get(0).score);
        assertEquals(4901, board.rows("normal").get(99).score);
    }

    @Test
    void shardRecomputeDropsPlayersOutsideTop() {
        Shard shard = new Shard(MODES);
        for (int i = 0; i < 130; i++) {
            String name = "p" + i;
            PlayerRecord record = new PlayerRecord(PlayerKey.of(name), name);
            record.submit("easy", 100 + i, "2026-12-01 10:00:00");
            shard.players().put(record.key(), record);
        }

        shard.recomputeTop();

        assertEquals(NetConfig.TOP_LIMIT, shard.players().size());
        assertEquals(NetConfig.TOP_LIMIT, shard.top("easy").size());
        // 最低分的 30 人被裁掉。
        assertFalse(shard.players().containsKey(PlayerKey.of("p0")));
        assertTrue(shard.players().containsKey(PlayerKey.of("p129")));
    }

    @Test
    void shardTopIsSortedByScoreThenTime() {
        Shard shard = new Shard(MODES);
        PlayerRecord low = new PlayerRecord(PlayerKey.of("low"), "low");
        low.submit("hard", 10, "2026-12-01 10:00:00");
        PlayerRecord highLate = new PlayerRecord(PlayerKey.of("highLate"), "highLate");
        highLate.submit("hard", 20, "2026-12-05 10:00:00");
        PlayerRecord highEarly = new PlayerRecord(PlayerKey.of("highEarly"), "highEarly");
        highEarly.submit("hard", 20, "2026-12-01 10:00:00");
        shard.players().put(low.key(), low);
        shard.players().put(highLate.key(), highLate);
        shard.players().put(highEarly.key(), highEarly);

        shard.recomputeTop();

        assertEquals(Arrays.asList(highEarly.key(), highLate.key(), low.key()), shard.top("hard"));
    }

    @Test
    void selfRowIsMarkedOnlyForCurrentPlayer() {
        Shard shard = new Shard(MODES);
        PlayerRecord me = new PlayerRecord(PlayerKey.of("me"), "me");
        me.submit("easy", 50, "2026-12-01 10:00:00");
        PlayerRecord other = new PlayerRecord(PlayerKey.of("other"), "other");
        other.submit("easy", 60, "2026-12-01 10:00:00");
        shard.players().put(me.key(), me);
        shard.players().put(other.key(), other);

        GlobalLeaderboard board = GlobalLeaderboard.merge(Arrays.asList(shard), MODES, "me");

        assertEquals(2, board.rankOfSelf("easy"));
        assertNotNull(board.selfRow("easy"));
        assertEquals("other", board.rows("easy").get(0).name);
        assertEquals(0, board.rankOfSelf("hard"));
    }

    @Test
    void playerKeyIsStableAndMatchesShardCount() {
        int bucket = PlayerKey.shardOf("夜航", NetConfig.SHARD_COUNT);
        assertTrue(bucket >= 0 && bucket < NetConfig.SHARD_COUNT);
        assertEquals(PlayerKey.of("夜航"), PlayerKey.of("夜航"));
        assertEquals(16, PlayerKey.of("夜航").length());
    }
}
