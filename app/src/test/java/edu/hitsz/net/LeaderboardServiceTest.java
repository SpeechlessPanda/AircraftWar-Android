package edu.hitsz.net;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 网络门面的行为契约：拉榜、上传、冲突、降级。
 * <p>
 * 用 {@link FakeGitee} 模拟真实接口的怪癖，重点守这些用户能感知的结果：
 * 断网不能崩、坏分片只少不崩、上传只写自己的成绩、冲突要重试、没令牌要降级。
 */
class LeaderboardServiceTest {

    /** 固定地址前缀，与 {@link FakeGitee#extractPath} 的解析规则一致。 */
    private static final String RAW = "https://gitee.com/test/test/raw/master/";
    /** 固定 API 前缀。 */
    private static final String API = "https://gitee.com/api/v5/repos/test/test/contents/";

    /**
     * @brief 创建指向假网络的服务。
     *
     * @param fake  假网络
     * @param token 令牌
     * @return 服务
     */
    private static LeaderboardService service(FakeGitee fake, String token) {
        return new LeaderboardService(fake, token, RAW, API);
    }

    @Test
    void loadGlobalMergesAllShards() {
        FakeGitee fake = new FakeGitee();
        for (int i = 0; i < NetConfig.SHARD_COUNT; i++) {
            fake.put(NetConfig.leaderboardShardPath(i), new Shard(NetConfig.MODES).toJson());
        }
        Shard first = Shard.parse(fake.text(NetConfig.leaderboardShardPath(0)), NetConfig.MODES);
        PlayerRecord a = new PlayerRecord(PlayerKey.of("a"), "a");
        a.submit("easy", 10, "2026-12-01 10:00:00");
        first.players().put(a.key(), a);
        first.recomputeTop();
        fake.put(NetConfig.leaderboardShardPath(PlayerKey.shardOf("a", NetConfig.SHARD_COUNT)),
                first.toJson());

        NetResult<GlobalLeaderboard> result = service(fake, "").loadGlobal("a");

        assertTrue(result.isOk());
        assertEquals(1, result.value.rows("easy").size());
        assertEquals(1, result.value.rankOfSelf("easy"));
    }

    @Test
    void loadGlobalFailsOnlyWhenEveryShardFails() {
        FakeGitee fake = new FakeGitee();
        fake.offline = true;

        NetResult<GlobalLeaderboard> result = service(fake, "").loadGlobal("a");

        assertFalse(result.isOk());
        assertEquals(NetStatus.OFFLINE, result.status);
        assertNull(result.value);
    }

    @Test
    void loadGlobalToleratesOneBrokenShard() {
        FakeGitee fake = new FakeGitee();
        for (int i = 0; i < NetConfig.SHARD_COUNT; i++) {
            fake.put(NetConfig.leaderboardShardPath(i), new Shard(NetConfig.MODES).toJson());
        }
        fake.put(NetConfig.leaderboardShardPath(1), "{ this is not json ");

        NetResult<GlobalLeaderboard> result = service(fake, "").loadGlobal("a");

        assertTrue(result.isOk());
        assertTrue(result.message.contains("部分"));
    }

    @Test
    void loadGlobalHandlesMissingShardFile() {
        FakeGitee fake = new FakeGitee();
        // 一个文件都不放：全部 404，视为空榜而不是失败。

        NetResult<GlobalLeaderboard> result = service(fake, "").loadGlobal("a");

        assertTrue(result.isOk());
        assertTrue(result.value.rows("easy").isEmpty());
    }

    @Test
    void uploadWritesOnlyOwnScore() {
        FakeGitee fake = new FakeGitee();
        for (int i = 0; i < NetConfig.SHARD_COUNT; i++) {
            fake.put(NetConfig.leaderboardShardPath(i), new Shard(NetConfig.MODES).toJson());
        }
        Map<String, BestScore> best = new LinkedHashMap<>();
        best.put("easy", new BestScore(240, "2026-12-07 13:57:15"));

        NetResult<Boolean> result = service(fake, "tok").uploadGlobal("Tester", best);

        assertTrue(result.isOk());
        int shardIndex = PlayerKey.shardOf("Tester", NetConfig.SHARD_COUNT);
        Shard written = Shard.parse(fake.text(NetConfig.leaderboardShardPath(shardIndex)),
                NetConfig.MODES);
        PlayerRecord record = written.players().get(PlayerKey.of("Tester"));
        assertNotNull(record);
        assertEquals("Tester", record.name());
        assertEquals(240, record.best("easy").score());
        assertNull(record.best("normal"));
    }

