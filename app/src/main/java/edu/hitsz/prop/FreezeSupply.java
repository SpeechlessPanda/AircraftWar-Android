package edu.hitsz.prop;

import edu.hitsz.aircraft.HeroAircraft;

/**
 * @brief 冰冻补给：拾取后冻结全场敌机与敌弹。
 * <p>
 * 与炸弹补给一样，真正的效果在 {@code Game} 里通过观察者触发；本类的
 * {@link #active} 只保留激活入口，不改游戏状态。
 * <p>
 * 不同敌机对冰冻的反应不同：基础精英停 4 秒，强化精英停 3 秒，王牌精英
 * 只减速一半，Boss 完全免疫。这些差异写在各敌机的 {@code onFreeze} 里，
 * 补给本身不需要知道。
 */
public class FreezeSupply extends AbstractProp {

    /** @brief 默认横向速度，补给垂直下落。 */
    private static final int DEFAULT_SPEED_X = 0;
    /** @brief 默认下落速度。 */
    private static final int DEFAULT_SPEED_Y = 5;

    /**
     * @brief 按默认属性创建一件冰冻补给。
     *
     * @param locationX 中心点 x 坐标
     * @param locationY 中心点 y 坐标
     * @return 新建的冰冻补给
     */
    public static FreezeSupply createDefault(int locationX, int locationY) {
        return new FreezeSupply(locationX, locationY, DEFAULT_SPEED_X, DEFAULT_SPEED_Y);
    }

    /**
     * @brief 创建一件可自定义速度的冰冻补给。
     *
     * @param locationX 中心点 x 坐标
     * @param locationY 中心点 y 坐标
     * @param speedX    横向速度
     * @param speedY    纵向速度
     */
    public FreezeSupply(int locationX, int locationY, int speedX, int speedY) {
        super(locationX, locationY, speedX, speedY);
    }

    /**
     * @brief 拾取钩子，冻结由游戏引擎通过观察者完成。
     *
     * @param heroAircraft 拾取者，本类不使用
     */
    @Override
    public void active(HeroAircraft heroAircraft) {
        System.out.println("FreezeSupply active!");
    }
}
