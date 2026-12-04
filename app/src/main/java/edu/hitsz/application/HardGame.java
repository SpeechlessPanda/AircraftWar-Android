package edu.hitsz.application;

import edu.hitsz.aircraft.AbstractAircraft;
import edu.hitsz.aircraft.BossEnemy;

/**
 * @brief 困难难度：出怪快、敌机强，Boss 血量逐只递增，英雄机射速会变慢。
 * <p>
 * 与普通难度相比多两处变化：覆写 {@link #createBossEnemy} 让每只 Boss
 * 比上一只更硬；成长曲线里把英雄机的射击周期也一并缩短——玩家越打越吃力，
 * 不是单向变强。
 */
public class HardGame extends Game {

    /** @brief 已经生成过的 Boss 数量，用于叠加血量。 */
    private int bossCreateCount = 0;

    /**
     * @brief 创建困难难度对局。
     *
     * @param listener 结束回调，可为 {@code null}
     */
    public HardGame(GameOverListener listener) {
        super("hard", listener);
    }

    /**
     * @brief 敌机生成周期：22 帧。
     * @return 生成周期
     */
    @Override
    protected double initialEnemySpawnCycle() {
        return 22;
    }

    /**
     * @brief 英雄机射击周期：14 帧，比普通难度慢。
     * @return 射击周期
     */
    @Override
    protected double initialHeroShootCycle() {
        return 14;
    }

    /**
     * @brief 敌机射击周期：28 帧。
     * @return 射击周期
     */
    @Override
    protected double initialEnemyShootCycle() {
        return 28;
    }

    /**
     * @brief 同屏敌机上限：7 架。
     * @return 上限数量
     */
    @Override
    protected int maxEnemyCount() {
        return 7;
    }

    /**
     * @brief 普通敌机概率：0.38。
     * @return 概率
     */
    @Override
    protected double mobEnemyProbability() {
        return 0.38;
    }

    /**
     * @brief 基础精英概率：0.25。
     * @return 概率
     */
    @Override
    protected double eliteEnemyProbability() {
        return 0.25;
    }

    /**
     * @brief 强化精英概率：0.22，比普通难度更高。
     * @return 概率
     */
    @Override
    protected double elitePlusEnemyProbability() {
        return 0.22;
    }

    /**
     * @brief 创建 Boss，并按已出场次数叠加血量。
     * <p>
     * 第 n 只 Boss（n 从 0 开始）的血量系数是 {@code 1.0 + n * 0.15}，
     * 第三只即 1.3 倍。{@code increaseMaxHp} 会同时补满新增血量，
     * 因此新 Boss 出场就是满血。
     * <p>
     * 这里的 {@code (BossEnemy)} 强转是多余的：{@code createDefault} 已经返回
     * {@code BossEnemy}。保留它不改变行为，只是把“这确实是一只 Boss”
     * 写在类型上。
     *
     * @param locationX 出生点 x 坐标
     * @param locationY 出生点 y 坐标
     * @return 血量已放大的 Boss
     */
    @Override
    protected AbstractAircraft createBossEnemy(int locationX, int locationY) {
        BossEnemy bossEnemy = (BossEnemy) BossEnemy.createDefault(locationX, locationY);
        bossEnemy.increaseMaxHp(1.0 + bossCreateCount * 0.15);
        bossCreateCount++;
        return bossEnemy;
    }

    /**
     * @brief 难度成长：出怪与敌弹更快，敌机更强，英雄机射速下降。
     * <p>
     * 与普通难度相比多了两个变化：{@code heroShootCycle} 每轮减 1 帧（下限 8），
     * {@code enemyShootCycle} 每轮减 0.75 帧（下限 16）。上限也更高，
     * 速度与血量最多到 1.8 倍。
     */
    @Override
    protected void applyDifficultyProgression() {
        enemySpawnCycle = Math.max(13, enemySpawnCycle - 0.75);
        enemySpeedMultiplier = Math.min(1.8, enemySpeedMultiplier + 0.08);
        enemyHpMultiplier = Math.min(1.8, enemyHpMultiplier + 0.08);
        heroShootCycle = Math.max(8, heroShootCycle - 1);
        enemyShootCycle = Math.max(16, enemyShootCycle - 0.75);
        System.out.printf(
                "Hard difficulty upgraded: enemySpawnCycle=%.1f, enemySpeedMultiplier=%.2f, enemyHpMultiplier=%.2f, heroShootCycle=%.1f, enemyShootCycle=%.1f%n",
                enemySpawnCycle, enemySpeedMultiplier, enemyHpMultiplier, heroShootCycle, enemyShootCycle);
    }

    /**
     * @brief 补给掉率：0.30。
     * @return 概率
     */
    @Override
    protected double supplyDropProbability() {
        return 0.30;
    }

    /**
     * @brief Boss 掉落补给数量：4 件。
     * @return 掉落数量
     */
    @Override
    protected int bossSupplyDropCount() {
        return 4;
    }
}