    @Test
    void uploadKeepsExistingHigherRemoteScore() {
        FakeGitee fake = new FakeGitee();
        int shardIndex = PlayerKey.shardOf("Tester", NetConfig.SHARD_COUNT);
        Shard shard = new Shard(NetConfig.MODES);
        PlayerRecord record = new PlayerRecord(PlayerKey.of("Tester"), "Tester");
        record.submit("easy", 900, "2026-12-05 10:00:00");
        shard.players().put(record.key(), record);
        shard.recomputeTop();
        for (int i = 0; i < NetConfig.SHARD_COUNT; i++) {
            fake.put(NetConfig.leaderboardShardPath(i), new Shard(NetConfig.MODES).toJson());
        }
        fake.put(NetConfig.leaderboardShardPath(shardIndex), shard.toJson());

        Map<String, BestScore> best = new LinkedHashMap<>();
        best.put("easy", new BestScore(100, "2026-12-07 10:00:00"));
        NetResult<Boolean> result = service(fake, "tok").uploadGlobal("Tester", best);

        assertTrue(result.isOk());
        assertEquals(Boolean.FALSE, result.value);
        Shard written = Shard.parse(fake.text(NetConfig.leaderboardShardPath(shardIndex)),
                NetConfig.MODES);
        assertEquals(900, written.players().get(PlayerKey.of("Tester")).best("easy").score());
    }

    @Test
    void uploadRetriesOnConflictAndSucceeds() {
        FakeGitee fake = new FakeGitee();
        for (int i = 0; i < NetConfig.SHARD_COUNT; i++) {
            fake.put(NetConfig.leaderboardShardPath(i), new Shard(NetConfig.MODES).toJson());
        }
        fake.conflictsToInject = 2;
        Map<String, BestScore> best = new LinkedHashMap<>();
        best.put("hard", new BestScore(777, "2026-12-07 10:00:00"));

        NetResult<Boolean> result = service(fake, "tok").uploadGlobal("Tester", best);

        assertTrue(result.isOk());
        int shardIndex = PlayerKey.shardOf("Tester", NetConfig.SHARD_COUNT);
        Shard written = Shard.parse(fake.text(NetConfig.leaderboardShardPath(shardIndex)),
                NetConfig.MODES);
        assertEquals(777, written.players().get(PlayerKey.of("Tester")).best("hard").score());
    }

    @Test
    void uploadReportsConflictAfterRepeatedFailures() {
        FakeGitee fake = new FakeGitee();
        for (int i = 0; i < NetConfig.SHARD_COUNT; i++) {
            fake.put(NetConfig.leaderboardShardPath(i), new Shard(NetConfig.MODES).toJson());
        }
        fake.conflictsToInject = 99;
        Map<String, BestScore> best = new LinkedHashMap<>();
        best.put("hard", new BestScore(777, "2026-12-07 10:00:00"));

        NetResult<Boolean> result = service(fake, "tok").uploadGlobal("Tester", best);

        assertFalse(result.isOk());
        assertEquals(NetStatus.CONFLICT, result.status);
    }

    @Test
    void uploadWithoutTokenDegradesToReadOnly() {
        FakeGitee fake = new FakeGitee();
        Map<String, BestScore> best = new LinkedHashMap<>();
        best.put("easy", new BestScore(1, "2026-12-07 10:00:00"));

        NetResult<Boolean> result = service(fake, "").uploadGlobal("Tester", best);

        assertFalse(result.isOk());
        assertEquals(NetStatus.NO_TOKEN, result.status);
        assertTrue(fake.calls.isEmpty());
    }

    @Test
    void uploadFailsOffline() {
        FakeGitee fake = new FakeGitee();
        fake.offline = true;
        Map<String, BestScore> best = new LinkedHashMap<>();
        best.put("easy", new BestScore(1, "2026-12-07 10:00:00"));

        NetResult<Boolean> result = service(fake, "tok").uploadGlobal("Tester", best);

        assertFalse(result.isOk());
        assertEquals(NetStatus.OFFLINE, result.status);
    }

    @Test
    void uploadRejectsEmptyName() {
        FakeGitee fake = new FakeGitee();
        Map<String, BestScore> best = new LinkedHashMap<>();
        best.put("easy", new BestScore(1, "2026-12-07 10:00:00"));

        NetResult<Boolean> result = service(fake, "tok").uploadGlobal("   ", best);

        assertFalse(result.isOk());
        assertEquals(NetStatus.UNSUPPORTED, result.status);
    }

