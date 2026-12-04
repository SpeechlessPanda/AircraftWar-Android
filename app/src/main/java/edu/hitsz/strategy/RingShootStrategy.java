package edu.hitsz.strategy;

import edu.hitsz.aircraft.AbstractAircraft;
import edu.hitsz.aircraft.HeroAircraft;
import edu.hitsz.bullet.BaseBullet;
import edu.hitsz.bullet.EnemyBullet;
import edu.hitsz.bullet.HeroBullet;

import java.util.LinkedList;
import java.util.List;

/**
 * @brief 环形射击策略：子弹向四周均匀铺开，通常给 Boss 或强化火力使用。
 * <p>
 * 实现方式是把整个圆周等分成 {@code shootNum} 份，第 {@code i} 发子弹占角度
 * {@code 2πi / shootNum}，再用余弦和正弦把角度换算成横向、纵向速度。
 * 这是极坐标到直角坐标的标准换算法：单位圆上角度 θ 对应的点就是
 * {@code (cos θ, sin θ)}，乘上基础速度就得到速度向量。
 * <p>
 * 环射的子弹没有“向前”的概念，因此这里不使用飞机的 {@code direction}，
 * 直接用屏幕坐标系：角度 0 指向右，π/2 指向下。
 */
public class RingShootStrategy implements ShootStrategy {

    /** @brief 一整圈弧度。 */
    private static final double TWO_PI = Math.PI * 2;
    /** @brief 英雄机环射的基础速度。 */
    private static final int HERO_BASE_SPEED = 8;
    /** @brief 敌机环射的基础速度。 */
    private static final int ENEMY_BASE_SPEED = 5;

    /**
     * @brief 生成环形弹幕。
     *
     * @param aircraft 发射者
     * @return 新生成的子弹列表，长度为 {@code aircraft.getShootNum()}
     */
    @Override
    public List<BaseBullet> shoot(AbstractAircraft aircraft) {
        List<BaseBullet> bullets = new LinkedList<>();
        int shootNum = aircraft.getShootNum();
        int power = aircraft.getPower();
        int x = aircraft.getLocationX();
        int y = aircraft.getLocationY();

        for (int i = 0; i < shootNum; i++) {
            // 把整个圆周按 shootNum 等分，每发子弹占一个固定角度。
            double angle = TWO_PI * i / shootNum;
            if (aircraft instanceof HeroAircraft) {
                // 英雄机环射保留更高基础速度，避免拾取强火力后弹幕显得拖沓。
                int speedX = (int) Math.round(HERO_BASE_SPEED * Math.cos(angle));
                int speedY = (int) Math.round(HERO_BASE_SPEED * Math.sin(angle));
                bullets.add(new HeroBullet(x, y, speedX, speedY, power));
            } else {
                // 敌机环射依然保持较慢基速，避免 Boss 弹幕压迫感过强。
                int speedX = (int) Math.round(ENEMY_BASE_SPEED * Math.cos(angle));
                int speedY = (int) Math.round(ENEMY_BASE_SPEED * Math.sin(angle));
                bullets.add(new EnemyBullet(x, y, speedX, speedY, power));
            }
        }
        return bullets;
    }
}
