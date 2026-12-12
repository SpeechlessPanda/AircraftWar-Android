package edu.hitsz.battle;

/**
 * @brief 把对手英雄机的离散采样补成连续移动。
 * <p>
 * <b>为什么需要它</b>：网络上报是按帧采样的（25Hz，约 40ms 一次），但屏幕绘制
 * 也是每帧一次——两者节奏对不上时，位置会「跳一下、停一下」。更糟的是接收端
 * 在处理抖动，包可能连到 3 个、隔 80ms 再来 1 个，看起来就是一卡一卡。
 * <p>
 * <b>做法</b>：收到新坐标时不直接跳过去，而是记下「从哪 → 到哪 → 什么时刻收到」，
 * 绘制时按经过的时间做线性插值。视觉上变成匀速滑动，卡顿消失。
 * <p>
 * <b>为什么起点要用「当前画出来的位置」而不是「上一帧的目标」</b>：如果包来得慢，
 * 上一个目标可能还没走到；这时用旧目标当起点会让物体瞬移回退。用当前视觉位置
 * 当起点，画面永远是连续的。
 * <p>
 * 纯 Java、无 Android 依赖，可单测。方法都 {@code synchronized}：主线程写入、
 * 绘制线程读取，位置与时间戳必须成对更新。
 */
public final class RivalTracker {

    /**
     * @brief 从「起点」走到「终点」用多长时间（毫秒）。
     * <p>
     * 取略大于发送间隔（40ms）的值：走完的时刻恰好下一包到了，衔接最顺。
     * 太大（>150）会明显"追不上"对手；太小等于没插值。
     */
    private static final long SMOOTH_MILLIS = 60;

    /** @brief 是否收到过位置。没有时不画，避免开局在 (0,0) 闪一下。 */
    private boolean hasPosition;
    /** @brief 插值起点。 */
    private float fromX;
    private float fromY;
    /** @brief 插值终点（最新收到的坐标）。 */
    private float toX;
    private float toY;
    /** @brief 收到最新坐标的时刻。 */
    private long atMillis;

    /**
     * @brief 更新目标坐标。
     * <p>
     * 起点取「此刻实际画在哪」，所以即使上一段还没走完也不会回退。
     *
     * @param x      新坐标 x
     * @param y      新坐标 y
     * @param nowMs  当前时刻（毫秒，单调时钟）
     */
    public synchronized void update(int x, int y, long nowMs) {
        if (!hasPosition) {
            fromX = x;
            fromY = y;
            toX = x;
            toY = y;
            atMillis = nowMs;
            hasPosition = true;
            return;
        }
        float t = progress(nowMs);
        fromX = fromX + (toX - fromX) * t;
        fromY = fromY + (toY - fromY) * t;
        toX = x;
        toY = y;
        atMillis = nowMs;
    }

    /**
     * @brief 清空位置（退出对局、对手断线）。
     */
    public synchronized void clear() {
        hasPosition = false;
        fromX = 0f;
        fromY = 0f;
        toX = 0f;
        toY = 0f;
        atMillis = 0L;
    }

    /**
     * @brief 是否已有可用位置。
     *
     * @return {@code true} 表示可以画
     */
    public synchronized boolean hasPosition() {
        return hasPosition;
    }

    /**
     * @brief 取当前应绘制的 x 坐标（已插值）。
     *
     * @param nowMs 当前时刻（毫秒，单调时钟）
     * @return 插值后的 x
     */
    public synchronized float x(long nowMs) {
        return fromX + (toX - fromX) * progress(nowMs);
    }

    /**
     * @brief 取当前应绘制的 y 坐标（已插值）。
     *
     * @param nowMs 当前时刻（毫秒，单调时钟）
     * @return 插值后的 y
     */
    public synchronized float y(long nowMs) {
        return fromY + (toY - fromY) * progress(nowMs);
    }

    /**
     * @brief 计算插值进度，夹在 [0, 1]。
     *
     * @param nowMs 当前时刻
     * @return 0 表示还在起点，1 表示已到终点
     */
    private float progress(long nowMs) {
        if (SMOOTH_MILLIS <= 0) {
            return 1f;
        }
        float raw = (nowMs - atMillis) / (float) SMOOTH_MILLIS;
        if (raw < 0f) {
            return 0f;
        }
        return Math.min(raw, 1f);
    }
}