    @Test
    void challengeAttemptsTakeTheLargerSide() {
        FakeGitee fake = new FakeGitee();
        Challenge challenge = new Challenge("2026-12-07", "t", "hard", 42L, 1.0, 3, "",
                java.util.Collections.singletonList("r"));
        int shardIndex = PlayerKey.shardOf("Tester", NetConfig.SHARD_COUNT);
        Shard shard = new Shard(java.util.Collections.singletonList(NetConfig.CHALLENGE_MODE));
        PlayerRecord record = new PlayerRecord(PlayerKey.of("Tester"), "Tester");
        record.submit(NetConfig.CHALLENGE_MODE, 500, "2026-12-07 09:00:00");
        record.setAttempts(2);
        shard.players().put(record.key(), record);
        shard.recomputeTop();
        for (int i = 0; i < NetConfig.SHARD_COUNT; i++) {
            fake.put(challenge.shardPath(i),
                    new Shard(java.util.Collections.singletonList(NetConfig.CHALLENGE_MODE)).toJson());
        }
        fake.put(challenge.shardPath(shardIndex), shard.toJson());

        // 本机只记了 1 次，远端 2 次：上传后必须是 2，不能回退。
        NetResult<Boolean> result = service(fake, "tok")
                .uploadChallenge(challenge, "Tester", 600, "2026-12-07 10:00:00", 1);

        assertTrue(result.isOk());
        Shard written = Shard.parse(fake.text(challenge.shardPath(shardIndex)),
                java.util.Collections.singletonList(NetConfig.CHALLENGE_MODE));
        assertEquals(Integer.valueOf(2), written.players().get(PlayerKey.of("Tester")).attempts());
        assertEquals(600, written.players().get(PlayerKey.of("Tester"))
                .best(NetConfig.CHALLENGE_MODE).score());
    }

    @Test
    void challengeAttemptsAreCappedAtMax() {
        FakeGitee fake = new FakeGitee();
        Challenge challenge = new Challenge("2026-12-08", "t", "hard", 42L, 1.0, 3, "",
                java.util.Collections.singletonList("r"));
        for (int i = 0; i < NetConfig.SHARD_COUNT; i++) {
            fake.put(challenge.shardPath(i),
                    new Shard(java.util.Collections.singletonList(NetConfig.CHALLENGE_MODE)).toJson());
        }

        NetResult<Boolean> result = service(fake, "tok")
                .uploadChallenge(challenge, "Tester", 10, "2026-12-08 10:00:00", 99);

        assertTrue(result.isOk());
        int shardIndex = PlayerKey.shardOf("Tester", NetConfig.SHARD_COUNT);
        Shard written = Shard.parse(fake.text(challenge.shardPath(shardIndex)),
                java.util.Collections.singletonList(NetConfig.CHALLENGE_MODE));
        assertEquals(Integer.valueOf(3), written.players().get(PlayerKey.of("Tester")).attempts());
    }

    @Test
    void loadAttemptsReturnsNullWhenOffline() {
        FakeGitee fake = new FakeGitee();
        fake.offline = true;
        Challenge challenge = new Challenge("2026-12-07", "t", "hard", 42L, 1.0, 3, "",
                java.util.Collections.singletonList("r"));

        assertNull(service(fake, "tok").loadAttempts(challenge, "Tester"));
    }

    @Test
    void loadIndexFallsBackToFirstChallengeWhenLatestMissing() {
        FakeGitee fake = new FakeGitee();
        fake.put("challenges/index.json",
                "{\"schema\":1,\"challenges\":[{\"id\":\"2026-12-06\"},{\"id\":\"2026-12-05\"}]}");

        NetResult<ChallengeIndex> result = service(fake, "").loadIndex();

        assertTrue(result.isOk());
        assertTrue(result.value.hasChallenge());
        assertEquals("2026-12-06", result.value.latest());
    }

    @Test
    void loadIndexReportsEmptyRemote() {
        FakeGitee fake = new FakeGitee();
        fake.put("challenges/index.json", "{\"schema\":1,\"latest\":\"\",\"challenges\":[]}");

        NetResult<ChallengeIndex> result = service(fake, "").loadIndex();

        assertTrue(result.isOk());
        assertFalse(result.value.hasChallenge());
    }

