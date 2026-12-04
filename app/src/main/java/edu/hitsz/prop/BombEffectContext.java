package edu.hitsz.prop;

/**
 * @brief 炸弹效果的共享记账对象：观察者在回调里往里加分。
 * <p>
 * 单独用一个对象承载分数，是为了让“炸弹效果”和“游戏计分”解耦：
 * {@code BombSubject} 与各敌机都不需要持有 {@code Game} 的引用，
 * 单元测试也可以直接断言上下文里的分值。
 */
public class BombEffectContext {

    /** @brief 本次炸弹累计的分数。 */
    private int scoreBonus;

    /**
     * @brief 累加清场得分。
     *
     * @param value 本次贡献的分数，一架敌机通常为 10
     */
    public void addScoreBonus(int value) {
        scoreBonus += value;
    }

    /**
     * @brief 返回累计得分。
     * @return 本次炸弹的分数总和
     */
    public int getScoreBonus() {
        return scoreBonus;
    }
}
