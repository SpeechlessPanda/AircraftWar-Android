package edu.hitsz.aircraft;

import edu.hitsz.bullet.BaseBullet;
import edu.hitsz.basic.AbstractFlyingObject;
import edu.hitsz.basic.World;
import edu.hitsz.prop.BombEffectContext;
import edu.hitsz.prop.FreezeEffectContext;
import edu.hitsz.prop.PropObserver;
import edu.hitsz.strategy.NoShootStrategy;
import edu.hitsz.strategy.ShootStrategy;
import java.util.Collections;
import java.util.List;

/**
 * @brief 所有飞机的抽象父类：血量、火力、射击策略，以及横向边界反弹。
 * <p>
 * 在 {@link AbstractFlyingObject} 的位移与碰撞之外，飞机多了三件事：
 * 用血量决定生死，用 {@link ShootStrategy} 决定弹幕形状，用
 * {@link PropObserver} 接收炸弹与冰冻效果。
 * <p>
 * 射击不写在子类里，而是组合一个策略对象。英雄机换火力道具时只替换策略，
 * 敌机在构造时各选一种默认策略，飞机类本身不需要知道扇形和环形怎么算。
 *
 * @author hitsz
 */
public abstract class AbstractAircraft extends AbstractFlyingObject implements PropObserver {

    /** @brief 炸弹击毁一架敌机给玩家的额外分数。 */
    protected static final int BOMB_SCORE_BONUS = 10;

    /** @brief 生命值上限，治疗与难度成长都以它为封顶。 */
    protected int maxHp;
    /** @brief 当前生命值，降到 0 即消失。 */
    protected int hp;
    /** @brief 一次射击生成几颗子弹，由策略读取。 */
    protected int shootNum;
    /** @brief 每颗子弹的伤害，由策略写入子弹。 */
    protected int power;
    /** @brief 射击方向，1 表示向下（敌机），-1 表示向上（英雄机）。 */
    protected int direction;
    /** @brief 当前射击策略，决定弹幕形状。 */
    protected ShootStrategy shootStrategy;
    /** @brief 冰冻期间禁止开火，解冻后恢复。 */
    private boolean shootingDisabledByFreeze;

    /**
     * @brief 创建一架不能射击的飞机，等价于射击数为 0、火力为 0。
     * <p>
     * 供只关心移动与碰撞的子类使用，例如 {@code MobEnemy}。
     *
     * @param locationX 中心点 x 坐标
     * @param locationY 中心点 y 坐标
     * @param speedX    每帧横向位移
     * @param speedY    每帧纵向位移
     * @param hp        初始生命值，同时作为上限
     */
    public AbstractAircraft(int locationX, int locationY, int speedX, int speedY, int hp) {
        this(locationX, locationY, speedX, speedY, hp, 0, 0, 0);
    }

    /**
     * @brief 创建一架完整配置的飞机。
     * <p>
     * 构造时先把策略设成 {@link NoShootStrategy} 作为安全默认值，子类构造完成后
     * 再换成真正需要的策略。这样即使某个子类忘了设置，调用 {@link #shoot()}
     * 也只会得到空列表，不会抛空指针。
     *
     * @param locationX 中心点 x 坐标
     * @param locationY 中心点 y 坐标
     * @param speedX    每帧横向位移
     * @param speedY    每帧纵向位移
     * @param hp        初始生命值，同时作为上限
     * @param shootNum  一次射击的弹数
     * @param power     每颗子弹伤害
     * @param direction 射击方向，1 向下，-1 向上
     */
    public AbstractAircraft(int locationX, int locationY, int speedX, int speedY, int hp, int shootNum, int power,
            int direction) {
        super(locationX, locationY, speedX, speedY);
        this.hp = hp;
        this.maxHp = hp;
        this.shootNum = shootNum;
        this.power = power;
        this.direction = direction;
        this.shootStrategy = new NoShootStrategy();
    }

