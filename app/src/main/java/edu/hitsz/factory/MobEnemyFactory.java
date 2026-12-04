package edu.hitsz.factory;

import edu.hitsz.aircraft.AbstractAircraft;
import edu.hitsz.aircraft.MobEnemy;

/**
 * @brief 普通敌机工厂：只产出直线下落的普通敌机。
 */
public class MobEnemyFactory implements EnemyFactory {

    /**
     * @brief 创建一架普通敌机。
     * <p>
     * 普通敌机没有随机属性，直接交给 {@link MobEnemy#createDefault} 套用默认值，
     * 工厂不再重复一遍速度与血量常量。
     *
     * @param locationX 出生点 x 坐标
     * @param locationY 出生点 y 坐标
     * @return 新建的普通敌机
     */
    @Override
    public AbstractAircraft createEnemy(int locationX, int locationY) {
        return MobEnemy.createDefault(locationX, locationY);
    }
}
