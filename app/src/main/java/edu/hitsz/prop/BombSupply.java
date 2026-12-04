package edu.hitsz.prop;

import edu.hitsz.aircraft.HeroAircraft;

/**
 * @brief 炸弹补给：拾取后清场。
 * <p>
 * 真正清场发生在 {@code Game.crashCheckAction()}：它把屏幕上的敌机与敌弹
 * 注册成观察者，触发 {@link BombSubject}，由各对象的 {@code onBomb} 自己决定
 * 消失还是扣血。本类的 {@link #active} 因此不做任何游戏状态修改，
 * 只留一个标记输出。
 * <p>
 * 音效同样不在本类播放。{@code Game} 记录 {@code BOMB_EXPLOSION} 事件，
 * View 负责出声，Model 不依赖音频 API。
 */
public class BombSupply extends AbstractProp {

    /** @brief 默认横向速度，补给垂直下落。 */
    private static final int DEFAULT_SPEED_X = 0;
    /** @brief 默认下落速度。 */
    private static final int DEFAULT_SPEED_Y = 5;

    /**
     * @brief 按默认属性创建一件炸弹补给。
     *
     * @param locationX 中心点 x 坐标
     * @param locationY 中心点 y 坐标
     * @return 新建的炸弹补给
     */
    public static BombSupply createDefault(int locationX, int locationY) {
        return new BombSupply(locationX, locationY, DEFAULT_SPEED_X, DEFAULT_SPEED_Y);
    }

    /**
     * @brief 创建一件可自定义速度的炸弹补给。
     *
     * @param locationX 中心点 x 坐标
     * @param locationY 中心点 y 坐标
     * @param speedX    横向速度
     * @param speedY    纵向速度
     */
    public BombSupply(int locationX, int locationY, int speedX, int speedY) {
        super(locationX, locationY, speedX, speedY);
    }

    /**
     * @brief 拾取钩子，清场由游戏引擎完成。
     *
     * @param heroAircraft 拾取者，本类不使用
     */
    @Override
    public void active(HeroAircraft heroAircraft) {
        System.out.println("BombSupply active!");
    }
}
