package edu.hitsz.battle;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 对手英雄机位置的插值器契约。
 * <p>
 * 这是「虚影一顿一顿」这个问题的修复点，所以要把三个关键性质钉死：
 * <ol>
 *   <li>刚收到新坐标时不动（还在起点），过一段才到终点——否则等于没插值；</li>
 *   <li>新包来得快于走完时，起点用「当前视觉位置」，画面不会回退；</li>
 *   <li>没有新包时停在终点，不会越走越远。</li>
 * </ol>
 */
class RivalTrackerTest {

    /** @brief 与实现里的插值时长一致（毫秒）。 */
    private static final long SMOOTH = 60;

    @Test
    void noPositionBeforeFirstUpdate() {
        RivalTracker tracker = new RivalTracker();
        assertFalse(tracker.hasPosition(), "没收到位置时不该画");
    }

    @Test
    void firstUpdateShowsImmediately() {
        RivalTracker tracker = new RivalTracker();
        tracker.update(100, 200, 1000L);

        assertTrue(tracker.hasPosition());
        assertEquals(100f, tracker.x(1000L), 0.01f);
        assertEquals(200f, tracker.y(1000L), 0.01f);
    }

    @Test
    void movesGraduallyInsteadOfJumping() {
        RivalTracker tracker = new RivalTracker();
        // 先落在 (0,0)，过一会儿再给一个远处目标。
        tracker.update(0, 0, 1000L);
        tracker.update(100, 0, 1000L + SMOOTH);

        // 刚收到的瞬间，应该还停在起点附近——这正是「不跳」的证明。
        assertEquals(0f, tracker.x(1000L + SMOOTH), 0.01f, "收到新坐标的瞬间不该瞬移");
        // 走到一半时在中间。
        float half = tracker.x(1000L + SMOOTH + SMOOTH / 2);
        assertTrue(half > 0f && half < 100f, "中途应在两端之间，实际 " + half);
        // 走完后到终点。
        assertEquals(100f, tracker.x(1000L + SMOOTH + SMOOTH), 0.01f);
    }

    @Test
    void newPacketMidwayDoesNotJumpBack() {
        RivalTracker tracker = new RivalTracker();
        tracker.update(0, 0, 0L);
        tracker.update(100, 0, SMOOTH);

        // 走到 50% 时又来一个新目标：起点必须接在当前视觉位置，而不是回到 0。
        long midway = SMOOTH + SMOOTH / 2;
        float before = tracker.x(midway);
        tracker.update(100, 100, midway);

        assertEquals(before, tracker.x(midway), 0.01f, "换目标时画面不能回退或前跳");
        assertTrue(tracker.y(midway) < 100f, "y 应仍从 0 开始往上走");
    }

    @Test
    void staysAtTargetWhenNoMorePackets() {
        RivalTracker tracker = new RivalTracker();
        tracker.update(10, 20, 0L);
        tracker.update(300, 400, SMOOTH);

        long longAfter = SMOOTH + SMOOTH * 100;
        assertEquals(300f, tracker.x(longAfter), 0.01f, "没有新包时应停在终点");
        assertEquals(400f, tracker.y(longAfter), 0.01f);
    }

    @Test
    void clockGoingBackwardsDoesNotMoveBackwards() {
        // 防御性用例：设备时钟抖动或测试传错时间时，进度不能变成负数。
        RivalTracker tracker = new RivalTracker();
        tracker.update(0, 0, 1000L);
        tracker.update(100, 0, 1000L);

        assertEquals(0f, tracker.x(500L), 0.01f, "早于收到时刻时应钳在起点");
    }

    @Test
    void clearRemovesPosition() {
        RivalTracker tracker = new RivalTracker();
        tracker.update(50, 60, 0L);
        tracker.clear();

        assertFalse(tracker.hasPosition(), "退出对局后不该再画虚影");
    }
}
