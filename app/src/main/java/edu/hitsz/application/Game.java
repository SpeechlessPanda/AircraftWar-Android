package edu.hitsz.application;

import edu.hitsz.aircraft.*;
import edu.hitsz.basic.AbstractFlyingObject;
import edu.hitsz.basic.World;
import edu.hitsz.bullet.BaseBullet;
import edu.hitsz.dao.ScoreRecord;
import edu.hitsz.dao.ScoreRecordDao;
import edu.hitsz.dao.ScoreRecordDaoFactory;
import edu.hitsz.factory.*;
import edu.hitsz.prop.AbstractProp;
import edu.hitsz.prop.BombEffectContext;
import edu.hitsz.prop.BombSubject;
import edu.hitsz.prop.BombSupply;
import edu.hitsz.prop.FreezeEffectContext;
import edu.hitsz.prop.FreezeSubject;
import edu.hitsz.prop.FreezeSupply;
import edu.hitsz.render.Sprite;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedList;
import java.util.List;
import java.util.Objects;
import java.util.Random;

/**
 * @brief 游戏主循环与规则引擎：一帧一帧地推进整局游戏。
 * <p>
 * 本类<b>不依赖任何 Android 或 UI 类型</b>，因此能在 JVM 单测里直接跑。
 * 一帧内发生的“要出声”的事情以 {@link GameEvent} 记录，由 View 取走后播放，
 * 本类不接触任何音频 API。
 * <p>
 * 一次 {@link #tick()} 推进一帧，节奏由调用方决定（{@code ui.BaseGame} 的绘制线程，
 * 或测试代码）；渲染与输入都在外部。
 * 这样<b>所有</b>游戏状态只在单一线程内变更，不存在并发读写集合的问题。
 * <p>
 * 难度差异通过一组 {@code protected} 钩子表达（初始周期、数量上限、概率、
 * 成长曲线），{@code EasyGame} / {@code NormalGame} / {@code HardGame} 只覆盖
 * 需要的部分，帧流程本身完全复用。这就是模板方法模式：
 * 父类固定“生成 → 射击 → 移动 → 碰撞 → 成长 → 清理 → 判负”的顺序，
 * 子类只换参数。
 *
 * @author hitsz
 */
public abstract class Game {

    /**
     * @brief 游戏结束回调，引擎在一局结束时调用一次。
     * <p>
     * 回调来自绘制线程，界面实现必须自己切回主线程再改 View。
     */
    public interface GameOverListener {
        /**
         * @brief 一局结束。
         *
         * @param difficulty         本局难度
         * @param score              最终得分
         * @param achievementSummary 成就摘要，可能是“暂无成就”
         */
        void onGameOver(String difficulty, int score, String achievementSummary);
    }

    /** @brief 难度为空时的默认值。 */
    private static final String DEFAULT_DIFFICULTY = "normal";
    /** @brief 玩家名为空时的默认值。 */
    private static final String DEFAULT_PLAYER_NAME = "Player";
    /** @brief 同屏敌机总数上限。 */
    private static final int DEFAULT_MAX_ENEMY_COUNT = 7;
    /** @brief 基础精英同屏上限。 */
    private static final int DEFAULT_MAX_ELITE_ENEMY_COUNT = 1;
    /** @brief 强化精英同屏上限。 */
    private static final int DEFAULT_MAX_ELITE_PLUS_ENEMY_COUNT = 1;
    /** @brief 王牌精英同屏上限。 */
    private static final int DEFAULT_MAX_ELITE_PRO_ENEMY_COUNT = 1;
    /** @brief 三种精英合计的同屏上限。 */
    private static final int DEFAULT_MAX_TOTAL_ELITE_COUNT = 3;
    /** @brief Boss 同屏上限。 */
    private static final int DEFAULT_MAX_BOSS_COUNT = 1;

    /** @brief 普通敌机概率，与下面两项一起构成累计区间。 */
    private static final double MOB_ENEMY_PROBABILITY = 0.40;
    /** @brief 基础精英概率。 */
    private static final double ELITE_ENEMY_PROBABILITY = 0.25;
    /** @brief 强化精英概率，剩余部分归王牌精英。 */
    private static final double ELITE_PLUS_ENEMY_PROBABILITY = 0.20;
    /**
     * @brief 击毁敌机后掉落补给的概率。
     * <p>
     * 取值比早期版本更高，让玩家更频繁拿到补给，从资源侧降低难度。
     */
    private static final double SUPPLY_DROP_PROBABILITY = 0.30;
    /** @brief 第一个 Boss 的触发分数，之后按同样间隔递增。 */
    private static final int BOSS_SCORE_THRESHOLD = 300;
    /** @brief Boss 被击毁时掉落的补给数量。 */
    private static final int BOSS_SUPPLY_DROP_COUNT = 3;

    /** 一帧的固定时间步长（毫秒）。界面层的绘制线程按此间隔调用 {@link #tick()}。 */
    public static final int FRAME_INTERVAL_MILLIS = 40;

    /** 开发者模式下的英雄机血量。 */
    static final int DEVELOPER_HERO_HP = 100000;

    /**
     * 开发者模式下的英雄机射击周期（单位：帧）。
     * <p>
     * 0.1 秒 ÷ 40ms = 2.5 帧，整数表示不了；配合“开火后减去周期、保留余数”的计数器，
     * 实际节奏是 3、2、3、2… 长期平均正好 100ms，不会退化成 120ms。
     */
    static final double DEVELOPER_HERO_SHOOT_CYCLE = 2.5;

    /** 开发者模式下撞机的固定伤害：100000 血能扛 100 次，足够演示。 */
    static final int DEVELOPER_COLLISION_DAMAGE = 1000;

    /** @brief 本局背景图，取自 {@code ImageManager}，按难度选择。 */
    private final Sprite backgroundImage;
    /** @brief 背景纵向滚动偏移，每帧加一，按图块高度取模。 */
    private int backgroundOffset;

    /** @brief 全局唯一的英雄机，构造时复位到初始状态。 */
    private final HeroAircraft heroAircraft;
    /** @brief 本帧存活的敌机，包含各种精英与 Boss。 */
    private final List<AbstractAircraft> enemyAircrafts;
    /** @brief 英雄机发射的子弹。 */
    private final List<BaseBullet> heroBullets;
    /** @brief 敌机发射的子弹。 */
    private final List<BaseBullet> enemyBullets;
    /** @brief 场上尚未被拾取的补给。 */
    private final List<AbstractProp> props;

    /** @brief 敌机生成周期（帧），难度成长会把它调小。 */
    protected double enemySpawnCycle = 20;
    /** @brief 距上次生成已经过去的帧数。 */
    private int enemySpawnCounter = 0;

    /** @brief 英雄机射击周期（帧）。 */
    protected double heroShootCycle = 14;
    /** @brief 敌机射击周期（帧）。 */
    protected double enemyShootCycle = 28;
    /**
     * @brief 英雄机开火计数器。
     * <p>
     * 用 {@code double} 是为了支持 2.5 帧这种非整数周期：每次开火减去周期
     * 而不是归零，余数会累积，长期平均才准确。
     */
    private double heroShootCounter = 0;
    /** @brief 敌机开火计数器，周期是整数，用 {@code int} 即可。 */
    private int enemyShootCounter = 0;
    /** @brief 难度成长计数器，每满一个周期触发一次成长。 */
    private int difficultyProgressCounter = 0;

    /** @brief 当前玩家分数，只在游戏线程内读写。 */
    private int score = 0;

    /** @brief 四种敌机工厂，构造时创建一次，避免每帧 new。 */
    private final EnemyFactory mobEnemyFactory = new MobEnemyFactory();
    private final EnemyFactory eliteEnemyFactory = new EliteEnemyFactory();
    private final EnemyFactory elitePlusEnemyFactory = new ElitePlusEnemyFactory();
    private final EnemyFactory eliteProEnemyFactory = new EliteProEnemyFactory();

