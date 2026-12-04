package edu.hitsz.aircraft;

import edu.hitsz.basic.World;
import edu.hitsz.prop.FreezeEffectContext;
import edu.hitsz.strategy.StraightShootStrategy;

/**
 * @brief 强化精英敌机：左右漂移、双发直射、血量 55。
 * <p>
 * 横向速度在创建时随机取正负，所以每次出场的方向不同。双发直射由
 * {@link StraightShootStrategy} 按 {@code shootNum} 横向排开，
 * 弹数越多，横向覆盖越宽。
 */
public class ElitePlusEnemy extends AbstractAircraft {

    /** @brief 默认横向速度的绝对值，方向在创建时随机。 */
    private static final int DEFAULT_SPEED_X = 3;
    /** @brief 默认下落速度。 */
    private static final int DEFAULT_SPEED_Y = 5;
    /** @brief 默认生命值。 */
    private static final int DEFAULT_HP = 55;
    /** @brief 默认弹数，双发并排。 */
    private static final int DEFAULT_SHOOT_NUM = 2;
    /** @brief 默认单发伤害。 */
    private static final int DEFAULT_POWER = 25;
    /** @brief 射击方向向下。 */
    private static final int DEFAULT_DIRECTION = 1;

    /**
     * @brief 按默认属性创建一架强化精英敌机，横向方向随机。
     * <p>
     * {@code Math.random() < 0.5 ? 正 : 负} 让每次出场的漂移方向不同，
     * 屏幕上同时存在多架时不会整齐划一地朝同一边移动。
     *
     * @param locationX 出生点 x 坐标
     * @param locationY 出生点 y 坐标
     * @return 配置好的强化精英敌机
     */
    public static ElitePlusEnemy createDefault(int locationX, int locationY) {
        int speedX = Math.random() < 0.5 ? DEFAULT_SPEED_X : -DEFAULT_SPEED_X;
        return new ElitePlusEnemy(locationX, locationY, speedX, DEFAULT_SPEED_Y, DEFAULT_HP);
    }

    /**
     * @brief 创建一架强化精英敌机，横向速度由调用方决定。
     *
     * @param locationX 出生点 x 坐标
     * @param locationY 出生点 y 坐标
     * @param speedX    横向速度，正数向右
     * @param speedY    纵向速度
     * @param hp        生命值
     */
    public ElitePlusEnemy(int locationX, int locationY, int speedX, int speedY, int hp) {
        super(locationX, locationY, speedX, speedY, hp, DEFAULT_SHOOT_NUM, DEFAULT_POWER, DEFAULT_DIRECTION);
        setShootStrategy(new StraightShootStrategy());
    }

    /**
     * @brief 移动一步，飞出屏幕底部即消失。
     * <p>
     * 横向撞边由父类 {@link AbstractAircraft#forward()} 处理，会夹回边界并反向。
     */
    @Override
    public void forward() {
        super.forward();
        if (locationY >= World.HEIGHT) {
            vanish();
        }
    }

    /**
     * @brief 冰冻效果：整机停住 3 秒。
     * <p>
     * 比基础精英短 1 秒，因为这类敌机本身更强，冻结时间过长会让玩家毫无压力。
     *
     * @param context 冰冻效果上下文
     */
    @Override
    public void onFreeze(FreezeEffectContext context) {
        freezeMovementAndShootingTemporarily(context, context.getElitePlusFreezeMillis());
    }

}