    /**
     * @brief 移动一步，撞到左右边界就夹回并反向。
     * <p>
     * 顺序必须是“先夹回边界、再翻速度”。早期写法是位置越界就翻速度但不夹回来，
     * 敌机会先冲出边界几像素、下一帧再弹回，屏幕上表现为贴着边缘发抖。
     * 夹回之后中心点正好落在 {@code 0} 或 {@link World#WIDTH}，下一帧必定向反方向移动。
     */
    @Override
    public void forward() {
        super.forward();
        if (speedX < 0 && locationX <= 0) {
            locationX = 0;
            speedX = -speedX;
        } else if (speedX > 0 && locationX >= World.WIDTH) {
            locationX = World.WIDTH;
            speedX = -speedX;
        }
    }

    /**
     * @brief 扣血，血量归零时立即标记消失。
     * <p>
     * 这里不判断伤害来源，子弹、撞击、炸弹都走同一个入口。血量夹到 0 是为了让
     * {@code hp} 不会出现负数，绘制血条和解冻恢复都依赖这个不变量。
     *
     * @param decrease 扣减量，正数表示受伤
     */
    public void decreaseHp(int decrease) {
        hp -= decrease;
        if (hp <= 0) {
            hp = 0;
            vanish();
        }
    }

    /**
     * @brief 返回当前生命值。
     * @return 生命值，可能为 0
     */
    public int getHp() {
        return hp;
    }

    /**
     * @brief 返回生命值上限。
     * @return 上限值，难度成长会把它放大
     */
    public int getMaxHp() {
        return maxHp;
    }

    /**
     * @brief 当前血量占比，取值 0 到 1。
     * <p>
     * 放在 Model 而不是绘制代码里：它是纯函数，能用 JVM 单测锁住；同时在这里
     * 兜住 {@code maxHp <= 0} 的除零情况，View 不必再判边界。
     *
     * @return 血量比例，满血为 1，阵亡或非法上限为 0
     */
    public float getHpRatio() {
        if (maxHp <= 0) {
            return 0f;
        }
        return Math.max(0f, Math.min(1f, (float) hp / maxHp));
    }

    /**
     * @brief 回血，不会超过生命值上限。
     * @param increase 恢复量，正数表示治疗
     */
    public void increaseHp(int increase) {
        hp += increase;
        if (hp > maxHp) {
            hp = maxHp;
        }
    }

    /**
     * @brief 按当前策略生成子弹。
     * <p>
     * 冰冻期间直接返回空列表，而不是让策略返回空列表：策略只管弹幕形状，
     * “能不能开火”是飞机的状态。用 {@link Collections#emptyList()} 返回
     * 不可变空表，调用方 {@code addAll} 不会抛异常，也不会产生垃圾对象。
     *
     * @return 新生成的子弹列表，不会为 {@code null}
     */
    public List<BaseBullet> shoot() {
        if (shootingDisabledByFreeze) {
            return Collections.emptyList();
        }
        return shootStrategy.shoot(this);
    }

    /**
     * @brief 替换射击策略。
     *
     * @param shootStrategy 新策略，不能为 {@code null}
     * @throws IllegalArgumentException 传入 {@code null} 时抛出
     */
    public void setShootStrategy(ShootStrategy shootStrategy) {
        if (shootStrategy == null) {
            throw new IllegalArgumentException("shootStrategy cannot be null");
        }
        this.shootStrategy = shootStrategy;
    }

    /**
     * @brief 返回一次射击的弹数。
     * @return 弹数，至少为 1
     */
    public int getShootNum() {
        return shootNum;
    }

    /**
     * @brief 返回单发伤害。
     * @return 每颗子弹的扣血量
     */
    public int getPower() {
        return power;
    }

    /**
     * @brief 返回射击方向。
     * @return 1 向下，-1 向上
     */
    public int getDirection() {
        return direction;
    }

    /**
     * @brief 设置一次射击的弹数。
     * <p>
     * 下限夹到 1：火力道具恢复默认值时可能传 0，测试也可能传负数，
     * 弹数小于 1 会让扇形与环形策略产生除零或空弹幕。
     *
     * @param shootNum 目标弹数
     */
    public void setShootNum(int shootNum) {
        // 至少保留 1 发子弹，避免道具恢复或测试设置时出现非法值。
        this.shootNum = Math.max(1, shootNum);
    }