    /** @brief 当前是否有 Boss 在场，用于切换 BGM 与限制同屏数量。 */
    private boolean bossAlive = false;
    /** @brief 下一个 Boss 的触发分数，每刷一只就加上阈值。 */
    private int nextBossScore;
    /** @brief 敌机速度倍率，难度成长会抬高。 */
    protected double enemySpeedMultiplier = 1.0;
    /** @brief 敌机血量倍率，难度成长会抬高。 */
    protected double enemyHpMultiplier = 1.0;

    /** @brief 本局难度字符串，规范化后的小写形式。 */
    private final String difficulty;
    /** @brief 成绩存储接口，具体实现由 {@code ScoreRecordDaoFactory} 决定。 */
    private final ScoreRecordDao scoreRecordDao;
    /** @brief 结束回调，由界面层传入。 */
    private final GameOverListener gameOverListener;
    /** @brief 本局成就记录。 */
    private final AchievementManager achievementManager;

    /**
     * 上一帧产生、尚未被 View 取走的事件。
     * <p>
     * 只在 {@link #tick()} 所在的线程里读写（View 的绘制线程或单测线程），不需要加锁。
     */
    private final List<GameEvent> pendingEvents = new ArrayList<>();

    /** @brief 是否已启动，{@code false} 时 {@link #tick()} 直接返回。 */
    private boolean running;
    /** @brief 是否暂停，暂停只挡 {@link #tick()}，不影响 {@code running}。 */
    private boolean paused;
    /** @brief 是否已经发过结束回调，保证一局只结算一次。 */
    private boolean gameOverNotified;
    /** @brief 开发者模式：由界面层通过工厂注入，Model 不读偏好。 */
    private boolean developerMode;

    /** @brief 玩家名，由 GameFactory 在创建对局时注入；未注入时回落到默认名。 */
    private String playerName = DEFAULT_PLAYER_NAME;

    /**
     * @brief 本局专用随机源。
     * <p>
     * 常规对局用 {@link Random} 的无种子构造（行为与 {@code Math.random()} 同类，
     * 每个实例独立）；特殊挑战通过 {@link #setSeed(long)} 换成固定种子，
     * 让所有玩家在同一挑战下拿到完全相同的敌机序列。
     * <p>
     * 统一走这个字段而不是静态 {@code Math.random()}，是因为静态方法无法被
     * 同一进程内的多个对局分别控制。
     */
    private final Random random = new Random();

    /** @brief 本局随机种子；{@code null} 表示未使用固定种子。 */
    private Long seed;

    /** @brief 补给掉率系数，特殊挑战用它调整「同难度不同掉落」。 */
    private double supplyDropMultiplier = 1.0;

    /**
     * @brief 用默认难度创建对局，主要供测试与兜底路径使用。
     */
    public Game() {
        this(DEFAULT_DIFFICULTY, null);
    }

    /**
     * @brief 按难度创建对局，不带结束回调。
     *
     * @param difficulty 难度字符串，{@code null} 按 normal 处理
     */
    public Game(String difficulty) {
        this(difficulty, null);
    }

    /**
     * @brief 创建一局游戏并完成全部初始化。
     * <p>
     * 初始化顺序有依赖，不能随意调换：
     * <ol>
     *   <li>先规范化难度，因为背景图与存储实现都要用它。</li>
     *   <li>再取背景图与 DAO，二者都依赖 {@code ImageManager} 与工厂是否已安装。</li>
     *   <li>然后读各难度的初始周期，这一步调用子类覆盖的钩子。</li>
     *   <li>最后取英雄机单例并复位——它跨局复用，上一局的血量与策略必须清掉。</li>
     * </ol>
     * 四个对象列表在这里创建，之后每帧只增删元素，不再整体替换，
     * 这样 {@link #tick()} 与绘制线程始终看到同一个容器。
     *
     * @param difficulty        难度字符串
     * @param gameOverListener  结束回调，可为 {@code null}
     */
    public Game(String difficulty, GameOverListener gameOverListener) {
        this.difficulty = normalizeDifficulty(difficulty);
        this.backgroundImage = ImageManager.getBackgroundImageForDifficulty(this.difficulty);
        // 存储介质由工厂决定：应用内注入 Context 后走 SQLite，JVM 单测回落到文本文件。
        this.scoreRecordDao = ScoreRecordDaoFactory.create(this.difficulty);
        this.gameOverListener = gameOverListener;
        this.achievementManager = new AchievementManager();
        this.enemySpawnCycle = initialEnemySpawnCycle();
        this.heroShootCycle = initialHeroShootCycle();
        this.enemyShootCycle = initialEnemyShootCycle();
        this.nextBossScore = bossScoreThreshold();
        heroAircraft = HeroAircraft.getInstance();
        heroAircraft.resetForNewGame();

        enemyAircrafts = new LinkedList<>();
        heroBullets = new LinkedList<>();
        enemyBullets = new LinkedList<>();
        props = new LinkedList<>();
    }

    /**
     * @brief 标记对局开始，之后 {@link #tick()} 才会推进。
     * <p>
     * 只改标志位，不启动线程也不播音乐：推进节奏由外部绘制循环决定，
     * 音频由 View 负责。重复调用是空操作。
     */
    public final void start() {
        if (running) {
            return;
        }
        running = true;
    }

    /**
     * @brief 停止推进。多次调用安全。
     * <p>
     * 只改标志位，不碰音频：BGM 由 View 在页面切换时处理。停止后可以再次
     * {@link #start()}，对局状态不会丢。
     */
    public final void stop() {
        running = false;
    }

    /**
     * @brief 对局是否处于可推进状态。
     *
     * @return {@code true} 表示 {@link #tick()} 会真正执行
     */
    public final boolean isRunning() {
        return running;
    }

    /**
     * @brief 开启开发者模式：英雄机血量拉满，射击周期固定 0.1 秒。
     * <p>
     * 由 {@link GameFactory} 在对局创建后调用。模式值来自界面层读到的偏好——
     * 本类不 import Android，不能自己读 SharedPreferences。
     * <p>
     * 同时把计数器清零：开发者模式可能在任意时刻开启，残留的计数值会让第一次
     * 开火提前或延后。
     */
    public final void enableDeveloperMode() {
        developerMode = true;
        heroAircraft.applyDeveloperMode(DEVELOPER_HERO_HP);
        heroShootCycle = DEVELOPER_HERO_SHOOT_CYCLE;
        heroShootCounter = 0;
    }

    /**
     * @brief 是否处于开发者模式。
     * @return {@code true} 表示撞机只造成固定伤害且射速固定
     */
    public final boolean isDeveloperMode() {
        return developerMode;
    }

    /**
     * @brief 暂停推进：只挡住 {@link #tick()}，不改 {@code running}，也不碰音频。
     * <p>
     * 为什么不复用 {@link #stop()}：stop 会掐掉 BGM，恢复时又会一律重播普通 BGM
     * （Boss 战暂停一次就回不去了）；而且页面生命周期里的
     * {@code if (!isRunning()) start()} 会把暂停误判成“没在跑”，切后台回来自动解除暂停。
     */
    public final void pause() {
        paused = true;
    }

    /**
     * @brief 恢复推进。多次调用安全。
     */
    public final void resume() {
        paused = false;
    }

    /**
     * @brief 是否处于暂停状态。
     * @return {@code true} 表示被玩家暂停，与切后台的停止不同
     */
    public final boolean isPaused() {
        return paused;
    }

