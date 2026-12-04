package edu.hitsz.strategy;

import edu.hitsz.aircraft.AbstractAircraft;
import edu.hitsz.bullet.BaseBullet;

import java.util.List;

/**
 * @brief 射击策略接口，把弹幕生成从飞机类里拆出去。
 * <p>
 * 飞机只负责“在哪里、朝哪边、几发、多大威力”，至于这些子弹排成直线、
 * 扇形还是环形，由策略决定。换火力道具时英雄机只换策略对象，飞机类不变；
 * 新增一种弹幕也不用改任何飞机子类。
 * <p>
 * 策略通过 {@code aircraft} 参数读取位置、方向、弹数与伤害，所以同一份策略
 * 既能给英雄机用，也能给敌机用。
 */
public interface ShootStrategy {

    /**
     * @brief 根据飞机当前状态生成一组子弹。
     *
     * @param aircraft 发射者，提供位置、方向、弹数与伤害
     * @return 新生成的子弹列表，可以为空但不应为 {@code null}
     */
    List<BaseBullet> shoot(AbstractAircraft aircraft);
}