    /**
     * @brief 按难度系数放大速度。
     * <p>
     * 横向速度允许为 0，纵向速度至少保留 1。纵向为 0 的敌机（例如 Boss）
     * 会停在天上不动，看起来像卡死；保底 1 保证它总会往下走。
     *
     * @param factor 放大系数，1.0 表示不变
     */
    public void multiplySpeed(double factor) {
        speedX = (int) Math.round(speedX * factor);
        speedY = Math.max(1, (int) Math.round(speedY * factor));
    }

    /**
     * @brief 按难度系数放大生命值上限，并把新增部分补进当前血量。
     * <p>
     * 先取 {@code maxHp} 与原值的较大者，保证系数小于 1 时不会反向削弱敌机。
     * 当前血量同步加上增量，否则难度成长后满血敌机会立刻显示成残血。
     *
     * @param factor 放大系数，1.0 表示不变
     */
    public void increaseMaxHp(double factor) {
        int newMaxHp = Math.max(maxHp, (int) Math.round(maxHp * factor));
        int increase = newMaxHp - maxHp;
        maxHp = newMaxHp;
        hp += increase;
    }

    /**
     * @brief 把飞机恢复到一局开始时的状态。
     * <p>
     * 英雄机是单例，跨局复用，必须显式重置每个字段。{@code isValid} 也在这里
     * 复位，否则上一局阵亡留下的 {@code false} 会让新一局开局即消失。
     *
     * @param locationX     初始 x 坐标
     * @param locationY     初始 y 坐标
     * @param speedX        初始横向速度
     * @param speedY        初始纵向速度
     * @param hp            初始生命值，同时作为上限
     * @param shootNum      初始弹数
     * @param power         初始单发伤害
     * @param direction     初始射击方向
     * @param shootStrategy 初始射击策略
     */
    protected void resetAircraftState(int locationX, int locationY, int speedX, int speedY, int hp, int shootNum,
            int power, int direction, ShootStrategy shootStrategy) {
        this.locationX = locationX;
        this.locationY = locationY;
        this.speedX = speedX;
        this.speedY = speedY;
        this.hp = hp;
        this.maxHp = hp;
        this.shootNum = shootNum;
        this.power = power;
        this.direction = direction;
        this.shootingDisabledByFreeze = false;
        this.isValid = true;
        setShootStrategy(shootStrategy);
    }

    /**
     * @brief 炸弹效果：直接消失，并给玩家加一份清场分。
     * <p>
     * 已经失效的敌机不再计分，避免同一架敌机被子弹击毁后又被炸弹重复计分。
     * 加分不直接改 {@code Game.score}，而是写进上下文，由调用方统一结算，
     * 这样炸弹效果本身不依赖游戏引擎。
     *
     * @param context 炸弹效果上下文，用于累计清场得分
     */
    @Override
    public void onBomb(BombEffectContext context) {
        if (!notValid()) {
            vanish();
            context.addScoreBonus(BOMB_SCORE_BONUS);
        }
    }

    /**
     * @brief 冰冻效果默认实现：停住并禁止开火，恢复由上下文调度。
     * <p>
     * 精英敌机各自覆盖这个方法，用不同的冻结时长调用
     * {@link #freezeMovementAndShootingTemporarily}。
     *
     * @param context 冰冻效果上下文
     */
    @Override
    public void onFreeze(FreezeEffectContext context) {
        context.recordAffectedTarget();
        shootingDisabledByFreeze = true;
        setSpeed(0, 0);
    }

    /**
     * @brief 停住一段时间，到时恢复移动与开火。
     * <p>
     * 先关射击，再把“重新允许射击”作为回调交给上下文。速度恢复由上下文
     * 自己负责，因为只有它知道冻结前的原始速度。
     *
     * @param context       冰冻效果上下文
     * @param durationMillis 冻结时长，单位毫秒
     */
    protected void freezeMovementAndShootingTemporarily(FreezeEffectContext context, long durationMillis) {
        shootingDisabledByFreeze = true;
        context.freezeTemporarily(this, durationMillis, () -> shootingDisabledByFreeze = false);
    }

}