    /**
     * @brief 推进一帧：生成敌机、射击、移动、碰撞、难度成长、清理与结束判定。
     * <p>
     * 未启动、暂停或已经结束时直接返回，外部循环因此不需要先判断状态。
     * <p>
     * 执行顺序是刻意排的：先生成与射击，让本帧新出现的对象参与移动；
     * 再移动，让坐标更新后再判碰撞；然后碰撞，此时所有对象都在最新位置；
     * 接着成长与清理，把本帧被标记失效的对象从列表里删掉；最后检查结束，
     * 保证玩家看到的是完整的最后一帧。
     * <p>
     * 敌机生成一次刷两架，第二架在第一架是精英时强制降级为普通敌机，
     * 避免同一帧刷出两架精英把屏幕压力顶满。
     */
    public final void tick() {
        if (!running || paused || gameOverNotified) {
            return;
        }

        enemySpawnCounter++;
        if (enemySpawnCounter >= enemySpawnCycle) {
            enemySpawnCounter = 0;
            boolean spawnedElite = false;
            // i 从 0 到 1：一轮最多生成两架。
            for (int i = 0; i < 2; i++) {
                AbstractAircraft newEnemy = createEnemyAircraft(spawnedElite);
                if (newEnemy != null) {
                    enemyAircrafts.add(newEnemy);
                    if (isEliteEnemy(newEnemy)) {
                        spawnedElite = true;
                    }
                }
            }
        }
        createBossWhenNeeded();

        // 飞机发射子弹。
        shootAction();
        // 子弹移动。
        bulletsMoveAction();
        // 飞机移动。
        aircraftsMoveAction();
        // 撞击检测。
        crashCheckAction();
        updateDifficultyProgression();
        // 后处理。
        postProcessAction();
        // 背景滚动。周期按图块高度算而不是世界高度：两者不相等时（长屏手机），
        // 用 World.HEIGHT 取模会让滚动到末尾时背景位置突跳一圈。
        backgroundOffset = (backgroundOffset + 1) % World.BACKGROUND_TILE_HEIGHT;
        // 游戏结束检查。
        checkResultAction();
    }

    // ***********************
    // 渲染层读取的状态
    // ***********************

    /**
     * @brief 返回英雄机，绘制层与触摸处理都要用它。
     *
     * @return 全局唯一的英雄机
     */
    public HeroAircraft getHeroAircraft() {
        return heroAircraft;
    }

    /**
     * @brief 返回敌机列表的只读视图。
     * <p>
     * 包一层 {@link Collections#unmodifiableList} 而不是返回原列表：绘制层
     * 与事件层都能拿到它，写保护可以防止外部误删元素导致游戏状态错乱。
     *
     * @return 不可修改的敌机列表
     */
    public List<AbstractAircraft> getEnemyAircrafts() {
        return Collections.unmodifiableList(enemyAircrafts);
    }

    /**
     * @brief 返回英雄机子弹的只读视图。
     * @return 不可修改的子弹列表
     */
    public List<BaseBullet> getHeroBullets() {
        return Collections.unmodifiableList(heroBullets);
    }

    /**
     * @brief 返回敌机子弹的只读视图。
     * @return 不可修改的子弹列表
     */
    public List<BaseBullet> getEnemyBullets() {
        return Collections.unmodifiableList(enemyBullets);
    }

    /**
     * @brief 返回场上补给的只读视图。
     * @return 不可修改的补给列表
     */
    public List<AbstractProp> getProps() {
        return Collections.unmodifiableList(props);
    }

    /**
     * @brief 返回本局背景图。
     * @return 按难度选择的背景精灵
     */
    public Sprite getBackgroundImage() {
        return backgroundImage;
    }

    /**
     * @brief 返回背景图纵向偏移，渲染层据此画上下两张拼接的滚动背景。
     * @return 偏移量，范围在 {@code [0, BACKGROUND_TILE_HEIGHT)} 内
     */
    public int getBackgroundOffset() {
        return backgroundOffset;
    }

    /**
     * @brief 返回当前得分。
     * @return 玩家分数
     */
    public int getScore() {
        return score;
    }

    /**
     * @brief 返回本局难度。
     * @return 规范化后的难度字符串
     */
    public String getDifficulty() {
        return difficulty;
    }

    /**
     * @brief 返回本局成就记录。
     * @return 成就管理器
     */
    public AchievementManager getAchievementManager() {
        return achievementManager;
    }

    /**
     * @brief 把英雄机放到世界坐标 (x, y)。
     * <p>
     * 触摸坐标先经 {@code BaseGame} 换算成世界坐标，再交给这里。越界坐标直接
     * 丢弃而不是夹到边界：一次异常事件不应该把飞机挪到屏幕边缘。
     *
     * @param x 目标 x 坐标
     * @param y 目标 y 坐标
     */
    public void moveHeroTo(int x, int y) {
        if (x < 0 || x > World.WIDTH || y < 0 || y > World.HEIGHT) {
            return;
        }
        heroAircraft.setLocation(x, y);
    }

    // ***********************
    // Action 各部分
    // ***********************

    /**
     * @brief 推进双方的射击计时器，到点就生成子弹。
     * <p>
     * 英雄机与敌机各用一个计数器，是为了让难度能分别调节：困难难度会让
     * 英雄机越来越慢、敌机越来越快。
     * <p>
     * 英雄机的计数器是 {@code double}，用“减去周期”而不是“归零”，
     * 这样 2.5 帧这种非整数周期能靠余数累积成 3、2、3、2 的节奏。
     */
    private void shootAction() {
        // 将英雄机和敌机的开火节奏拆开，便于分别调节难度。
        heroShootCounter++;
        if (heroShootCounter >= heroShootCycle) {
            // 减去周期而不是归零：2.5 帧这种非整数周期要靠余数累积才准。
            heroShootCounter -= heroShootCycle;
            heroBullets.addAll(heroAircraft.shoot());
        }

        enemyShootCounter++;
        if (enemyShootCounter >= enemyShootCycle) {
            enemyShootCounter = 0;
            for (AbstractAircraft enemyAircraft : enemyAircrafts) {
                if (enemyAircraft.notValid()) {
                    continue;
                }
                enemyBullets.addAll(enemyAircraft.shoot());
            }
        }
    }

    /**
     * @brief 两边的子弹各移动一步。
     * <p>
     * 分开遍历而不是合并成一个列表，因为出界判定依赖各自的速度方向，
     * 而且分开后绘制层可以按“敌方在下、我方在上”的顺序分层。
     */
    private void bulletsMoveAction() {
        for (BaseBullet bullet : heroBullets) {
            bullet.forward();
        }
        for (BaseBullet bullet : enemyBullets) {
            bullet.forward();
        }
    }

    /**
     * @brief 敌机与补给各移动一步。
     * <p>
     * 英雄机不在这里移动——它由触摸直接设定坐标。子弹已经在
     * {@link #bulletsMoveAction()} 里单独处理。
     */
    private void aircraftsMoveAction() {
        for (AbstractAircraft enemyAircraft : enemyAircrafts) {
            enemyAircraft.forward();
        }
        for (AbstractProp prop : props) {
            prop.forward();
        }
    }

