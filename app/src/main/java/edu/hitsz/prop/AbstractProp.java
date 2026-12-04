package edu.hitsz.prop;

import edu.hitsz.aircraft.HeroAircraft;
import edu.hitsz.basic.World;
import edu.hitsz.basic.AbstractFlyingObject;

/**
 * @brief 补给抽象父类：统一下落、出界消失与“拾取后生效”的入口。
 * <p>
 * 五种补给的下落速度与出界规则完全相同，差异只在 {@link #active}。
 * 把共同的运动逻辑放在这里，子类只需要描述“被吃掉之后做什么”。
 * <p>
 * 补给也是 {@link AbstractFlyingObject}，因此能直接参与统一的碰撞检测与清理，
 * 游戏引擎不需要为它单独写一套循环。
 */
public abstract class AbstractProp extends AbstractFlyingObject {

    /**
     * @brief 创建一件补给。
     *
     * @param locationX 中心点 x 坐标
     * @param locationY 中心点 y 坐标
     * @param speedX    横向速度，补给通常为 0
     * @param speedY    纵向速度，正数向下
     */
    public AbstractProp(int locationX, int locationY, int speedX, int speedY) {
        super(locationX, locationY, speedX, speedY);
    }

    /**
     * @brief 下落一步，掉出屏幕底部即消失。
     * <p>
     * 没有调用父类的边界判断，因为补给不需要横向反弹：它横向速度为 0，
     * 即便偶尔被赋予横向速度，让它飞出屏幕也比弹回来更符合预期。
     */
    @Override
    public void forward() {
        super.forward();
        if (locationY >= World.HEIGHT) {
            vanish();
        }
    }

    /**
     * @brief 英雄机拾取补给时触发的效果。
     * <p>
     * 子类各自实现：回血、换火力、清屏、冰冻。方法接收英雄机而不是直接改
     * 游戏状态，因此补给不依赖 {@code Game}，单元测试可以传入一个真实英雄机
     * 单独验证效果。
     *
     * @param heroAircraft 拾取者，全局唯一的英雄机
     */
    public abstract void active(HeroAircraft heroAircraft);
}
