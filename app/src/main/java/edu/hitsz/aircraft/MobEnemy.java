package edu.hitsz.aircraft;

import edu.hitsz.basic.World;
import edu.hitsz.strategy.NoShootStrategy;

/**
 * @brief 普通敌机：直线下落，不射击，不主动掉落补给。
 * <p>
 * 它是数量最多的敌机，用来撑起屏幕压力。血量 30，英雄机一发 30 伤害，
 * 正好一枪一个，让玩家在前期建立节奏。
 *
 * @author hitsz
 */
public class MobEnemy extends AbstractAircraft {

    /** @brief 默认横向速度，普通敌机不会左右移动。 */
    private static final int DEFAULT_SPEED_X = 0;
    /** @brief 默认下落速度，每帧 6 像素。 */
    private static final int DEFAULT_SPEED_Y = 6;
    /** @brief 默认生命值，恰好被英雄机一发击毁。 */
    private static final int DEFAULT_HP = 30;

    /**
     * @brief 按默认属性创建一架普通敌机。
     * <p>
     * 工厂调用这个静态方法，避免把默认数值散落在 {@code Game} 里。
     *
     * @param locationX 出生点 x 坐标
     * @param locationY 出生点 y 坐标
     * @return 配置好的普通敌机
     */
    public static MobEnemy createDefault(int locationX, int locationY) {
        return new MobEnemy(locationX, locationY, DEFAULT_SPEED_X, DEFAULT_SPEED_Y, DEFAULT_HP);
    }

    /**
     * @brief 创建一个可以自定义位置与属性的普通敌机。
     * <p>
     * 构造时把射击策略显式设为 {@link NoShootStrategy}。父类虽然已经给了同样的
     * 默认值，这里再设一次是为了让“普通敌机不射击”成为这个类的明确契约，
     * 而不是依赖父类的实现细节。
     *
     * @param locationX 出生点 x 坐标
     * @param locationY 出生点 y 坐标
     * @param speedX    横向速度
     * @param speedY    纵向速度
     * @param hp        生命值
     */
    public MobEnemy(int locationX, int locationY, int speedX, int speedY, int hp) {
        super(locationX, locationY, speedX, speedY, hp);
        setShootStrategy(new NoShootStrategy());
    }

    /**
     * @brief 移动一步，飞出屏幕底部即消失。
     * <p>
     * 普通敌机没有横向速度，但仍调用父类 {@code forward()}，因为父类还负责
     * 横向边界处理；万一将来给它加了漂移，这里不用改。
     */
    @Override
    public void forward() {
        super.forward();
        // 判定 y 轴向下飞行出界。
        if (locationY >= World.HEIGHT) {
            vanish();
        }
    }

}
