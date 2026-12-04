package edu.hitsz.factory;

import edu.hitsz.aircraft.AbstractAircraft;
import edu.hitsz.aircraft.EliteEnemy;

/**
 * @brief 基础精英敌机工厂：产出会直线射击的精英敌机。
 */
public class EliteEnemyFactory implements EnemyFactory {

    /**
     * @brief 创建一架基础精英敌机。
     * <p>
     * 血量、火力、射击策略都封装在 {@link EliteEnemy} 内部，工厂只负责转调，
     * 因此调整这类敌机的数值不需要改工厂。
     *
     * @param locationX 出生点 x 坐标
     * @param locationY 出生点 y 坐标
     * @return 新建的基础精英敌机
     */
    @Override
    public AbstractAircraft createEnemy(int locationX, int locationY) {
        return EliteEnemy.createDefault(locationX, locationY);
    }
}
