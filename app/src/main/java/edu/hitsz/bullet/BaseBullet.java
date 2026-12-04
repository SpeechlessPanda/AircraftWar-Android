package edu.hitsz.bullet;

import edu.hitsz.basic.World;
import edu.hitsz.basic.AbstractFlyingObject;
import edu.hitsz.prop.BombEffectContext;
import edu.hitsz.prop.FreezeEffectContext;
import edu.hitsz.prop.PropObserver;

/**
 * @brief 子弹基类：承载伤害值，负责出界消失，并作为观察者接收炸弹与冰冻效果。
 * <p>
 * 英雄机和敌机都发射子弹，飞行规则一致，只有图片和速度来源不同，因此用两个
 * 空子类 {@link HeroBullet}、{@link EnemyBullet} 区分身份，而不是区分行为。
 * 身份有两处用处：{@code ImageManager} 按类名查图片；射击策略按
 * {@code instanceof HeroAircraft} 决定子弹速度。
 * <p>
 * 实现 {@link PropObserver} 是为了让“炸弹”和“冰冻”能统一作用到屏幕上的所有
 * 子弹：炸弹让子弹消失，冰冻让子弹停住一段时间。
 *
 * @author hitsz
 */
public abstract class BaseBullet extends AbstractFlyingObject implements PropObserver {

    /** @brief 命中时扣除对方多少生命值。 */
    private int power = 0;

    /** @brief 是否正被冰冻效果停住。 */
    private boolean frozenBySupply = false;

    /**
     * @brief 创建一颗子弹。
     *
     * @param locationX 中心点 x 坐标
     * @param locationY 中心点 y 坐标
     * @param speedX    每帧横向位移
     * @param speedY    每帧纵向位移，负数向上飞
     * @param power     命中伤害
     */
    public BaseBullet(int locationX, int locationY, int speedX, int speedY, int power) {
        super(locationX, locationY, speedX, speedY);
        this.power = power;
    }

    /**
     * @brief 移动一步，出界即消失。
     * <p>
     * 先调父类做纯位移，再判断四条边界。y 方向分两种情况：向下飞的子弹到
     * 世界底部出界，向上飞的子弹到顶部出界。这里用 {@code speedY > 0} 区分方向，
     * 而不是看位置符号，因为向上飞的子弹出生点就在屏幕下方。
     */
    @Override
    public void forward() {
        super.forward();

        // 判定 x 轴出界。
        if (locationX <= 0 || locationX >= World.WIDTH) {
            vanish();
        }

        // 判定 y 轴出界。
        if (speedY > 0 && locationY >= World.HEIGHT) {
            // 向下飞行出界。
            vanish();
        } else if (locationY <= 0) {
            // 向上飞行出界。
            vanish();
        }
    }

    /**
     * @brief 返回命中伤害。
     * @return 扣血量，由射击策略从飞机的 {@code power} 传入
     */
    public int getPower() {
        return power;
    }

    /**
     * @brief 是否被冰冻停住。
     * @return {@code true} 表示当前速度为零且由冰冻效果托管
     */
    public boolean isFrozenBySupply() {
        return frozenBySupply;
    }

    /**
     * @brief 速度是否被临时效果锁住。
     * <p>
     * 覆盖父类，让冰冻上下文知道这颗子弹的速度已经归零，不必再叠加减速。
     *
     * @return 与 {@link #isFrozenBySupply()} 相同
     */
    @Override
    public boolean isTemporarySpeedLocked() {
        return frozenBySupply;
    }

    /**
     * @brief 炸弹效果：直接消失。
     * <p>
     * 炸弹清场时敌机按血量结算，子弹没有血量，统一抹掉即可。
     *
     * @param context 炸弹效果上下文，子弹不参与计分
     */
    @Override
    public void onBomb(BombEffectContext context) {
        vanish();
    }

    /**
     * @brief 冰冻效果：停住，过一段时间恢复。
     * <p>
     * 先置 {@code frozenBySupply}，再把恢复动作作为回调交给
     * {@link FreezeEffectContext#freezeTemporarily}。冻结期间
     * {@code Game.resolveBulletCollisions} 会跳过这颗子弹，避免它停在敌机身上
     * 继续判定命中。
     *
     * @param context 冰冻效果上下文，提供冻结时长与调度器
     */
    @Override
    public void onFreeze(FreezeEffectContext context) {
        frozenBySupply = true;
        context.freezeTemporarily(this, context.getBulletFreezeMillis(), () -> frozenBySupply = false);
    }
}