    /**
     * @brief 碰撞检测：子弹互消、敌弹打英雄、英雄子弹打敌机、撞机、拾取补给。
     * <p>
     * 处理顺序决定了同一帧里多个碰撞的结算方式：
     * <ol>
     *   <li>先让双方子弹互相抵消。已经抵消的子弹在 {@code vanish()} 后
     *       {@code notValid()} 为真，后面的循环会跳过它们，不会出现
     *       “一颗敌弹既被抵消又打中英雄”的重复结算。</li>
     *   <li>再处理敌弹命中英雄。{@code heroAircraft.crash(bullet) ||
     *       bullet.crash(heroAircraft)} 两个方向都测：{@code crash} 的判定
     *       会按“谁是飞机”压缩纵向范围，两个方向的几何含义不同，都必须覆盖。</li>
     *   <li>然后英雄子弹打敌机。内层循环遇到已失效的敌机要跳过，
     *       否则两发子弹同时命中同一架敌机时，第二发会重复加分、重复掉落。</li>
     *   <li>接着撞机。普通模式一次碰撞即死，开发者模式改为固定伤害，
     *       否则 10 万血会被一次碰撞直接抹平。</li>
     *   <li>最后拾取补给。炸弹与冰冻要先触发观察者效果，再调用
     *       {@code prop.active()}，顺序反了会让英雄机先获得火力再清场。</li>
     * </ol>
     */
    private void crashCheckAction() {
        // 先处理子弹互相抵消，避免已经碰撞失效的子弹继续参与后续命中判定。
        resolveBulletCollisions(heroBullets, enemyBullets, enemyAircrafts);

        for (BaseBullet bullet : enemyBullets) {
            if (bullet.notValid()) {
                continue;
            }
            if (heroAircraft.crash(bullet) || bullet.crash(heroAircraft)) {
                // 敌机子弹打中英雄机也要出声（PPT 要求 bullet_hit 覆盖两个方向）。
                emit(GameEvent.BULLET_HIT);
                heroAircraft.decreaseHp(bullet.getPower());
                bullet.vanish();
            }
        }

        for (BaseBullet bullet : heroBullets) {
            if (bullet.notValid()) {
                continue;
            }
            for (AbstractAircraft enemyAircraft : enemyAircrafts) {
                if (enemyAircraft.notValid()) {
                    // 已被其他子弹击毁的敌机，不再检测，
                    // 避免多个子弹重复击毁同一敌机的判定。
                    continue;
                }

                if (enemyAircraft.crash(bullet)) {
                    emit(GameEvent.BULLET_HIT);
                    enemyAircraft.decreaseHp(bullet.getPower());
                    bullet.vanish();
                    // 扣血后再判一次失效：这一发把敌机打死了才结算分数与掉落。
                    if (enemyAircraft.notValid()) {
                        addScore(10);
                        if (enemyAircraft instanceof EliteProEnemy) {
                            achievementManager.unlock(Achievement.ACE_HUNTER);
                        }
                        createSupplyAfterEnemyCrash(enemyAircraft);
                    }
                }
            }
        }

        for (AbstractAircraft enemyAircraft : enemyAircrafts) {
            if (enemyAircraft.notValid()) {
                continue;
            }
            if (enemyAircraft.crash(heroAircraft) || heroAircraft.crash(enemyAircraft)) {
                enemyAircraft.vanish();
                createSupplyAfterEnemyCrash(enemyAircraft);
                // 普通模式撞击即死；开发者模式改成固定伤害，
                // 否则 100000 血会被一次碰撞直接抹平，“高血量”就成了摆设。
                heroAircraft.decreaseHp(developerMode ? DEVELOPER_COLLISION_DAMAGE : Integer.MAX_VALUE);
            }
        }

        for (AbstractProp prop : props) {
            if (prop.notValid()) {
                continue;
            }
            if (heroAircraft.crash(prop) || prop.crash(heroAircraft)) {
                if (prop instanceof BombSupply) {
                    BombEffectContext context = triggerBombEffectForObservers(enemyAircrafts, enemyBullets);
                    addScore(context.getScoreBonus());
                    unlockBombSweep(context.getScoreBonus());
                } else if (prop instanceof FreezeSupply) {
                    FreezeEffectContext context = triggerFreezeEffectForObservers(enemyAircrafts, enemyBullets);
                    unlockFreezeControl(context.getAffectedTargetCount());
                }
                prop.active(heroAircraft);
                // PPT 要求：炸弹只响爆炸声，普通道具才响补给声。
                emit(prop instanceof BombSupply ? GameEvent.BOMB_EXPLOSION : GameEvent.GET_SUPPLY);
                prop.vanish();
            }
        }

    }

    /**
     * @brief 后处理：删除失效对象，并检测 Boss 是否刚被击毁。
     * <p>
     * 用 {@code removeIf} 配合方法引用 {@code AbstractFlyingObject::notValid}，
     * 相当于对每个列表执行一次“保留有效对象”的过滤。放在所有碰撞判定之后，
     * 保证本帧内已经失效的对象还能被其他判定读到（例如敌机被击毁后仍要掉落补给）。
     * <p>
     * Boss 的检测用“上一帧是否有、这一帧是否还有”的差值，而不是在击毁分支里
     * 直接发事件：Boss 可能被子弹、撞机、炸弹三种方式击毁，集中在这里判断
     * 只需要写一次。
     */
    private void postProcessAction() {
        boolean hadBossAlive = bossAlive;
        enemyBullets.removeIf(AbstractFlyingObject::notValid);
        heroBullets.removeIf(AbstractFlyingObject::notValid);
        enemyAircrafts.removeIf(AbstractFlyingObject::notValid);
        props.removeIf(AbstractFlyingObject::notValid);
        bossAlive = enemyAircrafts.stream().anyMatch(aircraft -> aircraft instanceof BossEnemy);
        if (hadBossAlive && !bossAlive) {
            // Boss 被击败后由 View 切回普通 BGM。
            emit(GameEvent.BOSS_DEFEATED);
            achievementManager.unlock(Achievement.FIRST_BOSS_DOWN);
        }
    }

    /**
     * @brief 检查英雄机是否阵亡，阵亡时结算一次。
     * <p>
     * {@code gameOverNotified} 保证只有第一次调用会写成绩、发回调：英雄机血量
     * 归零后会停留在 0，如果不加这个标记，之后每一帧都会重复写一条记录。
     * <p>
     * 写库放在发回调之前，界面切到排行榜时立刻就能查到这条成绩。
     */
    private void checkResultAction() {
        if (heroAircraft.getHp() > 0 || gameOverNotified) {
            return;
        }
        gameOverNotified = true;
        running = false;
        emit(GameEvent.GAME_OVER);
        String achievementSummary = achievementManager.summary();
        scoreRecordDao.add(buildScoreRecord(score));
        if (gameOverListener != null) {
            gameOverListener.onGameOver(difficulty, score, achievementSummary);
        }
    }

    /**
     * @brief 记录一个需要 View 出声的事件。
     *
     * @param event 本帧发生的事件
     */
    private void emit(GameEvent event) {
        pendingEvents.add(event);
    }

    /**
     * @brief 取走上一帧产生的事件并清空队列。
     * <p>
     * 由 View 在每帧 {@code tick()} 之后立刻调用。返回空列表时表示这一帧没有声音。
     * 只在推进 {@code tick()} 的线程里调用，不涉及并发。
     * <p>
     * 先复制再清空，而不是直接返回内部列表：调用方遍历期间，下一次
     * {@code tick()} 可能继续往同一个列表里加事件，直接返回会让遍历看到
     * 不该出现的新元素。
     *
     * @return 本帧事件的快照，没有事件时返回不可变空表
     */
    public final List<GameEvent> drainEvents() {
        if (pendingEvents.isEmpty()) {
            return Collections.emptyList();
        }
        List<GameEvent> drained = new ArrayList<>(pendingEvents);
        pendingEvents.clear();
        return drained;
    }

    /**
     * @brief 用默认玩家名生成一条成绩记录，供不关心名字的调用方使用。
     *
     * @param score 得分
     * @return 时间为当前时刻的记录
     */
    static ScoreRecord buildDefaultScoreRecord(int score) {
        return ScoreRecord.ofNow(DEFAULT_PLAYER_NAME, score);
    }

    /**
     * @brief 注入玩家名。
     * <p>
     * 空值回落到默认名，保证记录不会出现空名字。名字在创建对局时由
     * {@code GameFactory} 调用设置，先 {@code trim()} 再去掉空串，
     * 避免“全是空格”的名字进榜。
     *
     * @param playerName 玩家名，可以为 {@code null}
     */
    public final void setPlayerName(String playerName) {
        if (playerName == null || playerName.trim().isEmpty()) {
            this.playerName = DEFAULT_PLAYER_NAME;
            return;
        }
        this.playerName = playerName.trim();
    }

