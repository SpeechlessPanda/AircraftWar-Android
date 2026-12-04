package edu.hitsz.bullet;

/**
 * @brief 英雄机发射的子弹。
 * <p>
 * 类本身没有新增行为，唯一作用是给 {@code ImageManager} 一个可查图片的类名，
 * 并让射击策略能按“是否来自英雄机”决定弹速。扇形与环形火力只是把更多
 * {@code HeroBullet} 交给游戏引擎，子弹类型不变。
 *
 * @author hitsz
 */
public class HeroBullet extends BaseBullet {

    /**
     * @brief 创建一颗英雄机子弹。
     *
     * @param locationX 中心点 x 坐标
     * @param locationY 中心点 y 坐标
     * @param speedX    每帧横向位移，散射时不为零
     * @param speedY    每帧纵向位移，通常为负
     * @param power     命中伤害
     */
    public HeroBullet(int locationX, int locationY, int speedX, int speedY, int power) {
        // 具体阵型和速度由射击策略决定，子弹类只负责承载结果。
        super(locationX, locationY, speedX, speedY, power);
    }

}
