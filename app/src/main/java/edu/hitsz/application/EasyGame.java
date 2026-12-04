package edu.hitsz.application;

/**
 * @brief 简单难度：敌机稀疏、出弹慢、补给多，不刷 Boss。
 * <p>
 * 继承 {@link Game} 只覆盖数值钩子，帧流程、碰撞、计分全部复用父类。
 * 这是模板方法模式的用法：父类固定 {@code tick()} 的顺序，子类只换参数。
 * <p>
 * 基础精英概率 0.25、强化精英 0.15，剩下 0.10 才是王牌精英；三者之和
 * 加上普通敌机的 0.50 正好为 1，{@code chooseEnemyFactory} 按累计区间取值。
 */
public class EasyGame extends Game {

    /**
     * @brief 创建简单难度对局。
     *
     * @param listener 结束回调，可为 {@code null}
     */
    public EasyGame(GameOverListener listener) {
        super("easy", listener);
    }

    /**
     * @brief 敌机生成周期：28 帧，约 1.12 秒一架。
     * @return 生成周期
     */
    @Override
    protected double initialEnemySpawnCycle() {
        return 28;
    }

    /**
     * @brief 英雄机射击周期：12 帧，约 0.48 秒一轮。
     * @return 射击周期
     */
    @Override
    protected double initialHeroShootCycle() {
        return 12;
    }

    /**
     * @brief 敌机射击周期：36 帧，出弹明显更慢。
     * @return 射击周期
     */
    @Override
    protected double initialEnemyShootCycle() {
        return 36;
    }

    /**
     * @brief 同屏敌机上限：5 架。
     * @return 上限数量
     */
    @Override
    protected int maxEnemyCount() {
        return 5;
    }

    /**
     * @brief 普通敌机概率：0.50。
     * @return 概率
     */
    @Override
    protected double mobEnemyProbability() {
        return 0.50;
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
     * @brief 强化精英概率：0.15。
     * @return 概率
     */
    @Override
    protected double elitePlusEnemyProbability() {
        return 0.15;
    }

    /**
     * @brief 不生成 Boss。
     * <p>
     * 覆盖成 {@code false} 后，{@code createBossWhenNeeded} 与
     * {@code createBossForTest} 都会提前返回，简单难度因此没有 Boss 战。
     *
     * @return 恒为 {@code false}
     */
    @Override
    protected boolean canCreateBoss() {
        return false;
    }

    /**
     * @brief 补给掉率：0.55，接近每次击毁都掉。
     * @return 概率
     */
    @Override
    protected double supplyDropProbability() {
        return 0.55;
    }
}