    /**
     * @brief 用本局的玩家名生成成绩记录。
     * <p>
     * 与静态的 {@link #buildDefaultScoreRecord(int)} 区分开：那个固定用默认名，
     * 这个用注入的名字。
     *
     * @param score 得分
     * @return 时间为当前时刻的记录
     */
    private ScoreRecord buildScoreRecord(int score) {
        return ScoreRecord.ofNow(playerName, score);
    }

    /**
     * @brief 把难度字符串规范化成小写、去空白的形式。
     *
     * @param rawDifficulty 原始难度，可以为 {@code null}
     * @return 规范化后的难度，空值回落到 normal
     */
    private String normalizeDifficulty(String rawDifficulty) {
        if (rawDifficulty == null || rawDifficulty.trim().isEmpty()) {
            return DEFAULT_DIFFICULTY;
        }
        return rawDifficulty.trim().toLowerCase();
    }

    /**
     * @brief 随机选位置并创建一架敌机，必要时强制普通敌机。
     * <p>
     * 出生点横向在“世界宽减去普通敌机图片宽”的范围内随机，纵向只占世界高度的
     * 前 5%，这样刚出生的敌机不会被玩家立刻看到从屏幕外冒出来。
     * <p>
     * {@code forceMob} 用于“一轮刷两架”时的第二架：第一架已经是精英，
     * 第二架就强制普通，避免同屏精英过多。
     * <p>
     * 创建后先按难度放大属性，再检查同屏上限。检查放在放大之后，
     * 是因为候选对象本身已经具备最终属性，判定逻辑只关心类型与数量。
     *
     * @param forceMob 是否强制生成普通敌机
     * @return 新敌机；超出同屏上限时返回 {@code null}
     */
    private AbstractAircraft createEnemyAircraft(boolean forceMob) {
        int locationX = (int) (random.nextDouble() * (World.WIDTH - ImageManager.MOB_ENEMY_IMAGE.getWidth()));
        int locationY = (int) (random.nextDouble() * World.HEIGHT * 0.05);
        EnemyFactory enemyFactory = forceMob ? mobEnemyFactory : chooseEnemyFactory();
        AbstractAircraft candidate = enemyFactory.createEnemy(locationX, locationY);
        randomizeHorizontalDrift(candidate);
        scaleEnemyForDifficulty(candidate);
        // 如果该轮随机到的敌机会突破共存上限，就直接跳过这次生成以降低屏幕压力。
        return canSpawnEnemyInCurrentDifficulty(candidate) ? candidate : null;
    }

    /**
     * @brief 判断候选敌机能否加入给定列表，使用基类的固定上限。
     * <p>
     * 这个静态版本给单元测试与通用校验使用，不读难度子类覆盖的上限。
     * 判定顺序是：先看总数，再看同类数量，最后看精英合计数量。
     *
     * @param currentEnemies 当前敌机列表
     * @param candidate      候选敌机，可以为 {@code null}
     * @return {@code true} 表示可以生成
     */
    static boolean canSpawnEnemy(List<AbstractAircraft> currentEnemies, AbstractAircraft candidate) {
        if (candidate == null) {
            return false;
        }

        long aliveEnemyCount = countActiveEnemies(currentEnemies);
        if (aliveEnemyCount >= DEFAULT_MAX_ENEMY_COUNT) {
            return false;
        }
        if (candidate instanceof EliteEnemy) {
            return countActiveEnemiesOfType(currentEnemies, EliteEnemy.class) < DEFAULT_MAX_ELITE_ENEMY_COUNT
                    && countActiveEliteEnemies(currentEnemies) < DEFAULT_MAX_TOTAL_ELITE_COUNT;
        }
        if (candidate instanceof ElitePlusEnemy) {
            return countActiveEnemiesOfType(currentEnemies, ElitePlusEnemy.class) < DEFAULT_MAX_ELITE_PLUS_ENEMY_COUNT
                    && countActiveEliteEnemies(currentEnemies) < DEFAULT_MAX_TOTAL_ELITE_COUNT;
        }
        if (candidate instanceof EliteProEnemy) {
            return countActiveEnemiesOfType(currentEnemies, EliteProEnemy.class) < DEFAULT_MAX_ELITE_PRO_ENEMY_COUNT
                    && countActiveEliteEnemies(currentEnemies) < DEFAULT_MAX_TOTAL_ELITE_COUNT;
        }
        if (candidate instanceof BossEnemy) {
            return countActiveEnemiesOfType(currentEnemies, BossEnemy.class) < DEFAULT_MAX_BOSS_COUNT;
        }
        return true;
    }

    /**
     * @brief 判断候选敌机能否加入当前对局，使用难度子类覆盖的上限。
     * <p>
     * 与 {@link #canSpawnEnemy} 的结构完全一致，区别只在数量上限来自
     * {@code maxEnemyCount()} 这类可覆盖的钩子。两个方法并存是为了让
     * 静态校验不依赖对局实例。
     *
     * @param candidate 候选敌机，可以为 {@code null}
     * @return {@code true} 表示可以生成
     */
    private boolean canSpawnEnemyInCurrentDifficulty(AbstractAircraft candidate) {
        if (candidate == null) {
            return false;
        }

        long aliveEnemyCount = countActiveEnemies(enemyAircrafts);
        if (aliveEnemyCount >= maxEnemyCount()) {
            return false;
        }
        if (candidate instanceof EliteEnemy) {
            return countActiveEnemiesOfType(enemyAircrafts, EliteEnemy.class) < maxEliteEnemyCount()
                    && countActiveEliteEnemies(enemyAircrafts) < maxTotalEliteCount();
        }
        if (candidate instanceof ElitePlusEnemy) {
            return countActiveEnemiesOfType(enemyAircrafts, ElitePlusEnemy.class) < maxElitePlusEnemyCount()
                    && countActiveEliteEnemies(enemyAircrafts) < maxTotalEliteCount();
        }
        if (candidate instanceof EliteProEnemy) {
            return countActiveEnemiesOfType(enemyAircrafts, EliteProEnemy.class) < maxEliteProEnemyCount()
                    && countActiveEliteEnemies(enemyAircrafts) < maxTotalEliteCount();
        }
        if (candidate instanceof BossEnemy) {
            return countActiveEnemiesOfType(enemyAircrafts, BossEnemy.class) < maxBossCount();
        }
        return true;
    }

    /**
     * @brief 子弹互消的不带敌机列表版本，仅供测试调用。
     *
     * @param heroBullets  英雄机子弹
     * @param enemyBullets 敌机子弹
     * @return {@code true} 表示至少发生一次抵消
     */
    static boolean resolveBulletCollisions(List<BaseBullet> heroBullets, List<BaseBullet> enemyBullets) {
        return resolveBulletCollisions(heroBullets, enemyBullets, null);
    }

