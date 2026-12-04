package edu.hitsz.prop;

import edu.hitsz.aircraft.HeroAircraft;
import edu.hitsz.application.FireModeManager;
import edu.hitsz.strategy.FanShootStrategy;

/**
 * @brief 基础火力补给：暂时切换为五发扇形射击。
 * <p>
 * 切换动作与倒计时托管给 {@link FireModeManager}：它立刻换策略，并在
 * 10 秒后恢复直射。重复拾取会刷新倒计时，而不是叠出多个恢复任务。
 */
public class FireSupply extends AbstractProp {

    /** @brief 默认横向速度，补给垂直下落。 */
    private static final int DEFAULT_SPEED_X = 0;
    /** @brief 默认下落速度。 */
    private static final int DEFAULT_SPEED_Y = 5;

    /**
     * @brief 按默认属性创建一件基础火力补给。
     *
     * @param locationX 中心点 x 坐标
     * @param locationY 中心点 y 坐标
     * @return 新建的火力补给
     */
    public static FireSupply createDefault(int locationX, int locationY) {
        return new FireSupply(locationX, locationY, DEFAULT_SPEED_X, DEFAULT_SPEED_Y);
    }

    /**
     * @brief 创建一件可自定义速度的基础火力补给。
     *
     * @param locationX 中心点 x 坐标
     * @param locationY 中心点 y 坐标
     * @param speedX    横向速度
     * @param speedY    纵向速度
     */
    public FireSupply(int locationX, int locationY, int speedX, int speedY) {
        super(locationX, locationY, speedX, speedY);
    }

    /**
     * @brief 切换成五发扇形并开始倒计时。
     *
     * @param heroAircraft 拾取者
     */
    @Override
    public void active(HeroAircraft heroAircraft) {
        // 火力时长和恢复动作由 FireModeManager 统一托管。
        FireModeManager.getDefaultInstance().activateTemporaryMode(heroAircraft, new FanShootStrategy(), 5);
        System.out.println("FireSupply active!");
    }
}
