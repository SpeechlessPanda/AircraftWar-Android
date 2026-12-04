package edu.hitsz.factory;

import edu.hitsz.aircraft.AbstractAircraft;
import edu.hitsz.aircraft.ElitePlusEnemy;

/**
 * @brief 强化精英敌机工厂：产出会左右漂移、双发直射的精英敌机。
 */
public class ElitePlusEnemyFactory implements EnemyFactory {

    /**
     * @brief 创建一架强化精英敌机。
     * <p>
     * 横向漂移方向在 {@link ElitePlusEnemy#createDefault} 里随机决定，
     * 工厂不参与这次随机，只保证类型正确。
     *
     * @param locationX 出生点 x 坐标
     * @param locationY 出生点 y 坐标
     * @return 新建的强化精英敌机
     */
    @Override
    public AbstractAircraft createEnemy(int locationX, int locationY) {
        return ElitePlusEnemy.createDefault(locationX, locationY);
    }
}
