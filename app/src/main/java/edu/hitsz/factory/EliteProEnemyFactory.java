package edu.hitsz.factory;

import edu.hitsz.aircraft.AbstractAircraft;
import edu.hitsz.aircraft.EliteProEnemy;

/**
 * @brief 王牌精英敌机工厂：产出扇形弹幕、抗炸弹抗冰冻的精英敌机。
 */
public class EliteProEnemyFactory implements EnemyFactory {

    /**
     * @brief 创建一架王牌精英敌机。
     * <p>
     * 五发扇形弹幕与对炸弹、冰冻的抗性都由 {@link EliteProEnemy} 自己实现，
     * 工厂只负责实例化。
     *
     * @param locationX 出生点 x 坐标
     * @param locationY 出生点 y 坐标
     * @return 新建的王牌精英敌机
     */
    @Override
    public AbstractAircraft createEnemy(int locationX, int locationY) {
        return EliteProEnemy.createDefault(locationX, locationY);
    }
}
