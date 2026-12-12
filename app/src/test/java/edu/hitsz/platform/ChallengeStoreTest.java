package edu.hitsz.platform;

import android.content.Context;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import edu.hitsz.support.FakeContext;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 本机挑战账本的行为契约。
 * <p>
 * 这些数字直接决定玩家还能挑战几次，错一次就会让人白白多打或少打一局，
 * 所以每条规则都单独断言：消耗只加不减、合并取较大、上限夹取、刷新纪录才清除上传标记。
 */
class ChallengeStoreTest {

    /** 测试用挑战标识。 */
    private static final String ID = "2026-12-07";

    /** 每个用例都从干净账本开始。 */
    @BeforeEach
    void reset() {
        FakeContext.reset();
    }

    /**
     * @brief 新建一个共享同一份内存偏好的 Context。
     *
     * @return Context
     */
    private static Context context() {
        return FakeContext.create();
    }

    @Test
    void attemptsStartAtZeroAndIncrementByConsume() {
        Context context = context();

        assertEquals(0, ChallengeStore.attempts(context, ID));
        assertEquals(1, ChallengeStore.consumeAttempt(context, ID));
        assertEquals(2, ChallengeStore.consumeAttempt(context, ID));
        assertEquals(2, ChallengeStore.attempts(context, ID));
    }

    @Test
    void setAttemptsNeverGoesNegative() {
        Context context = context();

        ChallengeStore.setAttempts(context, ID, -3);

        assertEquals(0, ChallengeStore.attempts(context, ID));
    }

    @Test
    void recordBestOnlyKeepsHigherScore() {
        Context context = context();

        assertTrue(ChallengeStore.recordBest(context, ID, 100, "2026-12-07 10:00:00"));
        assertFalse(ChallengeStore.recordBest(context, ID, 100, "2026-12-07 11:00:00"));
        assertFalse(ChallengeStore.recordBest(context, ID, 99, "2026-12-07 12:00:00"));
        assertEquals(100, ChallengeStore.best(context, ID));
        assertEquals("2026-12-07 10:00:00", ChallengeStore.bestTime(context, ID));
        assertTrue(ChallengeStore.recordBest(context, ID, 101, "2026-12-07 13:00:00"));
        assertEquals(101, ChallengeStore.best(context, ID));
    }

    @Test
    void bestIsMinusOneWhenNeverPlayed() {
        Context context = context();

        assertEquals(-1, ChallengeStore.best(context, ID));
        assertEquals("", ChallengeStore.bestTime(context, ID));
    }

    @Test
    void newRecordClearsUploadedFlag() {
        Context context = context();
        ChallengeStore.recordBest(context, ID, 100, "2026-12-07 10:00:00");
        ChallengeStore.setUploaded(context, ID, true);

        ChallengeStore.recordBest(context, ID, 200, "2026-12-07 11:00:00");

        assertFalse(ChallengeStore.isUploaded(context, ID));
    }

    @Test
    void mergeAttemptsTakesLargerValue() {
        Context context = context();
        ChallengeStore.setAttempts(context, ID, 1);

        ChallengeStore.mergeAttempts(context, ID, 2, 3);
        assertEquals(2, ChallengeStore.attempts(context, ID));

        // 远端比本机小，不能把本机次数改小，否则等于退还次数。
        ChallengeStore.mergeAttempts(context, ID, 0, 3);
        assertEquals(2, ChallengeStore.attempts(context, ID));

        // 远端超过上限时夹到上限。
        ChallengeStore.mergeAttempts(context, ID, 9, 3);
        assertEquals(3, ChallengeStore.attempts(context, ID));
    }

    @Test
    void mergeAttemptsIgnoresUnknownRemote() {
        Context context = context();
        ChallengeStore.setAttempts(context, ID, 1);

        ChallengeStore.mergeAttempts(context, ID, null, 3);

        assertEquals(1, ChallengeStore.attempts(context, ID));
    }

    @Test
    void ledgerIsPerChallenge() {
        Context context = context();

        ChallengeStore.consumeAttempt(context, "2026-12-07");
        ChallengeStore.consumeAttempt(context, "2026-12-07");
        ChallengeStore.consumeAttempt(context, "2026-12-08");

        assertEquals(2, ChallengeStore.attempts(context, "2026-12-07"));
        assertEquals(1, ChallengeStore.attempts(context, "2026-12-08"));
    }
}
