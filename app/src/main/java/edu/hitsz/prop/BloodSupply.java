package edu.hitsz.prop;

import edu.hitsz.aircraft.HeroAircraft;

/**
 * @brief 加血补给：拾取后恢复 40 点生命值。
 * <p>
 * 恢复量固定，不会超过英雄机的生命上限——上限夹取由
 * {@link edu.hitsz.aircraft.AbstractAircraft#increaseHp(int)} 负责。
 */
public class BloodSupply extends AbstractProp {

    /** @brief 每次拾取恢复的生命值。 */
    private static final int HEALING_VALUE = 40;
    /** @brief 默认横向速度，补给垂直下落。 */
    private static final int DEFAULT_SPEED_X = 0;
    /** @brief 默认下落速度。 */
    private static final int DEFAULT_SPEED_Y = 5;

    /**
     * @brief 按默认属性创建一件加血补给。
     *
     * @param locationX 中心点 x 坐标
     * @param locationY 中心点 y 坐标
     * @return 新建的加血补给
     */
    public static BloodSupply createDefault(int locationX, int locationY) {
        return new BloodSupply(locationX, locationY, DEFAULT_SPEED_X, DEFAULT_SPEED_Y);
    }

    /**
     * @brief 创建一件可自定义速度的加血补给。
     *
     * @param locationX 中心点 x 坐标
     * @param locationY 中心点 y 坐标
     * @param speedX    横向速度
     * @param speedY    纵向速度
     */
    public BloodSupply(int locationX, int locationY, int speedX, int speedY) {
        super(locationX, locationY, speedX, speedY);
    }

    /**
     * @brief 恢复英雄机生命值。
     *
     * @param heroAircraft 拾取者
     */
    @Override
    public void active(HeroAircraft heroAircraft) {
        // increaseHp 内部会自动处理不超过最大生命值的上限。
        heroAircraft.increaseHp(HEALING_VALUE);
    }
}
