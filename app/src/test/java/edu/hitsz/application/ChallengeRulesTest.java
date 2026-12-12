package edu.hitsz.application;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 特殊挑战展示规则：次数、按钮、文案、合并。
 * <p>
 * 逐条对应玩家能看到的东西，任一条错都会让人误以为次数不对。
 */
class ChallengeRulesTest {

    @Test
    void remainingNeverGoesNegative() {
        assertEquals(3, ChallengeRules.remaining(0, 3));
        assertEquals(1, ChallengeRules.remaining(2, 3));
        assertEquals(0, ChallengeRules.remaining(3, 3));
        assertEquals(0, ChallengeRules.remaining(99, 3));
        assertEquals(3, ChallengeRules.remaining(-5, 3));
    }

    @Test
    void canStartOnlyWhileAttemptsLeft() {
        assertTrue(ChallengeRules.canStart(0, 3));
        assertTrue(ChallengeRules.canStart(2, 3));
        assertFalse(ChallengeRules.canStart(3, 3));
        assertFalse(ChallengeRules.canStart(4, 3));
    }

    @Test
    void actionSwitchesToViewBoardAfterLastAttempt() {
        assertEquals(ChallengeRules.Action.START, ChallengeRules.action(0, 3));
        assertEquals(ChallengeRules.Action.START_LAST, ChallengeRules.action(2, 3));
        assertEquals(ChallengeRules.Action.VIEW_BOARD, ChallengeRules.action(3, 3));
    }

    @Test
    void attemptsTextShowsRemainingOverLimit() {
        assertEquals("剩余挑战次数：3 / 3", ChallengeRules.attemptsText(0, 3));
        assertEquals("剩余挑战次数：1 / 3", ChallengeRules.attemptsText(2, 3));
        assertEquals("本挑战次数已用完，可查看榜单", ChallengeRules.attemptsText(3, 3));
    }

    @Test
    void bestTextHandlesMissingScore() {
        assertEquals("还没有成绩", ChallengeRules.bestText(-1));
        assertEquals("我的最好成绩：240 分", ChallengeRules.bestText(240));
    }

    @Test
    void mergeAttemptsTakesLargerAndClamps() {
        assertEquals(2, ChallengeRules.mergeAttempts(1, 2, 3));
        assertEquals(2, ChallengeRules.mergeAttempts(2, 0, 3));
        assertEquals(3, ChallengeRules.mergeAttempts(1, 9, 3));
        assertEquals(1, ChallengeRules.mergeAttempts(1, null, 3));
        assertEquals(0, ChallengeRules.mergeAttempts(null, null, 3));
    }

    @Test
    void mergeAttemptsClampsLocalWhenRemoteUnknown() {
        assertEquals(3, ChallengeRules.mergeAttempts(8, null, 3));
    }

    @Test
    void needsUploadWhenScoreExistsButNotUploaded() {
        assertTrue(ChallengeRules.needsUpload(100, false));
        assertFalse(ChallengeRules.needsUpload(100, true));
        assertFalse(ChallengeRules.needsUpload(-1, false));
    }

    @Test
    void invalidMaxFallsBackToDefault() {
        assertEquals(3, ChallengeRules.remaining(0, 0));
        assertEquals(3, ChallengeRules.remaining(0, -2));
        assertEquals("剩余挑战次数：3 / 3", ChallengeRules.attemptsText(0, 0));
    }
}
