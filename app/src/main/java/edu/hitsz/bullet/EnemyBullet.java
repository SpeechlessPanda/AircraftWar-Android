package edu.hitsz.bullet;

/**
 * @brief 敌机发射的子弹。
 * <p>
 * 与 {@link HeroBullet} 的差别只在身份：{@code ImageManager} 按类名取敌弹图片，
 * 射击策略据此把纵向速度压得更慢，让玩家有反应时间。
 *
 * @author hitsz
 */
public class EnemyBullet extends BaseBullet {

    /**
     * @brief 创建一颗敌机子弹。
     *
     * @param locationX 中心点 x 坐标
     * @param locationY 中心点 y 坐标
     * @param speedX    每帧横向位移，扇形与环形弹幕中不为零
     * @param speedY    每帧纵向位移，通常为正
     * @param power     命中伤害
     */
    public EnemyBullet(int locationX, int locationY, int speedX, int speedY, int power) {
        // 敌机子弹与英雄机子弹共享同一套运动/碰撞逻辑，只区分来源与图片。
        super(locationX, locationY, speedX, speedY, power);
    }

}
