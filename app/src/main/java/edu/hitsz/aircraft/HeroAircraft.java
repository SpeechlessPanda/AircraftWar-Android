package edu.hitsz.aircraft;

import edu.hitsz.application.ImageManager;
import edu.hitsz.basic.World;
import edu.hitsz.strategy.StraightShootStrategy;

/**
 * @brief 玩家操控的英雄机，全局唯一，跨局复用。
 * <p>
 * 用单例是因为整个游戏只有一架英雄机，而它会被 {@code Game}、触摸处理、
 * 绘制、道具效果多处引用。如果每局 new 一个，旧的引用会在切页后留下悬空对象；
 * 单例配合 {@link #resetForNewGame()} 把状态复位，比反复创建更省事。
 * <p>
 * 初始位置贴着屏幕底部，速度为零——它不靠 {@code forward()} 移动，而是由触摸
 * 回调直接设定坐标，所以 {@link #forward()} 是空实现。
 */
public class HeroAircraft extends AbstractAircraft {

    /** @brief 单例实例，用 {@code volatile} 保证双重检查锁定的可见性。 */
    private static volatile HeroAircraft heroAircraft;

    /** @brief 出生点 x：世界水平中心。 */
    private static final int INIT_LOCATION_X = World.WIDTH / 2;
    /** @brief 出生点 y：屏幕底部，机身上缘刚好贴住下边界。 */
    private static final int INIT_LOCATION_Y = World.HEIGHT - ImageManager.HERO_IMAGE.getHeight();
    /** @brief 初始横向速度，英雄机由触摸控制，保持 0。 */
    private static final int INIT_SPEED_X = 0;
    /** @brief 初始纵向速度，英雄机不自动前进。 */
    private static final int INIT_SPEED_Y = 0;
    /** @brief 初始生命值，也是普通模式下的上限。 */
    private static final int INIT_HP = 100;
    /** @brief 初始弹数，直射一发。 */
    private static final int INIT_SHOOT_NUM = 1;
    /** @brief 初始单发伤害，三发即可击毁 30 血的普通敌机。 */
    private static final int INIT_POWER = 30;
    /** @brief 射击方向向上。 */
    private static final int INIT_DIRECTION = -1;

    /**
     * @brief 私有构造：只允许通过 {@link #getInstance()} 创建。
     * <p>
     * 构造参数全部取自上面的常量，并把射击策略设为直射。
     */
    private HeroAircraft() {
        super(INIT_LOCATION_X, INIT_LOCATION_Y, INIT_SPEED_X, INIT_SPEED_Y, INIT_HP,
                INIT_SHOOT_NUM, INIT_POWER, INIT_DIRECTION);
        setShootStrategy(new StraightShootStrategy());
    }

    /**
     * @brief 返回英雄机单例，首次调用时创建。
     * <p>
     * 双重检查锁定：先读 {@code volatile} 字段避免每次加锁，为空时再进入同步块
     * 二次确认。第二次判断不能省，否则两个线程可能先后创建出两个实例。
     *
     * @return 全局唯一的英雄机
     */
    public static HeroAircraft getInstance() {
        if (heroAircraft == null) {
            synchronized (HeroAircraft.class) {
                if (heroAircraft == null) {
                    heroAircraft = new HeroAircraft();
                }
            }
        }
        return heroAircraft;
    }

    /**
     * @brief 临时火力结束后恢复默认直射。
     * <p>
     * 由 {@code FireModeManager} 在倒计时结束时回调，因此可能运行在定时线程上。
     * 这里只改策略与弹数，不碰位置和血量，避免影响正在进行的一局。
     */
    public void resetToDefaultFireMode() {
        // 临时火力结束后统一恢复成默认直射模式。
        setShootStrategy(new StraightShootStrategy());
        setShootNum(INIT_SHOOT_NUM);
    }

    /**
     * @brief 开新一局前把英雄机恢复到初始状态。
     * <p>
     * 单例跨局复用，所以位置、速度、血量、弹数、火力、存活标记都要显式复位。
     * 由 {@code Game} 的构造函数调用。
     */
    public void resetForNewGame() {
        resetAircraftState(INIT_LOCATION_X, INIT_LOCATION_Y, INIT_SPEED_X, INIT_SPEED_Y, INIT_HP, INIT_SHOOT_NUM,
                INIT_POWER, INIT_DIRECTION, new StraightShootStrategy());
    }

    /**
     * @brief 开发者模式：把生命值直接拉到指定值。
     * <p>
     * 必须同时改 {@code hp} 与 {@code maxHp}：只改 hp 的话上限仍是 100，
     * 之后任何 {@code increaseHp()} 都会被旧上限夹回去，血条也会显示成满格之外的
     * 比例。
     *
     * @param hp 新的生命值与上限
     */
    public void applyDeveloperMode(int hp) {
        this.maxHp = hp;
        this.hp = hp;
    }

    /**
     * @brief 空实现：英雄机由触摸直接设定坐标，不走速度积分。
     * <p>
     * 保留这个覆盖是为了明确表态——父类与敌机都会在这里累加速度，英雄机不会。
     */
    @Override
    public void forward() {
        // 英雄机由鼠标控制，不通过forward函数移动。
    }

}
