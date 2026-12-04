package edu.hitsz.prop;

/**
 * @brief 冰冻效果的主题：持有一个上下文，逐个通知观察者。
 * <p>
 * 与炸弹主题的区别是上下文由外部传入。冰冻需要记录受影响的敌机数量
 * 来解锁成就，也需要同一个调度器处理所有对象，因此上下文必须提前创建、
 * 由调用方持有，触发结束后还能继续读取。
 */
public class FreezeSubject extends PropSubject {

    /** @brief 本次冰冻共享的效果上下文。 */
    private final FreezeEffectContext context;

    /**
     * @brief 绑定一个效果上下文。
     *
     * @param context 调用方创建的上下文，不能为 {@code null}
     */
    public FreezeSubject(FreezeEffectContext context) {
        this.context = context;
    }

    /**
     * @brief 触发一次冰冻，返回共享的上下文。
     *
     * @return 与构造时相同的上下文，其中记录了受影响目标数
     */
    public FreezeEffectContext trigger() {
        for (PropObserver observer : observers()) {
            observer.onFreeze(context);
        }
        return context;
    }
}
