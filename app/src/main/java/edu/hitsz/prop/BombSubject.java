package edu.hitsz.prop;

/**
 * @brief 炸弹效果的主题：创建上下文并逐个通知观察者。
 */
public class BombSubject extends PropSubject {

    /**
     * @brief 触发一次炸弹，返回累计得分。
     * <p>
     * 上下文在触发前创建并传给每个观察者，观察者在自己的 {@code onBomb} 里
     * 调用 {@code addScoreBonus}。全部通知结束后把同一个上下文返回，
     * 调用方读 {@code getScoreBonus()} 就能拿到本次清场的总分。
     *
     * @return 本次炸弹的累计得分
     */
    public BombEffectContext trigger() {
        BombEffectContext context = new BombEffectContext();
        for (PropObserver observer : observers()) {
            observer.onBomb(context);
        }
        return context;
    }
}
