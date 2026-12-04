package edu.hitsz.prop;

import edu.hitsz.aircraft.HeroAircraft;
import edu.hitsz.application.FireModeManager;
import edu.hitsz.strategy.RingShootStrategy;

/**
 * @brief 强化火力补给：暂时切换为十二发环形射击。
 * <p>
 * 环形弹幕以英雄机为中心向四周铺开，正前方的敌机反而更难打中，
 * 因此它更像“保命”而不是“输出”：覆盖面大，可以清掉贴近的敌机。
 */
public class FirePlusSupply extends AbstractProp {

    /** @brief 默认横向速度，补给垂直下落。 */
    private static final int DEFAULT_SPEED_X = 0;
    /** @brief 默认下落速度。 */
    private static final int DEFAULT_SPEED_Y = 5;

    /**
     * @brief 按默认属性创建一件强化火力补给。
     *
     * @param locationX 中心点 x 坐标
     * @param locationY 中心点 y 坐标
     * @return 新建的强化火力补给
     */
    public static FirePlusSupply createDefault(int locationX, int locationY) {
        return new FirePlusSupply(locationX, locationY, DEFAULT_SPEED_X, DEFAULT_SPEED_Y);
    }

    /**
     * @brief 创建一件可自定义速度的强化火力补给。
     *
     * @param locationX 中心点 x 坐标
     * @param locationY 中心点 y 坐标
     * @param speedX    横向速度
     * @param speedY    纵向速度
     */
    public FirePlusSupply(int locationX, int locationY, int speedX, int speedY) {
        super(locationX, locationY, speedX, speedY);
    }

    /**
     * @brief 切换成十二发环形并开始倒计时。
     *
     * @param heroAircraft 拾取者
     */
    @Override
    public void active(HeroAircraft heroAircraft) {
        FireModeManager.getDefaultInstance().activateTemporaryMode(heroAircraft, new RingShootStrategy(), 12);
        System.out.println("FirePlusSupply active!");
    }
}