    /**
     * @brief 让双方子弹互相抵消。
     * <p>
     * 双层循环，外层是英雄子弹、内层是敌弹；一旦抵消就 {@code break} 跳出内层，
     * 因为这一发英雄子弹已经消失，继续和别的敌弹比较没有意义。
     * <p>
     * 有一条特殊规则：被冰冻停住的敌弹，如果正压在某个敌机身上，就不参与抵消。
     * 否则冰冻弹会停在敌机身上，被英雄子弹打掉，等于免费帮玩家拆弹。
     *
     * @param heroBullets  英雄机子弹
     * @param enemyBullets 敌机子弹
     * @param enemies      当前敌机列表，用于判断冰冻弹是否压在敌机上，可以为 {@code null}
     * @return {@code true} 表示至少发生一次抵消
     */
    static boolean resolveBulletCollisions(List<BaseBullet> heroBullets, List<BaseBullet> enemyBullets,
            List<? extends AbstractAircraft> enemies) {
        boolean collisionHappened = false;
        for (BaseBullet heroBullet : heroBullets) {
            if (heroBullet == null || heroBullet.notValid()) {
                continue;
            }
            for (BaseBullet enemyBullet : enemyBullets) {
                if (enemyBullet == null || enemyBullet.notValid()) {
                    continue;
                }
                if (enemyBullet.isFrozenBySupply() && overlapsActiveEnemy(enemyBullet, enemies)) {
                    continue;
                }
                if (heroBullet.crash(enemyBullet) || enemyBullet.crash(heroBullet)) {
                    heroBullet.vanish();
                    enemyBullet.vanish();
                    collisionHappened = true;
                    break;
                }
            }
        }
        return collisionHappened;
    }

    /**
     * @brief 判断一颗子弹是否正压在某个存活敌机上。
     *
     * @param bullet  待检查的子弹
     * @param enemies 当前敌机列表，可以为 {@code null}
     * @return {@code true} 表示与至少一架存活敌机重叠
     */
    private static boolean overlapsActiveEnemy(BaseBullet bullet, List<? extends AbstractAircraft> enemies) {
        if (enemies == null || enemies.isEmpty()) {
            return false;
        }
        for (AbstractAircraft enemy : enemies) {
            if (enemy != null && !enemy.notValid() && (enemy.crash(bullet) || bullet.crash(enemy))) {
                return true;
            }
        }
        return false;
    }

    /**
     * @brief 让一组敌机与子弹承受一次炸弹效果。
     * <p>
     * 先建主题、再注册还活着的对象、最后触发。注册时跳过已失效对象，
     * 避免给本帧已经被击毁的目标重复加分。
     *
     * @param enemies 敌机列表
     * @param bullets 敌弹列表
     * @return 本次炸弹的得分上下文
     */
    static BombEffectContext triggerBombEffectForObservers(List<? extends AbstractAircraft> enemies,
            List<? extends BaseBullet> bullets) {
        BombSubject subject = new BombSubject();
        registerActiveObservers(subject, enemies, bullets);
        return subject.trigger();
    }

    /**
     * @brief 让一组敌机与子弹承受一次冰冻效果。
     * <p>
     * 与炸弹不同，这里先创建上下文再交给主题：上下文要统计受影响目标数，
     * 触发结束后调用方还要读它来解锁成就。
     *
     * @param enemies 敌机列表
     * @param bullets 敌弹列表
     * @return 本次冰冻的效果上下文
     */
    static FreezeEffectContext triggerFreezeEffectForObservers(List<? extends AbstractAircraft> enemies,
            List<? extends BaseBullet> bullets) {
        FreezeEffectContext context = new FreezeEffectContext();
        FreezeSubject subject = new FreezeSubject(context);
        registerActiveObservers(subject, enemies, bullets);
        return subject.trigger();
    }

    /**
     * @brief 把还活着的敌机与子弹注册成观察者。
     *
     * @param subject 道具效果主题
     * @param enemies 敌机列表
     * @param bullets 子弹列表
     */
    private static void registerActiveObservers(edu.hitsz.prop.PropSubject subject,
            List<? extends AbstractAircraft> enemies,
            List<? extends BaseBullet> bullets) {
        for (AbstractAircraft enemy : enemies) {
            if (enemy != null && !enemy.notValid()) {
                subject.addObserver(enemy);
            }
        }
        for (BaseBullet bullet : bullets) {
            if (bullet != null && !bullet.notValid()) {
                subject.addObserver(bullet);
            }
        }
    }

    /**
     * @brief 判断一架敌机是否属于三种精英之一。
     *
     * @param enemy 待判断的敌机
     * @return {@code true} 表示基础、强化或王牌精英
     */
    private static boolean isEliteEnemy(AbstractAircraft enemy) {
        return enemy instanceof EliteEnemy || enemy instanceof ElitePlusEnemy || enemy instanceof EliteProEnemy;
    }

    /**
     * @brief 统计列表中还活着的敌机数量。
     * <p>
     * 用流式写法：先过滤 {@code null}（列表偶尔会有空位），再过滤已失效对象。
     *
     * @param currentEnemies 敌机列表
     * @return 存活数量
     */
    private static long countActiveEnemies(List<AbstractAircraft> currentEnemies) {
        return currentEnemies.stream().filter(Objects::nonNull).filter(enemy -> !enemy.notValid()).count();
    }

    /**
     * @brief 统计列表中还活着的精英敌机总数。
     *
     * @param currentEnemies 敌机列表
     * @return 存活精英数量
     */
    private static long countActiveEliteEnemies(List<AbstractAircraft> currentEnemies) {
        return currentEnemies.stream()
                .filter(Objects::nonNull)
                .filter(enemy -> !enemy.notValid())
                .filter(enemy -> enemy instanceof EliteEnemy
                        || enemy instanceof ElitePlusEnemy
                        || enemy instanceof EliteProEnemy)
                .count();
    }

    /**
     * @brief 统计列表中指定类型的存活敌机数量。
     * <p>
     * {@code enemyType::isInstance} 是方法引用形式，等价于
     * {@code enemy -> enemyType.isInstance(enemy)}，用它可以把类型参数直接
     * 传进流式过滤，不必为每种敌机写一个统计方法。
     *
     * @param currentEnemies 敌机列表
     * @param enemyType      要统计的类
     * @return 存活数量
     */
    private static long countActiveEnemiesOfType(List<AbstractAircraft> currentEnemies,
            Class<? extends AbstractAircraft> enemyType) {
        return currentEnemies.stream()
                .filter(Objects::nonNull)
                .filter(enemy -> !enemy.notValid())
                .filter(enemyType::isInstance)
                .count();
    }

    /**
     * @brief 用本局随机源决定敌机的横向漂移方向。
     * <p>
     * 原先漂移方向在 {@code BossEnemy} / {@code ElitePlusEnemy} / {@code EliteProEnemy}
     * 的静态工厂里用 {@code Math.random()} 决定。这种写法无法被固定种子控制，
     * 特殊挑战里「同一个种子所有人看到同样的敌机」就会失效。现在改为创建后
     * 由 {@code Game} 用本局随机源覆盖；不改变常规对局的分布（仍是等概率左右）。
     * <p>
     * 只处理这三类会漂移的敌机：普通敌机与基础精英的横向速度为 0。
     *
     * @param aircraft 刚创建的敌机，可以为 {@code null}
     */
    private void randomizeHorizontalDrift(AbstractAircraft aircraft) {
        if (aircraft == null || aircraft instanceof MobEnemy || aircraft instanceof EliteEnemy) {
            return;
        }
        int magnitude = Math.abs(aircraft.getSpeedX());
        if (magnitude == 0) {
            return;
        }
        int direction = random.nextBoolean() ? 1 : -1;
        aircraft.setSpeed(direction * magnitude, aircraft.getSpeedY());
    }

    /**
     * @brief 存入档案：固定随机种子并立即复位随机源。
     * <p>
     * 必须在 {@link #start()} 之前调用，否则前面几帧已经消耗掉随机序列，
     * 不同玩家会因为操作时机不同而拿到不同结果。
     * <p>
     * 种子的作用是让「同一局」可复现：调用方只要传同一个 {@code seed}，
     * 且在该局开始前没有别的代码消耗 {@link #random}，敌机序列就完全一致。
     *
     * @param fixedSeed 固定种子
     */
    public final void setSeed(long fixedSeed) {
        seed = fixedSeed;
        random.setSeed(fixedSeed);
    }

