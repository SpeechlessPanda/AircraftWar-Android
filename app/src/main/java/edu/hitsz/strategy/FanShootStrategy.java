package edu.hitsz.strategy;

import edu.hitsz.aircraft.AbstractAircraft;
import edu.hitsz.aircraft.HeroAircraft;
import edu.hitsz.bullet.BaseBullet;
import edu.hitsz.bullet.EnemyBullet;
import edu.hitsz.bullet.HeroBullet;

import java.util.LinkedList;
import java.util.List;

/**
 * @brief 扇形射击策略：所有子弹同点出发，靠横向速度差散开。
 * <p>
 * 与直射的区别在于“散开”发生在飞行过程中，而不是出生位置。每发子弹的
 * 横向速度按 {@code (i - shootNum / 2) * 2} 计算，{@code i} 递增时速度线性增大，
 * 于是同样的飞行时间后，子弹在屏幕上排成一个扇面。
 * <p>
 * 用一个放大招式的思路理解：出生点相同，速度方向不同，轨迹自然发散。
 * 这样子弹不会一开始就叠在一条竖线上，视觉上更像“扫射”。
 */
public class FanShootStrategy implements ShootStrategy {

    /** @brief 相邻两发子弹的横向速度差。 */
    private static final int SPEED_X_STEP = 2;
    /** @brief 英雄机子弹叠加的纵向速度，负值向上。 */
    private static final int HERO_SPEED_Y_OFFSET = -14;
    /** @brief 敌机子弹叠加的纵向速度，正值向下。 */
    private static final int ENEMY_SPEED_Y_OFFSET = 2;

    /**
     * @brief 生成扇形子弹。
     * <p>
     * 所有子弹共用同一个出生点 {@code (x, y)}，横向速度从负到正均匀铺开。
     * {@code shootNum / 2} 是整数除法，奇数弹数时中间那发的 {@code speedX} 恰好为 0，
     * 正对前方；偶数弹数时没有正中一发，左右各占一半。
     *
     * @param aircraft 发射者
     * @return 新生成的子弹列表，长度为 {@code aircraft.getShootNum()}
     */
    @Override
    public List<BaseBullet> shoot(AbstractAircraft aircraft) {
        List<BaseBullet> bullets = new LinkedList<>();
        int x = aircraft.getLocationX();
        // 让子弹从机体前方一点的位置出发，避免视觉上像是从机身中心冒出来。
        int y = aircraft.getLocationY() + aircraft.getDirection() * 2;
        int shootNum = aircraft.getShootNum();
        int power = aircraft.getPower();

        for (int i = 0; i < shootNum; i++) {
            // 以中间子弹为对称轴，左右逐步拉开横向速度，形成扇面。
            int speedX = (i - shootNum / 2) * SPEED_X_STEP;
            if (aircraft instanceof HeroAircraft) {
                // 英雄机扇射继续保留较快弹速，避免强化火力后反而显慢。
                int speedY = aircraft.getSpeedY() + HERO_SPEED_Y_OFFSET;
                bullets.add(new HeroBullet(x, y, speedX, speedY, power));
            } else {
                // 敌机扇射只保留较缓的推进速度，压低整体难度。
                int speedY = aircraft.getSpeedY() + ENEMY_SPEED_Y_OFFSET;
                bullets.add(new EnemyBullet(x, y, speedX, speedY, power));
            }
        }
        return bullets;
    }
}
