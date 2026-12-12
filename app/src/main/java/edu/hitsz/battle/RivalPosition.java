package edu.hitsz.battle;

/**
 * @brief 对手英雄机的位置。
 * <p>
 * 联机对局只共享这一个点的位置：对方英雄机在哪。敌机<b>不共享</b>——
 * 那是各自世界里的东西，画出来只会和自己的敌机混淆，还白白占带宽。
 * <p>
 * 刻意只用两个 {@code int}，不引用任何 Android 类型，因此可以进 JVM 单测。
 *
 * @param x 英雄机中心 x 坐标（逻辑世界坐标）
 * @param y 英雄机中心 y 坐标
 */
public record RivalPosition(int x, int y) {
}
