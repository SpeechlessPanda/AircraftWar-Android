package edu.hitsz.strategy;

import edu.hitsz.aircraft.AbstractAircraft;
import edu.hitsz.bullet.BaseBullet;

import java.util.LinkedList;
import java.util.List;

/**
 * @brief 空射击策略：不产生任何子弹。
 * <p>
 * 给不具备开火能力的对象使用，也作为飞机构造时的安全默认值。
 * 返回新建的空 {@link LinkedList} 而不是 {@link java.util.Collections#emptyList()}，
 * 因为调用方可能对返回值继续 {@code addAll}，可变列表更不容易出问题。
 */
public class NoShootStrategy implements ShootStrategy {
    /**
     * @brief 永远返回空列表。
     *
     * @param aircraft 发射者，本策略忽略该参数
     * @return 空的可变列表
     */
    @Override
    public List<BaseBullet> shoot(AbstractAircraft aircraft) {
        return new LinkedList<>();
    }
}
