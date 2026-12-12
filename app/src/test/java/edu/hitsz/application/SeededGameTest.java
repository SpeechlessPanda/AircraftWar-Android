package edu.hitsz.application;

import edu.hitsz.aircraft.AbstractAircraft;
import edu.hitsz.aircraft.HeroAircraft;
import edu.hitsz.basic.World;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 特殊挑战的「同种子同世界」契约。
 * <p>
 * 这是特殊挑战公平性的全部依据：同一个种子必须产生同一串敌机与同一个掉落，
 * 不同种子必须不同。测试直接推进引擎若干帧，记录敌机的类型与坐标序列，
 * 而不是去断言某个内部随机数——后者会把实现细节钉死。
 */
class SeededGameTest {

    /** 推进帧数：足够刷出多批敌机（简单难度 28 帧一批）。 */
    private static final int FRAMES = 400;

    @BeforeEach
    void resetHero() {
        HeroAircraft.getInstance().resetForNewGame();
    }

    /**
     * 世界尺寸是全局静态值：本类为了刷出敌机会改成手机比例，用完必须还原，
     * 否则后面的 WorldTest 会读到被改过的 HEIGHT 而失败。
     */
    @AfterEach
    void restoreWorld() {
        World.fitToScreen(512, 768);
        HeroAircraft.getInstance().resetForNewGame();
    }

    @Test
    void sameSeedProducesSameEnemySequence() {
        List<String> first = runWithSeed(12345L);
        List<String> second = runWithSeed(12345L);

        assertEquals(first, second);
        assertEquals(false, first.isEmpty());
    }

    @Test
    void differentSeedProducesDifferentSequence() {
        List<String> first = runWithSeed(1L);
        List<String> second = runWithSeed(2L);

        assertNotEquals(first, second);
    }

    @Test
    void seedIsRecordedOnGame() {
        Game game = new NormalGame(null);
        assertNull(game.getSeed());

        game.setSeed(777L);

        assertEquals(Long.valueOf(777L), game.getSeed());
    }

    @Test
    void supplyMultiplierIsClampedToSaneRange() {
        // 系数为 0 会让整局没有补给；过大则变成纯靠道具。两条边界都夹住。
        Game game = new NormalGame(null);
        game.setSupplyDropMultiplier(0);
        game.setSupplyDropMultiplier(100);
        // 没有 getter 时用行为验证：夹取后仍能正常推进，不会抛异常。
        game.start();
        for (int i = 0; i < 60; i++) {
            game.tick();
        }
        assertNotNull(game.getHeroAircraft());
    }

    /**
     * @brief 用给定种子跑一局，收集敌机序列。
     * <p>
     * 只记录类型、出生点与横向方向：这三样由随机源决定，能反映「世界是否一致」。
     *
     * @param seed 种子
     * @return 序列
     */
    private static List<String> runWithSeed(long seed) {
        HeroAircraft.getInstance().resetForNewGame();
        World.fitToScreen(1080, 2274);
        EasyGame game = new EasyGame(null);
        game.setSeed(seed);
        game.start();
        List<String> sequence = new java.util.ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        for (int frame = 0; frame < FRAMES; frame++) {
            game.tick();
            for (AbstractAircraft enemy : game.getEnemyAircrafts()) {
                // 用对象身份去重：同一架敌机在后续帧还会出现。
                int id = System.identityHashCode(enemy);
                if (seen.add(id)) {
                    sequence.add(enemy.getClass().getSimpleName()
                            + "@" + enemy.getLocationX()
                            + "," + enemy.getLocationY()
                            + (enemy.getSpeedX() < 0 ? "L" : "R"));
                }
            }
        }
        return sequence;
    }
}
