package edu.hitsz.application;

import edu.hitsz.aircraft.HeroAircraft;
import edu.hitsz.strategy.ShootStrategy;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;

/**
 * @brief 统一管理临时火力道具的生效时长，到点后恢复默认直射。
 * <p>
 * 火力道具的“换策略”很快，“换回来”却需要一个定时器。如果让每件补给
 * 自己开一个 {@code new Thread} 去 sleep，连续吃三件就会留下三个线程，
 * 而且哪个先醒来不确定。这里只保留一个后台调度线程，并用
 * {@link #pendingResetTask} 记录当前唯一的恢复任务：再次拾取时取消旧任务、
 * 安排新任务，倒计时因此被刷新，而不是叠加。
 * <p>
 * 用 {@code synchronized} 保护 {@code pendingResetTask}，因为
 * {@code activateTemporaryMode} 在游戏线程调用，而恢复动作在调度线程执行，
 * 两者都可能改这个字段。
 */
public class FireModeManager {

    /** @brief 默认持续时间：10 秒。 */
    private static final long DEFAULT_DURATION_MILLIS = 10_000L;
    /** @brief 全局共用的实例，供所有火力补给调用。 */
    private static final FireModeManager DEFAULT_INSTANCE = new FireModeManager(DEFAULT_DURATION_MILLIS);

    /** @brief 单线程调度器，负责在到点时恢复默认火力。 */
    private final ScheduledExecutorService scheduler;
    /** @brief 效果持续时长，构造时固定。 */
    private final long durationMillis;
    /** @brief 当前尚未执行的恢复任务，{@code null} 表示没有倒计时。 */
    private ScheduledFuture<?> pendingResetTask;

    /**
     * @brief 创建一个独立的管理器，主要供单元测试缩短时长。
     *
     * @param durationMillis 效果持续时长，单位毫秒
     */
    public FireModeManager(long durationMillis) {
        this.durationMillis = durationMillis;
        this.scheduler = Executors.newSingleThreadScheduledExecutor(new FireModeThreadFactory());
    }

    /**
     * @brief 返回全局共享的管理器。
     * @return 默认实例
     */
    public static FireModeManager getDefaultInstance() {
        return DEFAULT_INSTANCE;
    }

    /**
     * @brief 立即切换火力，并重新开始倒计时。
     * <p>
     * 三件事按顺序做：换策略与弹数、取消旧任务、安排新任务。取消时传
     * {@code false} 表示不打断正在执行的任务；即使旧任务刚好已经开始跑，
     * 它恢复的也只是默认火力，随后新任务会再次接管，不会留下错误状态。
     *
     * @param heroAircraft  被强化的英雄机
     * @param shootStrategy 新射击策略
     * @param shootNum      新弹数
     */
    public synchronized void activateTemporaryMode(HeroAircraft heroAircraft, ShootStrategy shootStrategy,
            int shootNum) {
        // 重复拾取同类道具时刷新倒计时，而不是并发安排多个恢复任务。
        heroAircraft.setShootStrategy(shootStrategy);
        heroAircraft.setShootNum(shootNum);

        if (pendingResetTask != null) {
            pendingResetTask.cancel(false);
        }

        pendingResetTask = scheduler.schedule(heroAircraft::resetToDefaultFireMode, durationMillis,
                TimeUnit.MILLISECONDS);
    }

    /**
     * @brief 关闭调度器并取消未执行的恢复任务。
     * <p>
     * 测试用它避免线程泄漏；应用里不需要调用，因为调度线程是守护线程，
     * 不会阻止进程退出。
     */
    public synchronized void shutdown() {
        if (pendingResetTask != null) {
            pendingResetTask.cancel(false);
            pendingResetTask = null;
        }
        scheduler.shutdownNow();
    }

    /**
     * @brief 创建守护线程的工厂。
     */
    private static class FireModeThreadFactory implements ThreadFactory {

        /**
         * @brief 创建名为 {@code fire-mode-reset-thread} 的守护线程。
         *
         * @param runnable 调度器任务
         * @return 未启动的线程
         */
        @Override
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable, "fire-mode-reset-thread");
            // 该线程只负责定时恢复火力，不应阻止程序退出。
            thread.setDaemon(true);
            return thread;
        }
    }
}
