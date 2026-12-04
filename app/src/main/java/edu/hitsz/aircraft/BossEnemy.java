package edu.hitsz.aircraft;

import edu.hitsz.application.ImageManager;
import edu.hitsz.basic.World;
import edu.hitsz.prop.BombEffectContext;
import edu.hitsz.prop.FreezeEffectContext;
import edu.hitsz.strategy.RingShootStrategy;

/**
 * @brief Boss 敌机：贴顶横向往返，环形弹幕，血量 300。
 * <p>
 * 它不向下飞，纵向速度恒为 0，所以 {@link #forward()} 没有调用父类的速度积分，
 * 而是自己处理横向移动。为了让整个机身留在屏幕内，边界判断用的是
 * 图片半宽，而不是中心点贴边——Boss 图片远宽于普通敌机，按中心点算会让
 * 一半机身露到屏幕外。
 * <p>
 * 炸弹和冰冻对它完全无效：它是整局的高潮，不能被道具直接跳过。
 */
public class BossEnemy extends AbstractAircraft {

    /** @brief 默认横向速度的绝对值，方向在创建时随机。 */
    private static final int DEFAULT_SPEED_X = 3;
    /** @brief 默认纵向速度，Boss 不下降。 */
    private static final int DEFAULT_SPEED_Y = 0;
    /** @brief 默认生命值。 */
    private static final int DEFAULT_HP = 300;
    /** @brief 默认弹数，环形 20 发。 */
    private static final int DEFAULT_SHOOT_NUM = 20;
    /** @brief 默认单发伤害。 */
    private static final int DEFAULT_POWER = 25;
    /** @brief 射击方向向下，环形策略实际不使用这个值。 */
    private static final int DEFAULT_DIRECTION = 1;

    /**
     * @brief 按默认属性创建一个 Boss，横向方向随机。
     *
     * @param locationX 出生点 x 坐标
     * @param locationY 出生点 y 坐标
     * @return 配置好的 Boss
     */
    public static BossEnemy createDefault(int locationX, int locationY) {
        int speedX = Math.random() < 0.5 ? DEFAULT_SPEED_X : -DEFAULT_SPEED_X;
        return new BossEnemy(locationX, locationY, speedX, DEFAULT_SPEED_Y, DEFAULT_HP);
    }

    /**
     * @brief 创建一个 Boss。
     *
     * @param locationX 出生点 x 坐标
     * @param locationY 出生点 y 坐标
     * @param speedX    横向速度
     * @param speedY    纵向速度，通常为 0
     * @param hp        生命值
     */
    public BossEnemy(int locationX, int locationY, int speedX, int speedY, int hp) {
        super(locationX, locationY, speedX, speedY, hp, DEFAULT_SHOOT_NUM, DEFAULT_POWER, DEFAULT_DIRECTION);
        setShootStrategy(new RingShootStrategy());
    }

    /**
     * @brief 横向移动一步，撞到左右边界就夹回并反向。
     * <p>
     * 这里没有调用父类 {@code forward()}，因为父类按中心点 {@code 0} 和
     * {@code World.WIDTH} 夹取，而 Boss 需要按半宽夹取。先夹回再翻速度，
     * 避免出现“越界后翻速度再补一步”造成的边缘卡顿。
     * <p>
     * 最后一行把 y 坐标压到图片半高以下：出生点由 {@code Game} 给出，
     * 正常情况下就在这个位置，压一次是为了防止后续代码把它挪出屏幕顶部。
     */
    @Override
    public void forward() {
        locationX += speedX;
        int halfWidth = ImageManager.BOSS_ENEMY_IMAGE.getWidth() / 2;
        // 先夹回边界、再翻速度，避免贴边时卡一帧、轻微回跳。
        if (speedX < 0 && locationX <= halfWidth) {
            locationX = halfWidth;
            speedX = -speedX;
        } else if (speedX > 0 && locationX >= World.WIDTH - halfWidth) {
            locationX = World.WIDTH - halfWidth;
            speedX = -speedX;
        }
        if (locationY < ImageManager.BOSS_ENEMY_IMAGE.getHeight() / 2) {
            locationY = ImageManager.BOSS_ENEMY_IMAGE.getHeight() / 2;
        }
    }

    /**
     * @brief 空实现：Boss 免疫炸弹。
     * <p>
     * 重写为空方法而不是不写，是为了让“免疫”成为显式行为，读代码时一眼能看出来。
     *
     * @param context 炸弹效果上下文，Boss 不写入任何分数
     */
    @Override
    public void onBomb(BombEffectContext context) {
    }

    /**
     * @brief 空实现：Boss 免疫冰冻。
     *
     * @param context 冰冻效果上下文，Boss 不登记受影响目标
     */
    @Override
    public void onFreeze(FreezeEffectContext context) {
    }
}