    /**
     * @brief 设置补给掉率系数。
     * <p>
     * 特殊挑战用它把补给调得比普通难度更慷慨或更吝啬；1.0 表示与常规一致。
     * 值会被夹到 {@code [0.1, 3.0]}，防止系数为 0 时整局没有补给、
     * 或过大时变成纯靠道具通关。
     *
     * @param multiplier 系数
     */
    public final void setSupplyDropMultiplier(double multiplier) {
        supplyDropMultiplier = Math.max(0.1, Math.min(3.0, multiplier));
    }

    /**
     * @brief 本局使用的随机种子。
     *
     * @return 固定种子；常规对局返回 {@code null}
     */
    public final Long getSeed() {
        return seed;
    }

    /**
     * @brief 按概率区间选一个敌机工厂。
     * <p>
     * 取一个 {@code [0,1)} 的随机数，依次与累计概率比较：小于普通敌机概率就
     * 返回普通工厂；小于“普通 + 基础精英”就返回基础精英工厂；依此类推。
     * 最后剩下的区间全归王牌精英，因此三档概率之和不必等于 1——不足 1 的部分
     * 自动变成王牌精英的概率。
     *
     * @return 选中的工厂
     */
    private EnemyFactory chooseEnemyFactory() {
        double roll = random.nextDouble();
        // 概率分段只控制敌机类型，具体属性由各自工厂和类默认值决定。
        if (roll < mobEnemyProbability()) {
            return mobEnemyFactory;
        }
        if (roll < mobEnemyProbability() + eliteEnemyProbability()) {
            return eliteEnemyFactory;
        }
        if (roll < mobEnemyProbability() + eliteEnemyProbability() + elitePlusEnemyProbability()) {
            return elitePlusEnemyFactory;
        }
        return eliteProEnemyFactory;
    }

    /**
     * @brief 分数达到阈值且场上没有 Boss 时，生成一只 Boss。
     * <p>
     * 三个前置条件分别对应三种情况：本难度禁止 Boss（简单难度）、已经有一只
     * 在场、分数还没到。任一成立就返回。
     * <p>
     * 生成后把 {@code nextBossScore} 加上一个阈值而不是设为当前分数，
     * 这样一次跨越高分只会刷一只 Boss，不会连刷。位置固定在顶部中央，
     * y 取图片半高，保证整个机身可见。
     */
    private void createBossWhenNeeded() {
        if (!canCreateBoss() || bossAlive || score < nextBossScore) {
            return;
        }
        // 使用 nextBossScore 逐段推进，避免一次高分跨越后重复刷出多个 Boss。
        int locationX = World.WIDTH / 2;
        int locationY = ImageManager.BOSS_ENEMY_IMAGE.getHeight() / 2;
        AbstractAircraft bossEnemy = createBossEnemy(locationX, locationY);
        randomizeHorizontalDrift(bossEnemy);
        if (!canSpawnEnemyInCurrentDifficulty(bossEnemy)) {
            return;
        }
        enemyAircrafts.add(bossEnemy);
        bossAlive = true;
        emit(GameEvent.BOSS_APPEARED);
        nextBossScore += bossScoreThreshold();
    }

    /**
     * @brief 敌机被击毁后决定是否掉落补给。
     * <p>
     * Boss 走固定掉落：按数量在水平方向均匀铺开，纵向交替错位，避免几件补给
     * 叠在一起分不出来。坐标夹在世界内，防止 Boss 贴边时补给掉到屏幕外。
     * <p>
     * 普通敌机走概率掉落，并且有一条规定：场上已有补给时不再掉。
     * 这条规定限制了同时存在的补给数量，玩家不会因为攒了一堆补给而无法判断。
     * 掉落池按敌机类型选择：王牌精英用完整池，强化精英用五种，基础精英用四种。
     *
     * @param enemyAircraft 刚被击毁的敌机
     */
    private void createSupplyAfterEnemyCrash(AbstractAircraft enemyAircraft) {
        int locationX = enemyAircraft.getLocationX();
        int locationY = enemyAircraft.getLocationY();
        if (enemyAircraft instanceof BossEnemy) {
            // Boss 固定掉落多个高级补给，和普通敌机的概率掉落逻辑区分开。
            int dropCount = bossSupplyDropCount();
            for (int i = 0; i < dropCount; i++) {
                // 以中点为对称轴铺开：4 件时偏移为 -54、-18、+18、+54。
                int offsetX = (int) Math.round((i - (dropCount - 1) / 2.0) * 36);
                int offsetY = (i % 2 == 0) ? 0 : 32;
                int propX = Math.max(20, Math.min(World.WIDTH - 20, locationX + offsetX));
                int propY = Math.max(20, Math.min(World.HEIGHT - 20, locationY + offsetY));
                props.add(PropFactory.createRandomForAce(propX, propY));
            }
            return;
        }
        if (!props.isEmpty()) {
            return;
        }
        if (random.nextDouble() >= supplyDropProbability() * supplyDropMultiplier) {
            return;
        }
        if (enemyAircraft instanceof EliteProEnemy) {
            props.add(PropFactory.createRandomForAce(locationX, locationY));
        } else if (enemyAircraft instanceof ElitePlusEnemy) {
            props.add(PropFactory.createRandomForElite(locationX, locationY));
        } else if (enemyAircraft instanceof EliteEnemy) {
            props.add(PropFactory.createRandomForBasicElite(locationX, locationY));
        }
    }

    /**
     * @brief 按当前难度倍率放大敌机的速度与血量。
     * <p>
     * Boss 跳过：它的血量已经由 {@code HardGame} 单独叠加，再乘一次成长倍率
     * 会让后期 Boss 血量失控。
     *
     * @param candidate 刚创建的敌机，可以为 {@code null}
     */
    private void scaleEnemyForDifficulty(AbstractAircraft candidate) {
        if (candidate == null || candidate instanceof BossEnemy) {
            return;
        }
        candidate.multiplySpeed(enemySpeedMultiplier);
        candidate.increaseMaxHp(enemyHpMultiplier);
    }

    /**
     * @brief 每帧累加进度计数，满一个周期触发一次难度成长。
     * <p>
     * 开发者模式会在成长之后把 {@code heroShootCycle} 重新钉回 2.5 帧，
     * 因为困难难度的成长会持续下调射速，而开发者模式要求固定 0.1 秒。
     */
    private void updateDifficultyProgression() {
        difficultyProgressCounter++;
        if (difficultyProgressCounter >= difficultyProgressCycle()) {
            difficultyProgressCounter = 0;
            applyDifficultyProgression();
            // HardGame 的成长会继续下调 heroShootCycle（最低 8 帧），
            // 开发者模式要求固定 0.1 秒，所以每次成长后都钉回去。
            if (developerMode) {
                heroShootCycle = DEVELOPER_HERO_SHOOT_CYCLE;
            }
        }
    }

    // ***********************
    // 难度钩子：子类覆盖这些方法来定义一档难度
    // ***********************

    /**
     * @brief 初始敌机生成周期。
     * @return 帧数
     */
    protected double initialEnemySpawnCycle() {
        return 20;
    }

    /**
     * @brief 初始英雄机射击周期。
     * @return 帧数
     */
    protected double initialHeroShootCycle() {
        return 14;
    }

    /**
     * @brief 初始敌机射击周期。
     * @return 帧数
     */
    protected double initialEnemyShootCycle() {
        return 28;
    }

    /**
     * @brief 同屏敌机总数上限。
     * @return 数量
     */
    protected int maxEnemyCount() {
        return DEFAULT_MAX_ENEMY_COUNT;
    }

    /**
     * @brief 基础精英同屏上限。
     * @return 数量
     */
    protected int maxEliteEnemyCount() {
        return DEFAULT_MAX_ELITE_ENEMY_COUNT;
    }

    /**
     * @brief 强化精英同屏上限。
     * @return 数量
     */
    protected int maxElitePlusEnemyCount() {
        return DEFAULT_MAX_ELITE_PLUS_ENEMY_COUNT;
    }

