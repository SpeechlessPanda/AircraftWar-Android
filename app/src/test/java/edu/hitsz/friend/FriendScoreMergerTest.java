package edu.hitsz.friend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * @brief 合并规则：以新快照为准，同时不拿空值覆盖已有数据。
 * <p>
 * 这组用例锁的是一条容易被"优化"回去的语义：<b>分数下降必须能传过来</b>。
 * 曾经这里是「取较大分」，导致玩家删掉自己的高分记录后，好友那边永远停在旧分。
 */
class FriendScoreMergerTest {

    private static FriendScore score(String difficulty, int value, String achievedAt) {
        return new FriendScore(difficulty, value, achievedAt);
    }

    @Test
    @DisplayName("收到的分更高 → 用收到的")
    void higherWins() {
        FriendScore old = score("easy", 100, "2026-12-01 10:00:00");
        FriendScore incoming = score("easy", 200, "2026-12-02 10:00:00");
        assertSame(incoming, FriendScoreMerger.merge(old, incoming));
    }

    @Test
    @DisplayName("收到的分更低 → 仍然用收到的（对方删过记录，必须能降下来）")
    void lowerAlsoWins() {
        FriendScore old = score("easy", 300, "2026-12-01 10:00:00");
        FriendScore incoming = score("easy", 200, "2026-12-02 10:00:00");
        assertSame(incoming, FriendScoreMerger.merge(old, incoming));
    }

    @Test
    @DisplayName("同分、收到的更早 → 用收到的")
    void sameScoreEarlierWins() {
        FriendScore old = score("normal", 500, "2026-12-05 20:00:00");
        FriendScore incoming = score("normal", 500, "2026-12-03 08:00:00");
        assertSame(incoming, FriendScoreMerger.merge(old, incoming));
    }

    @Test
    @DisplayName("同分、收到的更晚 → 也用收到的")
    void sameScoreLaterWins() {
        FriendScore old = score("normal", 500, "2026-12-03 08:00:00");
        FriendScore incoming = score("normal", 500, "2026-12-05 20:00:00");
        assertSame(incoming, FriendScoreMerger.merge(old, incoming));
    }

    @Test
    @DisplayName("同分同时间 → 取收到的，不做无意义的纠结")
    void sameScoreSameTimeTakesIncoming() {
        FriendScore old = score("hard", 900, "2026-12-01 12:00:00");
        FriendScore incoming = score("hard", 900, "2026-12-01 12:00:00");
        assertSame(incoming, FriendScoreMerger.merge(old, incoming));
    }

    @Test
    @DisplayName("任一侧为空时直接返回另一侧")
    void nullSafe() {
        FriendScore one = score("easy", 10, "2026-12-01 10:00:00");
        assertSame(one, FriendScoreMerger.merge(null, one));
        assertSame(one, FriendScoreMerger.merge(one, null));
        assertNull(FriendScoreMerger.merge(null, null));
    }

    @Test
    @DisplayName("按模式合并：每模式一条，全部以收到的为准")
    void mergeAllByMode() {
        List<FriendScore> current = Arrays.asList(
                score("easy", 100, "2026-12-01 10:00:00"),
                score("normal", 800, "2026-12-02 10:00:00"));
        List<FriendScore> incoming = Arrays.asList(
                score("easy", 250, "2026-12-03 10:00:00"),
                score("normal", 400, "2026-12-04 10:00:00"),
                score("hard", 60, "2026-12-05 10:00:00"));

        List<FriendScore> merged = FriendScoreMerger.mergeAll(current, incoming);

        assertEquals(3, merged.size());
        for (FriendScore entry : merged) {
            if ("easy".equals(entry.difficulty())) {
                assertEquals(250, entry.score());
            } else if ("normal".equals(entry.difficulty())) {
                // 原来这里断言 800（取较大），现在必须是 400：新快照说了算。
                assertEquals(400, entry.score());
            } else {
                assertEquals("hard", entry.difficulty());
                assertEquals(60, entry.score());
            }
        }
    }

    @Test
    @DisplayName("同步路径传 current=null：对方删掉的模式跟着消失")
    void mergeAllWithNullCurrentDropsRemovedMode() {
        List<FriendScore> incoming = Arrays.asList(
                score("easy", 250, "2026-12-03 10:00:00"));

        List<FriendScore> merged = FriendScoreMerger.mergeAll(null, incoming);

        assertEquals(1, merged.size());
        assertEquals("easy", merged.get(0).difficulty());
    }

    @Test
    @DisplayName("合并结果不含空项，且入参为 null 不炸")
    void mergeAllToleratesNull() {
        assertEquals(0, FriendScoreMerger.mergeAll(null, null).size());
        assertEquals(0, FriendScoreMerger.mergeAll(Arrays.asList((FriendScore) null), null).size());
    }
}
