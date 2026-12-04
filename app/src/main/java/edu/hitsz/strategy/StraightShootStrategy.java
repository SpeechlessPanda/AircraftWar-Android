package edu.hitsz.strategy;

import edu.hitsz.aircraft.AbstractAircraft;
import edu.hitsz.aircraft.HeroAircraft;
import edu.hitsz.bullet.BaseBullet;
import edu.hitsz.bullet.EnemyBullet;
import edu.hitsz.bullet.HeroBullet;

import java.util.LinkedList;
import java.util.List;

/**
 * @brief 直射策略：子弹并排、同速、沿射击方向前进。
 * <p>
 * 英雄机默认用它（单发），基础精英与强化精英也用它（单发、双发）。
 * 弹数大于 1 时，横向位置按 {@code (i * 2 - shootNum + 1) * 10} 排开：
 * 这个式子把 {@code i} 从 {@code 0..shootNum-1} 映射成以 0 为中心的对称数列，
 * 步长 10 像素，所以两发是 ±0、±10 中的两个，三发是 -10、0、+10。
 */
public class StraightShootStrategy implements ShootStrategy {

    /** @brief 英雄机子弹在飞机速度基础上叠加的纵向速度，负值向上。 */
    private static final int HERO_SPEED_Y_OFFSET = -14;
    /** @brief 敌机子弹叠加的纵向速度，正值向下。 */
    private static final int ENEMY_SPEED_Y_OFFSET = 2;

    /**
     * @brief 生成并排直线子弹。
     * <p>
     * 子弹出生点比飞机中心沿射击方向偏移 2 像素，避免看起来像从机身中心冒出来。
     * 横向速度恒为 0，纵向速度取飞机自身速度加上偏移量：英雄机本身速度为 0，
     * 得到 -14；敌机下落速度为 5，得到 7。这样英雄子弹明显更快，敌弹留出反应时间。
     *
     * @param aircraft 发射者
     * @return 新生成的子弹列表，长度为 {@code aircraft.getShootNum()}
     */
    @Override
    public List<BaseBullet> shoot(AbstractAircraft aircraft) {
        List<BaseBullet> bullets = new LinkedList<>();
        int x = aircraft.getLocationX();
        int y = aircraft.getLocationY() + aircraft.getDirection() * 2;
        int shootNum = aircraft.getShootNum();
        int power = aircraft.getPower();

        for (int i = 0; i < shootNum; i++) {
            int speedX = 0;
            // 把 i 映射成以 0 为中心的对称偏移：两发时为 -10、+10，三发时为 -10、0、+10。
            int bulletX = x + (i * 2 - shootNum + 1) * 10;
            if (aircraft instanceof HeroAircraft) {
                // 英雄机子弹额外给更大的向上速度，让手感更快。
                int speedY = aircraft.getSpeedY() + HERO_SPEED_Y_OFFSET;
                bullets.add(new HeroBullet(bulletX, y, speedX, speedY, power));
            } else {
                // 敌机保留较慢的子弹速度，和英雄机区分节奏。
                int speedY = aircraft.getSpeedY() + ENEMY_SPEED_Y_OFFSET;
                bullets.add(new EnemyBullet(bulletX, y, speedX, speedY, power));
            }
        }
        return bullets;
    }
}