    /**
     * @brief 王牌精英同屏上限。
     * @return 数量
     */
    protected int maxEliteProEnemyCount() {
        return DEFAULT_MAX_ELITE_PRO_ENEMY_COUNT;
    }

    /**
     * @brief 三种精英合计的同屏上限。
     * @return 数量
     */
    protected int maxTotalEliteCount() {
        return DEFAULT_MAX_TOTAL_ELITE_COUNT;
    }

    /**
     * @brief Boss 同屏上限。
     * @return 数量
     */
    protected int maxBossCount() {
        return DEFAULT_MAX_BOSS_COUNT;
    }

    /**
     * @brief 普通敌机概率。
     * @return 0 到 1 之间
     */
    protected double mobEnemyProbability() {
        return MOB_ENEMY_PROBABILITY;
    }

    /**
     * @brief 基础精英概率。
     * @return 0 到 1 之间
     */
    protected double eliteEnemyProbability() {
        return ELITE_ENEMY_PROBABILITY;
    }

    /**
     * @brief 强化精英概率。
     * @return 0 到 1 之间
     */
    protected double elitePlusEnemyProbability() {
        return ELITE_PLUS_ENEMY_PROBABILITY;
    }

    /**
     * @brief Boss 触发分数的间隔。
     * @return 分数
     */
    protected int bossScoreThreshold() {
        return BOSS_SCORE_THRESHOLD;
    }

    /**
     * @brief 敌机掉落补给的概率。
     * @return 0 到 1 之间
     */
    protected double supplyDropProbability() {
        return SUPPLY_DROP_PROBABILITY;
    }

    /**
     * @brief Boss 被击毁时掉落的补给数量。
     * @return 数量
     */
    protected int bossSupplyDropCount() {
        return BOSS_SUPPLY_DROP_COUNT;
    }

    /**
     * @brief 本难度是否允许出现 Boss。
     * @return 默认允许，简单难度覆盖成 {@code false}
     */
    protected boolean canCreateBoss() {
        return true;
    }

    /**
     * @brief 创建一只 Boss，困难难度覆盖它来叠加血量。
     *
     * @param locationX 出生点 x 坐标
     * @param locationY 出生点 y 坐标
     * @return 新建的 Boss
     */
    protected AbstractAircraft createBossEnemy(int locationX, int locationY) {
        return BossEnemy.createDefault(locationX, locationY);
    }

    /**
     * @brief 两次难度成长之间相隔多少帧。
     * @return 帧数，默认 250 帧，约 10 秒
     */
    protected int difficultyProgressCycle() {
        return 250;
    }

    /**
     * @brief 难度成长的具体动作。
     * <p>
     * 基类为空，普通与困难难度覆盖它。留空而不是声明为抽象方法，
     * 是为了让测试里可以创建不改数值的最小对局。
     */
    protected void applyDifficultyProgression() {
    }

    /**
     * @brief 加分，并检查千分成就。
     *
     * @param value 本次得分
     */
    private void addScore(int value) {
        score += value;
        if (score >= 1000) {
            achievementManager.unlock(Achievement.SCORE_1000);
        }
    }

    /**
     * @brief 检查炸弹清场成就：一次炸弹拿到 30 分以上，即击毁至少三架敌机。
     *
     * @param scoreBonus 本次炸弹的得分
     */
    private void unlockBombSweep(int scoreBonus) {
        if (scoreBonus >= 30) {
            achievementManager.unlock(Achievement.BOMB_SWEEP);
        }
    }

    /**
     * @brief 检查冰冻控场成就：一次冰冻影响至少三个目标。
     *
     * @param affectedTargetCount 本次冰冻影响的目标数
     */
    private void unlockFreezeControl(int affectedTargetCount) {
        if (affectedTargetCount >= 3) {
            achievementManager.unlock(Achievement.FROST_CONTROL);
        }
    }

    // ***********************
    // 测试钩子：仅同包测试可见
    // ***********************

    /**
     * @brief 按给定分数模拟一次 Boss 生成，不做分数累计。
     *
     * @param score 模拟的当前分数
     * @return 新 Boss；本难度不允许或分数不足时返回 {@code null}
     */
    AbstractAircraft createBossForTest(int score) {
        if (!canCreateBoss() || score < bossScoreThreshold()) {
            return null;
        }
        return createBossEnemy(World.WIDTH / 2, ImageManager.BOSS_ENEMY_IMAGE.getHeight() / 2);
    }

    /**
     * @brief 测试钩子：直接触发一次难度成长。
     */
    void applyDifficultyProgressionForTest() {
        applyDifficultyProgression();
    }

    /**
     * @brief 测试钩子：读取当前敌机生成周期。
     * @return 帧数
     */
    double getEnemySpawnCycleForTest() {
        return enemySpawnCycle;
    }

    /**
     * @brief 测试钩子：读取当前英雄机射击周期。
     * @return 帧数
     */
    double getHeroShootCycleForTest() {
        return heroShootCycle;
    }

    /**
     * @brief 测试钩子：对指定敌机执行一次难度放大。
     *
     * @param aircraft 目标敌机
     */
    void scaleEnemyForTest(AbstractAircraft aircraft) {
        scaleEnemyForDifficulty(aircraft);
    }

    /**
     * @brief 测试钩子：读取当前补给掉率。
     * @return 概率
     */
    double getSupplyDropProbabilityForTest() {
        return supplyDropProbability();
    }

    /**
     * @brief 测试钩子：读取当前 Boss 掉落数量。
     * @return 数量
     */
    int getBossSupplyDropCountForTest() {
        return bossSupplyDropCount();
    }

    /**
     * @brief 测试钩子：读取成就管理器。
     * @return 本局成就管理器
     */
    AchievementManager getAchievementManagerForTest() {
        return achievementManager;
    }

    /**
     * @brief 测试钩子：直接加分。
     *
     * @param value 分数
     */
    void addScoreForTest(int value) {
        addScore(value);
    }

    /**
     * @brief 测试钩子：直接检查炸弹清场成就。
     *
     * @param scoreBonus 模拟的炸弹得分
     */
    void unlockBombSweepForTest(int scoreBonus) {
        unlockBombSweep(scoreBonus);
    }

    /**
     * @brief 测试钩子：直接检查冰冻控场成就。
     *
     * @param affectedTargetCount 模拟的受影响目标数
     */
    void unlockFreezeControlForTest(int affectedTargetCount) {
        unlockFreezeControl(affectedTargetCount);
    }

    /**
     * @brief 测试钩子：暴露敌机列表以便构造场景。
     * @return 内部敌机列表
     */
    List<AbstractAircraft> enemyAircraftsForTest() {
        return enemyAircrafts;
    }

    /**
     * @brief 测试钩子：暴露英雄机子弹列表。
     * @return 内部子弹列表
     */
    List<BaseBullet> heroBulletsForTest() {
        return heroBullets;
    }

    /**
     * @brief 测试钩子：暴露敌机子弹列表。
     * @return 内部子弹列表
     */
    List<BaseBullet> enemyBulletsForTest() {
        return enemyBullets;
    }

    /**
     * @brief 测试钩子：暴露补给列表。
     * @return 内部补给列表
     */
    List<AbstractProp> propsForTest() {
        return props;
    }

    /**
     * @brief 测试钩子：对指定敌机执行一次掉落判定。
     *
     * @param enemyAircraft 模拟被击毁的敌机
     */
    void createSupplyAfterEnemyCrashForTest(AbstractAircraft enemyAircraft) {
        createSupplyAfterEnemyCrash(enemyAircraft);
    }

    /**
     * @brief 测试钩子：直接执行一次碰撞检测。
     */
    void crashCheckForTest() {
        crashCheckAction();
    }
}
