package edu.hitsz.aircraft;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 血量比例的契约：血条长度直接由 {@code getHpRatio()} 决定，
 * 因此这里锁住满血、扣血、致死、回血与加血上限五种情况。
 */
class HealthRatioTest {

    private static final float EPS = 1e-4f;

    @Test
    void fullHpIsOne() {
        MobEnemy enemy = new MobEnemy(100, 100, 0, 0, 30);

        assertEquals(30, enemy.getMaxHp(), "初始 maxHp 应等于构造时的血量");
        assertEquals(1.0f, enemy.getHpRatio(), EPS, "满血比例应为 1");
    }

    @Test
    void ratioFollowsDamage() {
        MobEnemy enemy = new MobEnemy(100, 100, 0, 0, 30);

        enemy.decreaseHp(15);
        assertEquals(15, enemy.getHp(), "扣血后 hp 应减半");
        assertEquals(0.5f, enemy.getHpRatio(), EPS, "半血比例应为 0.5");

        enemy.decreaseHp(10);
        assertEquals(5f / 30f, enemy.getHpRatio(), EPS, "比例应随扣血继续下降");
    }

    @Test
    void lethalDamageDropsToZeroAndVanishes() {
        MobEnemy enemy = new MobEnemy(100, 100, 0, 0, 30);

        enemy.decreaseHp(30);

        assertEquals(0, enemy.getHp(), "致死伤害后 hp 不应为负");
        assertEquals(0f, enemy.getHpRatio(), EPS, "致死伤害后比例应为 0");
        assertTrue(enemy.notValid(), "血量归零的敌机应标记消失，血条同帧不再绘制");
    }

    @Test
    void healingAndMaxHpGrowthNeverExceedOne() {
        MobEnemy enemy = new MobEnemy(100, 100, 0, 0, 30);

        enemy.increaseHp(1000);
        assertEquals(1.0f, enemy.getHpRatio(), EPS, "回血不能超过上限");

        enemy.decreaseHp(15);
        // 参数是 maxHp 的倍率，大于 1 才会真正涨血。
        enemy.increaseMaxHp(1.5);

        assertTrue(enemy.getMaxHp() > 30, "难度成长应提高 maxHp");
        assertTrue(enemy.getHpRatio() <= 1.0f, "加血后比例仍应在 0..1 内");
        assertTrue(enemy.getHpRatio() >= 0f, "比例不应为负");
    }
}
