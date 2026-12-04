package edu.hitsz.prop;

/**
 * @brief 道具效果的观察者接口：任何能被炸弹或冰冻影响的对象都实现它。
 * <p>
 * 飞机与子弹都实现这个接口，因此 {@code BombSubject} 和 {@code FreezeSubject}
 * 可以用同一种方式遍历“屏幕上的所有对象”，不必区分敌机、英雄机还是子弹。
 * <p>
 * 每个实现自己决定反应：普通敌机消失，王牌精英扣血，Boss 免疫，子弹消失
 * 或停住。
 */
public interface PropObserver {

    /**
     * @brief 回应炸弹效果。
     *
     * @param context 炸弹效果上下文，用于累计清场得分
     */
    void onBomb(BombEffectContext context);

    /**
     * @brief 回应冰冻效果。
     *
     * @param context 冰冻效果上下文，提供时长与调度
     */
    void onFreeze(FreezeEffectContext context);
}
