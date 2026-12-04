package edu.hitsz.prop;

import edu.hitsz.basic.AbstractFlyingObject;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * @brief 冰冻/减速效果的上下文：保存时长、统计受影响目标、负责到点恢复速度。
 * <p>
 * 效果本身很简单——把速度改成 0 或减半，再等一段时间改回来。麻烦的是
 * 恢复时机：它发生在另一个线程上，而对象可能在这段时间里被击毁、被再次冰冻
 * 或者已经出界。这里用一个“代际编号”解决：
 * <ul>
 *   <li>每次施加效果时，把该对象在 {@link #RESTORE_STATES} 里的记录代际加一，
 *       并复制一份“原始速度 + 本次代际”交给定时任务。</li>
 *   <li>定时任务到点后，只有当前代际仍等于自己拿到的代际，才真正恢复速度。</li>
 *   <li>中途再次被冰冻会抬高代际，旧任务自动作废，不会把刚冻上的对象解冻。</li>
 * </ul>
 * <p>
 * {@link #RESTORE_STATES} 使用 {@link WeakHashMap}，键是飞行对象。对象被
 * 游戏引擎从列表里删除后，若没有其他强引用，条目会被回收，不会无限增长。
 * 由于恢复任务仍需读取它，这里在访问时统一用 {@code synchronized} 保护。
 */
public class FreezeEffectContext {

    /** @brief 基础精英的冻结时长（毫秒）。 */
    public static final long DEFAULT_ELITE_FREEZE_MILLIS = 4000;
    /** @brief 强化精英的冻结时长（毫秒）。 */
    public static final long DEFAULT_ELITE_PLUS_FREEZE_MILLIS = 3000;
    /** @brief 王牌精英的减速时长（毫秒）。 */
    public static final long DEFAULT_ELITE_PRO_SLOW_MILLIS = 5000;
    /** @brief 子弹的冻结时长（毫秒）。 */
    public static final long DEFAULT_BULLET_FREEZE_MILLIS = 5000;

    /** @brief 各类敌机的冻结时长。 */
    private final long eliteFreezeMillis;
    private final long elitePlusFreezeMillis;
    private final long eliteProSlowMillis;
    private final long bulletFreezeMillis;

    /** @brief 到点恢复速度的定时器，守护线程，不阻止进程退出。 */
    private final ScheduledExecutorService scheduler;

    /** @brief 本次效果影响到的目标数量，用于解锁“冰冻控场”成就。 */
    private int affectedTargetCount;

    /**
     * @brief 每个对象当前的速度恢复记录。
     * <p>
     * 用静态字段是因为同一帧里可能连续触发多次冰冻（例如 Boss 掉落多件补给），
     * 它们必须看到同一份代际记录才能正确作废旧任务。
     */
    private static final Map<AbstractFlyingObject, RestoreState> RESTORE_STATES = new WeakHashMap<>();

    /**
     * @brief 使用默认时长创建上下文。
     */
    public FreezeEffectContext() {
        this(DEFAULT_ELITE_FREEZE_MILLIS, DEFAULT_ELITE_PLUS_FREEZE_MILLIS,
                DEFAULT_ELITE_PRO_SLOW_MILLIS, DEFAULT_BULLET_FREEZE_MILLIS);
    }

    /**
     * @brief 使用自定义时长创建上下文，主要供单元测试缩短等待。
     *
     * @param eliteFreezeMillis     基础精英冻结时长
     * @param elitePlusFreezeMillis 强化精英冻结时长
     * @param eliteProSlowMillis    王牌精英减速时长
     * @param bulletFreezeMillis    子弹冻结时长
     */
    public FreezeEffectContext(long eliteFreezeMillis, long elitePlusFreezeMillis,
            long eliteProSlowMillis, long bulletFreezeMillis) {
        this.eliteFreezeMillis = eliteFreezeMillis;
        this.elitePlusFreezeMillis = elitePlusFreezeMillis;
        this.eliteProSlowMillis = eliteProSlowMillis;
        this.bulletFreezeMillis = bulletFreezeMillis;
        this.scheduler = Executors.newSingleThreadScheduledExecutor(new DaemonThreadFactory());
    }

    /**
     * @brief 返回基础精英的冻结时长。
     * @return 毫秒数
     */
    public long getEliteFreezeMillis() {
        return eliteFreezeMillis;
    }

    /**
     * @brief 返回强化精英的冻结时长。
     * @return 毫秒数
     */
    public long getElitePlusFreezeMillis() {
        return elitePlusFreezeMillis;
    }

    /**
     * @brief 返回王牌精英的减速时长。
     * @return 毫秒数
     */
    public long getEliteProSlowMillis() {
        return eliteProSlowMillis;
    }

    /**
     * @brief 返回子弹的冻结时长。
     * @return 毫秒数
     */
    public long getBulletFreezeMillis() {
        return bulletFreezeMillis;
    }

    /**
     * @brief 把对象速度清零一段时间，不带恢复回调。
     *
     * @param object         被冻结的对象
     * @param durationMillis 冻结时长
     */
    public void freezeTemporarily(AbstractFlyingObject object, long durationMillis) {
        freezeTemporarily(object, durationMillis, null);
    }

    /**
     * @brief 把对象速度清零一段时间，到点恢复并执行回调。
     * <p>
     * 记录原始速度、清零、安排恢复三步。回调用于恢复“能否开火”这类
     * 速度之外的标记，例如敌机的 {@code shootingDisabledByFreeze}。
     *
     * @param object         被冻结的对象
     * @param durationMillis 冻结时长
     * @param afterRestore   速度恢复后执行的动作，可以为 {@code null}
     */
    public void freezeTemporarily(AbstractFlyingObject object, long durationMillis, Runnable afterRestore) {
        recordAffectedTarget();
        RestoreState state = beginTemporarySpeedEffect(object);
        object.setSpeed(0, 0);
        restoreSpeedLater(object, state, durationMillis, afterRestore);
    }

    /**
     * @brief 把对象速度按比例降低一段时间。
     * <p>
     * 已经被别的效果锁住速度时直接返回，避免两次减速互相覆盖原始速度。
     * 纵向速度夹到至少 1：减速后如果变成 0，敌机会停在空中，看起来像卡死。
     *
     * @param object         被减速的对象
     * @param factor         速度系数，0.5 表示减半
     * @param durationMillis 减速时长
     */
    public void slowTemporarily(AbstractFlyingObject object, double factor, long durationMillis) {
        recordAffectedTarget();
        if (object.isTemporarySpeedLocked()) {
            return;
        }
        RestoreState state = beginTemporarySpeedEffect(object);
        object.setSpeed((int) Math.round(state.originalSpeedX * factor),
                Math.max(1, (int) Math.round(state.originalSpeedY * factor)));
        restoreSpeedLater(object, state, durationMillis, null);
    }

    /**
     * @brief 关闭定时器，停止所有尚未执行的恢复任务。
     */
    public void shutdown() {
        scheduler.shutdownNow();
    }

    /**
     * @brief 受影响目标加一。
     */
    public void recordAffectedTarget() {
        affectedTargetCount++;
    }

    /**
     * @brief 返回本次效果影响到的目标数量。
     * @return 目标数
     */
    public int getAffectedTargetCount() {
        return affectedTargetCount;
    }

    /**
     * @brief 记录原始速度并把代际加一。
     * <p>
     * 只有第一次遇到某个对象时才创建记录，之后重复施加效果只抬代际：
     * 原始速度必须保留最初那一次的值，否则“减速一半再冻结”会把半速当成原始速度。
     *
     * @param object 被施加效果的对象
     * @return 本次安排的定时任务使用的快照，包含原始速度与代际
     */
    private RestoreState beginTemporarySpeedEffect(AbstractFlyingObject object) {
        synchronized (RESTORE_STATES) {
            RestoreState state = RESTORE_STATES.get(object);
            if (state == null) {
                state = new RestoreState(object.getSpeedX(), object.getSpeedY());
                RESTORE_STATES.put(object, state);
            }
            state.generation++;
            return state.copyForSchedule();
        }
    }

    /**
     * @brief 安排一次到点恢复。
     * <p>
     * 定时任务先比较代际，只有代际仍然匹配才恢复速度并移除记录。
     * 代际不匹配说明这段时间里对象又被施加了新效果，旧任务必须作废，
     * 回调也不能执行——否则会把新效果一并取消。
     *
     * @param object         被施加效果的对象
     * @param scheduledState 安排时的快照
     * @param durationMillis 持续时间
     * @param afterRestore   恢复后执行的动作，可以为 {@code null}
     */
    private void restoreSpeedLater(AbstractFlyingObject object, RestoreState scheduledState, long durationMillis,
            Runnable afterRestore) {
        scheduler.schedule(() -> {
            boolean restored = false;
            synchronized (RESTORE_STATES) {
                RestoreState currentState = RESTORE_STATES.get(object);
                if (currentState != null && currentState.generation == scheduledState.generation) {
                    object.setSpeed(scheduledState.originalSpeedX, scheduledState.originalSpeedY);
                    RESTORE_STATES.remove(object);
                    restored = true;
                }
            }
            if (restored && afterRestore != null) {
                afterRestore.run();
            }
        }, durationMillis, TimeUnit.MILLISECONDS);
    }

    /**
     * @brief 单个对象的速度恢复记录。
     */
    private static class RestoreState {

        /** @brief 效果施加前的横向速度。 */
        private final int originalSpeedX;
        /** @brief 效果施加前的纵向速度。 */
        private final int originalSpeedY;
        /** @brief 代际编号，每施加一次效果加一。 */
        private int generation;

        /**
         * @brief 记录一份原始速度。
         *
         * @param originalSpeedX 原始横向速度
         * @param originalSpeedY 原始纵向速度
         */
        RestoreState(int originalSpeedX, int originalSpeedY) {
            this.originalSpeedX = originalSpeedX;
            this.originalSpeedY = originalSpeedY;
        }

        /**
         * @brief 复制一份快照给定时任务。
         * <p>
         * 必须复制，不能让定时任务直接持有活对象：后续施加效果会把
         * {@code generation} 改大，定时任务就永远看不到“自己那一次”的代际。
         *
         * @return 带当前代际的独立副本
         */
        RestoreState copyForSchedule() {
            RestoreState copy = new RestoreState(originalSpeedX, originalSpeedY);
            copy.generation = generation;
            return copy;
        }
    }

    /**
     * @brief 创建守护线程的工厂。
     */
    private static class DaemonThreadFactory implements ThreadFactory {

        /**
         * @brief 创建一个命名为 {@code freeze-effect-reset} 的守护线程。
         *
         * @param runnable 定时器任务
         * @return 未启动的线程
         */
        @Override
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable, "freeze-effect-reset");
            thread.setDaemon(true);
            return thread;
        }
    }
}
