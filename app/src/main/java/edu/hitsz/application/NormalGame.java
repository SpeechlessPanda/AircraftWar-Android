package edu.hitsz.application;

/**
 * @brief 普通难度：基准难度，随分数增长逐步加快出怪与加强敌机。
 * <p>
 * 难度成长由 {@link #applyDifficultyProgression()} 完成，父类每 250 帧
 * 调用一次。三条曲线都设了上限，避免后期变成无法通关的数值堆叠。
 */
public class NormalGame extends Game {

    /**
     * @brief 创建普通难度对局。
     *
     * @param listener 结束回调，可为 {@code null}
     */
    public NormalGame(GameOverListener listener) {
        super("normal", listener);
    }

    /**
     * @brief 敌机生成周期：25 帧。
     * @return 生成周期
     */
    @Override
    protected double initialEnemySpawnCycle() {
        return 25;
    }

    /**
     * @brief 英雄机射击周期：12 帧。
     * @return 射击周期
     */
    @Override
    protected double initialHeroShootCycle() {
        return 12;
    }

    /**
     * @brief 敌机射击周期：32 帧。
     * @return 射击周期
     */
    @Override
    protected double initialEnemyShootCycle() {
        return 32;
    }

    /**
     * @brief 难度成长：出怪更快、敌机更快更硬。
     * <p>
     * 每轮把生成周期减 0.75 帧，下限 16 帧；速度与血量系数各加 0.09，
     * 上限 1.5 倍。用 {@code Math.max}/{@code Math.min} 夹取，保证反复成长
     * 后仍停在设计区间内。
     * <p>
     * 三个字段都是 {@code protected}，子类不直接改，而是通过同样的钩子覆盖，
     * 这样 {@code HardGame} 能换一套更激进的曲线。
     */
    @Override
    protected void applyDifficultyProgression() {
        enemySpawnCycle = Math.max(16, enemySpawnCycle - 0.75);
        enemySpeedMultiplier = Math.min(1.5, enemySpeedMultiplier + 0.09);
        enemyHpMultiplier = Math.min(1.5, enemyHpMultiplier + 0.09);
        System.out.printf(
                "Normal difficulty upgraded: enemySpawnCycle=%.1f, enemySpeedMultiplier=%.2f, enemyHpMultiplier=%.2f%n",
                enemySpawnCycle, enemySpeedMultiplier, enemyHpMultiplier);
    }

    /**
     * @brief 补给掉率：0.40。
     * @return 概率
     */
    @Override
    protected double supplyDropProbability() {
        return 0.40;
    }
}