    @Test
    void loadChallengeRejectsMalformedDefinition() {
        FakeGitee fake = new FakeGitee();
        fake.put("challenges/2026-12-07.json", "{\"schema\":1}");

        NetResult<Challenge> result = service(fake, "").loadChallenge("2026-12-07");

        assertFalse(result.isOk());
        assertEquals(NetStatus.UNSUPPORTED, result.status);
    }

    @Test
    void loadChallengeBoardUsesChallengeMode() {
        FakeGitee fake = new FakeGitee();
        Challenge challenge = new Challenge("2026-12-07", "t", "hard", 42L, 1.0, 3, "",
                java.util.Collections.singletonList("r"));
        Shard shard = new Shard(java.util.Collections.singletonList(NetConfig.CHALLENGE_MODE));
        PlayerRecord a = new PlayerRecord(PlayerKey.of("a"), "a");
        a.submit(NetConfig.CHALLENGE_MODE, 100, "2026-12-07 10:00:00");
        shard.players().put(a.key(), a);
        shard.recomputeTop();
        for (int i = 0; i < NetConfig.SHARD_COUNT; i++) {
            fake.put(challenge.shardPath(i),
                    new Shard(java.util.Collections.singletonList(NetConfig.CHALLENGE_MODE)).toJson());
        }
        fake.put(challenge.shardPath(PlayerKey.shardOf("a", NetConfig.SHARD_COUNT)), shard.toJson());

        NetResult<GlobalLeaderboard> result = service(fake, "").loadChallengeBoard(challenge, "a");

        assertTrue(result.isOk());
        assertEquals(1, result.value.rows(NetConfig.CHALLENGE_MODE).size());
        assertEquals(1, result.value.rankOfSelf(NetConfig.CHALLENGE_MODE));
    }

    /**
     * @brief 改名把旧键的记录搬到新键，分数与时间不变。
     * <p>
     * 键是名字的哈希，改名后玩家会落到另一个分片；只改 name 字段而不搬键，
     * 合并榜单时新旧两个键会各出现一次，看起来像两个人。
     */
    @Test
    void renameMovesRecordToNewKey() {
        FakeGitee fake = new FakeGitee();
        for (int i = 0; i < NetConfig.SHARD_COUNT; i++) {
            fake.put(NetConfig.leaderboardShardPath(i), new Shard(NetConfig.MODES).toJson());
        }
        Map<String, BestScore> best = new LinkedHashMap<>();
        best.put("easy", new BestScore(240, "2026-12-08 10:00:00"));
        service(fake, "tok").uploadGlobal("OldName", best);

        NetResult<Integer> renamed = service(fake, "tok").renamePlayer("OldName", "NewName");

        assertTrue(renamed.isOk());
        GlobalLeaderboard board = service(fake, "").loadGlobal("NewName").value;
        assertEquals(1, board.rows("easy").size());
        assertEquals("NewName", board.rows("easy").get(0).name);
        assertEquals(240, board.rows("easy").get(0).score);
        assertEquals("2026-12-08 10:00:00", board.rows("easy").get(0).time);
        assertTrue(board.rows("easy").get(0).self);
    }

    /**
     * @brief 改名不会丢掉新名字下已有的更高分。
     */
    @Test
    void renameKeepsHigherScoreAlreadyOnNewName() {
        FakeGitee fake = new FakeGitee();
        for (int i = 0; i < NetConfig.SHARD_COUNT; i++) {
            fake.put(NetConfig.leaderboardShardPath(i), new Shard(NetConfig.MODES).toJson());
        }
        Map<String, BestScore> low = new LinkedHashMap<>();
        low.put("easy", new BestScore(100, "2026-12-08 09:00:00"));
        service(fake, "tok").uploadGlobal("OldName", low);
        Map<String, BestScore> high = new LinkedHashMap<>();
        high.put("easy", new BestScore(300, "2026-12-08 08:00:00"));
        service(fake, "tok").uploadGlobal("NewName", high);

        service(fake, "tok").renamePlayer("OldName", "NewName");

        GlobalLeaderboard board = service(fake, "").loadGlobal("NewName").value;
        assertEquals(1, board.rows("easy").size());
        assertEquals(300, board.rows("easy").get(0).score);
    }

    /**
     * @brief 没有令牌时改名只报只读，不静默成功。
     */
    @Test
    void renameWithoutTokenReportsNoToken() {
        FakeGitee fake = new FakeGitee();
        NetResult<Integer> result = service(fake, "").renamePlayer("A", "B");
        assertEquals(NetStatus.NO_TOKEN, result.status);
    }
}
