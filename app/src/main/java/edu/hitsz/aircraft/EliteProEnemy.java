package edu.hitsz.aircraft;

import edu.hitsz.basic.World;
import edu.hitsz.prop.BombEffectContext;
import edu.hitsz.prop.FreezeEffectContext;
import edu.hitsz.strategy.FanShootStrategy;

/**
 * @brief 王牌精英敌机：扇形弹幕、横向漂移、血量 70。
 * <p>
 * 五发扇形是精英敌机里最密的弹幕，靠 {@link FanShootStrategy} 把横向速度
 * 按 {@code (i - shootNum/2) * 2} 拉开，中间一发直下，两侧逐级外扩。
 * <p>
 * 它对炸弹和冰冻都有抗性：炸弹只扣 30 血而不是秒杀，冰冻只减速而不是停住。
 * 这两种抗性都通过覆盖 {@link PropObserver} 的方法实现，不修改父类逻辑。
 */
public class EliteProEnemy extends AbstractAircraft {

    /** @brief 炸弹对它造成的伤害，低于其 70 点生命值，因此一枚炸弹打不死。 */
    private static final int BOMB_DAMAGE = 30;

    /** @brief 默认横向速度的绝对值，方向在创建时随机。 */
    private static final int DEFAULT_SPEED_X = 2;
    /** @brief 默认下落速度。 */
    private static final int DEFAULT_SPEED_Y = 5;
    /** @brief 默认生命值。 */
    private static final int DEFAULT_HP = 70;

    /** @brief 默认弹数，五发扇形。 */
    private static final int DEFAULT_SHOOT_NUM = 5;
    /** @brief 默认单发伤害。 */
    private static final int DEFAULT_POWER = 30;
    /** @brief 射击方向向下。 */
    private static final int DEFAULT_DIRECTION = 1;

    /**
     * @brief 按默认属性创建一架王牌精英敌机，横向方向随机。
     *
     * @param locationX 出生点 x 坐标
     * @param locationY 出生点 y 坐标
     * @return 配置好的王牌精英敌机
     */
    public static EliteProEnemy createDefault(int locationX, int locationY) {
        int speedX = Math.random() < 0.5 ? DEFAULT_SPEED_X : -DEFAULT_SPEED_X;
        return new EliteProEnemy(locationX, locationY, speedX, DEFAULT_SPEED_Y, DEFAULT_HP);
    }

    /**
     * @brief 创建一架王牌精英敌机。
     *
     * @param locationX 出生点 x 坐标
     * @param locationY 出生点 y 坐标
     * @param speedX    横向速度
     * @param speedY    纵向速度
     * @param hp        生命值
     */
    public EliteProEnemy(int locationX, int locationY, int speedX, int speedY, int hp) {
        super(locationX, locationY, speedX, speedY, hp, DEFAULT_SHOOT_NUM, DEFAULT_POWER, DEFAULT_DIRECTION);
        setShootStrategy(new FanShootStrategy());
    }

    /**
     * @brief 移动一步，飞出屏幕底部即消失。
     */
    @Override
    public void forward() {
        super.forward();
        if (locationY >= World.HEIGHT) {
            vanish();
        }
    }

    /**
     * @brief 炸弹效果：扣 30 血而不是直接消失。
     * <p>
     * {@code wasAlive} 记录扣血前是否还活着，只有“扣血前活着、扣血后死掉”才
     * 计一次清场分。否则一架已经被子弹打死的敌机被炸弹再补一刀，分数会重复计算。
     *
     * @param context 炸弹效果上下文
     */
    @Override
    public void onBomb(BombEffectContext context) {
        boolean wasAlive = !notValid();
        decreaseHp(BOMB_DAMAGE);
        if (wasAlive && notValid()) {
            context.addScoreBonus(BOMB_SCORE_BONUS);
        }
    }

    /**
     * @brief 冰冻效果：速度减半 5 秒，不会完全停住。
     * <p>
     * 走 {@link FreezeEffectContext#slowTemporarily} 而不是
     * {@code freezeTemporarily}，因此它仍然会移动和开火，只是节奏变慢。
     *
     * @param context 冰冻效果上下文
     */
    @Override
    public void onFreeze(FreezeEffectContext context) {
        context.slowTemporarily(this, 0.5, context.getEliteProSlowMillis());
    }

}
