package edu.hitsz.aircraft;

import edu.hitsz.basic.World;
import edu.hitsz.prop.FreezeEffectContext;
import edu.hitsz.strategy.StraightShootStrategy;

/**
 * @brief 基础精英敌机：直线下落，单发直射，血量 40。
 * <p>
 * 与普通敌机的区别有两处：会开火，以及被冰冻时整机停住 4 秒。
 * 单发伤害 20，玩家满血 100 能扛 5 发。
 */
public class EliteEnemy extends AbstractAircraft {

    /** @brief 默认横向速度，基础精英不左右漂移。 */
    private static final int DEFAULT_SPEED_X = 0;
    /** @brief 默认下落速度。 */
    private static final int DEFAULT_SPEED_Y = 5;
    /** @brief 默认生命值。 */
    private static final int DEFAULT_HP = 40;
    /** @brief 默认弹数，单发。 */
    private static final int DEFAULT_SHOOT_NUM = 1;
    /** @brief 默认单发伤害。 */
    private static final int DEFAULT_POWER = 20;
    /** @brief 射击方向向下。 */
    private static final int DEFAULT_DIRECTION = 1;

    /**
     * @brief 按默认属性创建一架基础精英敌机。
     *
     * @param locationX 出生点 x 坐标
     * @param locationY 出生点 y 坐标
     * @return 配置好的基础精英敌机
     */
    public static EliteEnemy createDefault(int locationX, int locationY) {
        return new EliteEnemy(locationX, locationY, DEFAULT_SPEED_X, DEFAULT_SPEED_Y, DEFAULT_HP);
    }

    /**
     * @brief 创建一架基础精英敌机。
     * <p>
     * 火力与弹数通过父类构造传入，射击形状由直射策略决定。
     *
     * @param locationX 出生点 x 坐标
     * @param locationY 出生点 y 坐标
     * @param speedX    横向速度
     * @param speedY    纵向速度
     * @param hp        生命值
     */
    public EliteEnemy(int locationX, int locationY, int speedX, int speedY, int hp) {
        super(locationX, locationY, speedX, speedY, hp, DEFAULT_SHOOT_NUM, DEFAULT_POWER, DEFAULT_DIRECTION);
        setShootStrategy(new StraightShootStrategy());
    }

    /**
     * @brief 移动一步，飞出屏幕底部即消失。
     */
    @Override
    public void forward() {
        super.forward();
        if (locationY >= World.HEIGHT) {
            vanish();
        }
    }

    /**
     * @brief 冰冻效果：整机停住 4 秒，期间不能开火。
     * <p>
     * 时长从上下文读取，测试可以传入更短的值，不必真的等 4 秒。
     *
     * @param context 冰冻效果上下文
     */
    @Override
    public void onFreeze(FreezeEffectContext context) {
        freezeMovementAndShootingTemporarily(context, context.getEliteFreezeMillis());
    }

}
