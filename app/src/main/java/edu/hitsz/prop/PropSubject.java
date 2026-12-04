package edu.hitsz.prop;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * @brief 道具效果的主题基类：维护观察者列表并提供只读视图。
 * <p>
 * 观察者模式把“触发效果”与“谁受影响”解耦：{@code Game} 只负责选出本帧
 * 还活着的对象注册进来，具体怎么反应由各对象的 {@code onBomb} /
 * {@code onFreeze} 决定。
 * <p>
 * 这里没有加锁，因为注册与触发都在游戏循环的同一个线程里完成，
 * 回调里也不会新增观察者。
 */
public abstract class PropSubject {

    /** @brief 已注册的观察者，按注册顺序触发。 */
    private final List<PropObserver> observers = new ArrayList<>();

    /**
     * @brief 注册一个观察者，{@code null} 会被忽略。
     *
     * @param observer 要通知的对象
     */
    public void addObserver(PropObserver observer) {
        if (observer != null) {
            observers.add(observer);
        }
    }

    /**
     * @brief 移除一个观察者。
     *
     * @param observer 要移除的对象，不在列表里时什么也不做
     */
    public void removeObserver(PropObserver observer) {
        observers.remove(observer);
    }

    /**
     * @brief 返回只读的观察者列表，供子类在 {@code trigger} 里遍历。
     * <p>
     * 包一层 {@link Collections#unmodifiableList} 是为了防止子类绕过
     * {@code addObserver} 直接改内部列表。
     *
     * @return 不可修改的观察者列表
     */
    protected List<PropObserver> observers() {
        return Collections.unmodifiableList(observers);
    }
}
