package edu.hitsz.factory;

import edu.hitsz.aircraft.AbstractAircraft;

/**
 * @brief 敌机工厂接口，统一不同敌机的创建入口。
 * <p>
 * 每个具体工厂只做一件事：按位置创建一个确定类型的敌机。类型选择、概率、
 * 数量上限都由 {@code Game} 负责，工厂不参与随机决策，这让“造哪种敌机”和
 * “怎么造”分开测试。
 */
public interface EnemyFactory {

    /**
     * @brief 创建一架敌机。
     * <p>
     * 生成位置由 {@code Game} 决定，工厂只返回对应类型的默认实例。
     *
     * @param locationX 出生点 x 坐标
     * @param locationY 出生点 y 坐标
     * @return 新建的敌机，类型由实现类决定
     */
    AbstractAircraft createEnemy(int locationX, int locationY);
}
