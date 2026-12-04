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

/**
 * 游戏主循环与规则引擎。
 * <p>
 * 本类<b>不依赖任何 Android 或 UI 类型</b>，因此能在 JVM 单测里直接跑。
 * 一帧内发生的“要出声”的事情以 {@link GameEvent} 记录，由 View 取走后播放，
 * 本类不接触任何音频 API。
 * 一次 {@link #tick()} 推进一帧，节奏由调用方决定（{@code ui.BaseGame} 的绘制线程，
 * 或测试代码）；渲染与输入都在外部。
 * 这样<b>所有</b>游戏状态只在单一线程内变更，不存在并发读写集合的问题。
 *
 * @author hitsz
 */
public abstract class Game {

    /** 游戏结束回调。由引擎触发一次，界面层负责切到结算页。 */
    public interface GameOverListener {
        void onGameOver(String difficulty, int score, String achievementSummary);
    }

    private static final String DEFAULT_DIFFICULTY = "normal";
    private static final String DEFAULT_PLAYER_NAME = "Player";
    private static final int DEFAULT_MAX_ENEMY_COUNT = 7;
    private static final int DEFAULT_MAX_ELITE_ENEMY_COUNT = 1;
    private static final int DEFAULT_MAX_ELITE_PLUS_ENEMY_COUNT = 1;
    private static final int DEFAULT_MAX_ELITE_PRO_ENEMY_COUNT = 1;
    private static final int DEFAULT_MAX_TOTAL_ELITE_COUNT = 3;
    private static final int DEFAULT_MAX_BOSS_COUNT = 1;

    private static final double MOB_ENEMY_PROBABILITY = 0.40;
    private static final double ELITE_ENEMY_PROBABILITY = 0.25;
    private static final double ELITE_PLUS_ENEMY_PROBABILITY = 0.20;
    // 提高总掉落率，让玩家更频繁拿到补给，从资源侧进一步降低难度。
    private static final double SUPPLY_DROP_PROBABILITY = 0.30;
    private static final int BOSS_SCORE_THRESHOLD = 300;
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

    private final Sprite backgroundImage;
    private int backgroundOffset;

    private final HeroAircraft heroAircraft;
    private final List<AbstractAircraft> enemyAircrafts;
    private final List<BaseBullet> heroBullets;
    private final List<BaseBullet> enemyBullets;
    private final List<AbstractProp> props;

    // 敌机生成周期
    protected double enemySpawnCycle = 20;
    private int enemySpawnCounter = 0;

    // 英雄机和敌机射击周期
    protected double heroShootCycle = 14;
    protected double enemyShootCycle = 28;
    /**
     * 英雄机开火计数器。用 double 是为了支持 2.5 帧这种非整数周期：
     * 每次开火减去周期而不是归零，余数会累积，长期平均才准确。
     */
    private double heroShootCounter = 0;
    private int enemyShootCounter = 0;
    private int difficultyProgressCounter = 0;

    // 当前玩家分数
    private int score = 0;

    private final EnemyFactory mobEnemyFactory = new MobEnemyFactory();
    private final EnemyFactory eliteEnemyFactory = new EliteEnemyFactory();
    private final EnemyFactory elitePlusEnemyFactory = new ElitePlusEnemyFactory();
    private final EnemyFactory eliteProEnemyFactory = new EliteProEnemyFactory();

    private boolean bossAlive = false;
    private int nextBossScore;
    protected double enemySpeedMultiplier = 1.0;
    protected double enemyHpMultiplier = 1.0;

    private final String difficulty;
    private final ScoreRecordDao scoreRecordDao;
    private final GameOverListener gameOverListener;
    private final AchievementManager achievementManager;

    /**
     * 上一帧产生、尚未被 View 取走的事件。
     * <p>
     * 只在 {@link #tick()} 所在的线程里读写（View 的绘制线程或单测线程），不需要加锁。
     */
    private final List<GameEvent> pendingEvents = new ArrayList<>();

    private boolean running;
    private boolean paused;
    private boolean gameOverNotified;
    /** 开发者模式：由界面层通过工厂注入，Model 不读偏好。 */
    private boolean developerMode;

    /** 玩家名，由 GameFactory 在创建对局时注入；未注入时回落到默认名。 */
    private String playerName = DEFAULT_PLAYER_NAME;

    public Game() {
        this(DEFAULT_DIFFICULTY, null);
    }

    public Game(String difficulty) {
        this(difficulty, null);
    }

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
     * 启动背景音乐并标记为运行中。真正的推进由外部循环调用 {@link #tick()} 完成。
     */
    public final void start() {
        if (running) {
            return;
        }
        running = true;
    }

    /**
     * 停止接受 {@link #tick()} 并释放音频。多次调用安全。
     */
    public final void stop() {
        running = false;
    }

    public final boolean isRunning() {
        return running;
    }

    /**
     * 开启开发者模式：英雄机血量拉满到 {@link #DEVELOPER_HERO_HP}，射击周期 0.1 秒。
     * <p>
     * 由 {@link GameFactory} 在对局创建后调用。模式值来自界面层读到的偏好——
     * 本类不 import Android，不能自己读 SharedPreferences。
     */
    public final void enableDeveloperMode() {
        developerMode = true;
        heroAircraft.applyDeveloperMode(DEVELOPER_HERO_HP);
        heroShootCycle = DEVELOPER_HERO_SHOOT_CYCLE;
        heroShootCounter = 0;
    }

    public final boolean isDeveloperMode() {
        return developerMode;
    }

    /**
     * 暂停推进：只挡住 {@link #tick()}，不改 {@code running}，也不碰音频。
     * <p>
     * 为什么不复用 {@link #stop()}：stop 会掐掉 BGM，恢复时又会一律重播普通 BGM
     * （Boss 战暂停一次就回不去了）；而且页面生命周期里的
     * {@code if (!isRunning()) start()} 会把暂停误判成"没在跑"，切后台回来自动解除暂停。
     */
    public final void pause() {
        paused = true;
    }

    /** 恢复推进。多次调用安全。 */
    public final void resume() {
        paused = false;
    }

    public final boolean isPaused() {
        return paused;
    }

    /**
     * 推进一帧：生成敌机、射击、移动、碰撞、难度成长、清理与结束判定。
     * 游戏结束或未启动时为空操作，保证外部循环不需要额外判空。
     */
    public final void tick() {
        if (!running || paused || gameOverNotified) {
            return;
        }

        enemySpawnCounter++;
        if (enemySpawnCounter >= enemySpawnCycle) {
            enemySpawnCounter = 0;
            boolean spawnedElite = false;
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

        // 飞机发射子弹
        shootAction();
        // 子弹移动
        bulletsMoveAction();
        // 飞机移动
        aircraftsMoveAction();
        // 撞击检测
        crashCheckAction();
        updateDifficultyProgression();
        // 后处理
        postProcessAction();
        // 背景滚动。周期按图块高度算而不是世界高度：两者不相等时（长屏手机），
        // 用 World.HEIGHT 取模会让滚动到末尾时背景位置突跳一圈。
        backgroundOffset = (backgroundOffset + 1) % World.BACKGROUND_TILE_HEIGHT;
        // 游戏结束检查
        checkResultAction();
    }

    // ***********************
    // 渲染层读取的状态
    // ***********************

    public HeroAircraft getHeroAircraft() {
        return heroAircraft;
    }

    public List<AbstractAircraft> getEnemyAircrafts() {
        return Collections.unmodifiableList(enemyAircrafts);
    }

    public List<BaseBullet> getHeroBullets() {
        return Collections.unmodifiableList(heroBullets);
    }

    public List<BaseBullet> getEnemyBullets() {
        return Collections.unmodifiableList(enemyBullets);
    }

    public List<AbstractProp> getProps() {
        return Collections.unmodifiableList(props);
    }

    public Sprite getBackgroundImage() {
        return backgroundImage;
    }

    /** 背景图纵向偏移，渲染层据此画上下两张拼接的滚动背景。 */
    public int getBackgroundOffset() {
        return backgroundOffset;
    }

    public int getScore() {
        return score;
    }

    public String getDifficulty() {
        return difficulty;
    }

    public AchievementManager getAchievementManager() {
        return achievementManager;
    }

    /**
     * 触摸/鼠标拖动：把英雄机直接放到世界坐标 (x, y)，超出世界范围时忽略。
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

    private void bulletsMoveAction() {
        for (BaseBullet bullet : heroBullets) {
            bullet.forward();
        }
        for (BaseBullet bullet : enemyBullets) {
            bullet.forward();
        }
    }

    private void aircraftsMoveAction() {
        for (AbstractAircraft enemyAircraft : enemyAircrafts) {
            enemyAircraft.forward();
        }
        for (AbstractProp prop : props) {
            prop.forward();
        }
    }

    /**
     * 碰撞检测：
     * 1. 敌机攻击英雄
     * 2. 英雄攻击/撞击敌机
     * 3. 英雄获得补给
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
                    // 已被其他子弹击毁的敌机，不再检测
                    // 避免多个子弹重复击毁同一敌机的判定
                    continue;
                }

                if (enemyAircraft.crash(bullet)) {
                    emit(GameEvent.BULLET_HIT);
                    enemyAircraft.decreaseHp(bullet.getPower());
                    bullet.vanish();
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
     * 后处理：
     * 1. 删除无效的子弹
     * 2. 删除无效的敌机
     * 3. 删除无效的道具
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
     * 检查英雄机是否阵亡；阵亡时只结算一次。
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

    /** 记录一个需要 View 出声的事件。 */
    private void emit(GameEvent event) {
        pendingEvents.add(event);
    }

    /**
     * 取走上一帧产生的事件并清空队列。
     * <p>
     * 由 View 在每帧 {@code tick()} 之后立刻调用。返回空列表时表示这一帧没有声音。
     * 只在推进 {@code tick()} 的线程里调用，不涉及并发。
     */
    public final List<GameEvent> drainEvents() {
        if (pendingEvents.isEmpty()) {
            return Collections.emptyList();
        }
        List<GameEvent> drained = new ArrayList<>(pendingEvents);
        pendingEvents.clear();
        return drained;
    }

    static ScoreRecord buildDefaultScoreRecord(int score) {
        return ScoreRecord.ofNow(DEFAULT_PLAYER_NAME, score);
    }

    /**
     * 注入玩家名。空值回落到默认名，保证记录不会出现空名字。
     * 名字在创建对局时由 {@code GameFactory} 调用设置。
     */
    public final void setPlayerName(String playerName) {
        if (playerName == null || playerName.trim().isEmpty()) {
            this.playerName = DEFAULT_PLAYER_NAME;
            return;
        }
        this.playerName = playerName.trim();
    }

    /** 用本局的玩家名生成成绩记录。与静态的 {@link #buildDefaultScoreRecord(int)} 区分开。 */
    private ScoreRecord buildScoreRecord(int score) {
        return ScoreRecord.ofNow(playerName, score);
    }

    private String normalizeDifficulty(String rawDifficulty) {
        if (rawDifficulty == null || rawDifficulty.trim().isEmpty()) {
            return DEFAULT_DIFFICULTY;
        }
        return rawDifficulty.trim().toLowerCase();
    }

    private AbstractAircraft createEnemyAircraft(boolean forceMob) {
        int locationX = (int) (Math.random() * (World.WIDTH - ImageManager.MOB_ENEMY_IMAGE.getWidth()));
        int locationY = (int) (Math.random() * World.HEIGHT * 0.05);
        EnemyFactory enemyFactory = forceMob ? mobEnemyFactory : chooseEnemyFactory();
        AbstractAircraft candidate = enemyFactory.createEnemy(locationX, locationY);
        scaleEnemyForDifficulty(candidate);
        // 如果该轮随机到的敌机会突破共存上限，就直接跳过这次生成以降低屏幕压力。
        return canSpawnEnemyInCurrentDifficulty(candidate) ? candidate : null;
    }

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

    static boolean resolveBulletCollisions(List<BaseBullet> heroBullets, List<BaseBullet> enemyBullets) {
        return resolveBulletCollisions(heroBullets, enemyBullets, null);
    }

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

    static BombEffectContext triggerBombEffectForObservers(List<? extends AbstractAircraft> enemies,
            List<? extends BaseBullet> bullets) {
        BombSubject subject = new BombSubject();
        registerActiveObservers(subject, enemies, bullets);
        return subject.trigger();
    }

    static FreezeEffectContext triggerFreezeEffectForObservers(List<? extends AbstractAircraft> enemies,
            List<? extends BaseBullet> bullets) {
        FreezeEffectContext context = new FreezeEffectContext();
        FreezeSubject subject = new FreezeSubject(context);
        registerActiveObservers(subject, enemies, bullets);
        return subject.trigger();
    }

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

    private static boolean isEliteEnemy(AbstractAircraft enemy) {
        return enemy instanceof EliteEnemy || enemy instanceof ElitePlusEnemy || enemy instanceof EliteProEnemy;
    }

    private static long countActiveEnemies(List<AbstractAircraft> currentEnemies) {
        return currentEnemies.stream().filter(Objects::nonNull).filter(enemy -> !enemy.notValid()).count();
    }

    private static long countActiveEliteEnemies(List<AbstractAircraft> currentEnemies) {
        return currentEnemies.stream()
                .filter(Objects::nonNull)
                .filter(enemy -> !enemy.notValid())
                .filter(enemy -> enemy instanceof EliteEnemy
                        || enemy instanceof ElitePlusEnemy
                        || enemy instanceof EliteProEnemy)
                .count();
    }

    private static long countActiveEnemiesOfType(List<AbstractAircraft> currentEnemies,
            Class<? extends AbstractAircraft> enemyType) {
        return currentEnemies.stream()
                .filter(Objects::nonNull)
                .filter(enemy -> !enemy.notValid())
                .filter(enemyType::isInstance)
                .count();
    }

    private EnemyFactory chooseEnemyFactory() {
        double random = Math.random();
        // 概率分段只控制敌机类型，具体属性由各自工厂和类默认值决定。
        if (random < mobEnemyProbability()) {
            return mobEnemyFactory;
        }
        if (random < mobEnemyProbability() + eliteEnemyProbability()) {
            return eliteEnemyFactory;
        }
        if (random < mobEnemyProbability() + eliteEnemyProbability() + elitePlusEnemyProbability()) {
            return elitePlusEnemyFactory;
        }
        return eliteProEnemyFactory;
    }

    private void createBossWhenNeeded() {
        if (!canCreateBoss() || bossAlive || score < nextBossScore) {
            return;
        }
        // 使用 nextBossScore 逐段推进，避免一次高分跨越后重复刷出多个 Boss。
        int locationX = World.WIDTH / 2;
        int locationY = ImageManager.BOSS_ENEMY_IMAGE.getHeight() / 2;
        AbstractAircraft bossEnemy = createBossEnemy(locationX, locationY);
        if (!canSpawnEnemyInCurrentDifficulty(bossEnemy)) {
            return;
        }
        enemyAircrafts.add(bossEnemy);
        bossAlive = true;
        emit(GameEvent.BOSS_APPEARED);
        nextBossScore += bossScoreThreshold();
    }

    private void createSupplyAfterEnemyCrash(AbstractAircraft enemyAircraft) {
        int locationX = enemyAircraft.getLocationX();
        int locationY = enemyAircraft.getLocationY();
        if (enemyAircraft instanceof BossEnemy) {
            // Boss 固定掉落多个高级补给，和普通敌机的概率掉落逻辑区分开。
            int dropCount = bossSupplyDropCount();
            for (int i = 0; i < dropCount; i++) {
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
        if (Math.random() >= supplyDropProbability()) {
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

    private void scaleEnemyForDifficulty(AbstractAircraft candidate) {
        if (candidate == null || candidate instanceof BossEnemy) {
            return;
        }
        candidate.multiplySpeed(enemySpeedMultiplier);
        candidate.increaseMaxHp(enemyHpMultiplier);
    }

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

    protected double initialEnemySpawnCycle() {
        return 20;
    }

    protected double initialHeroShootCycle() {
        return 14;
    }

    protected double initialEnemyShootCycle() {
        return 28;
    }

    protected int maxEnemyCount() {
        return DEFAULT_MAX_ENEMY_COUNT;
    }

    protected int maxEliteEnemyCount() {
        return DEFAULT_MAX_ELITE_ENEMY_COUNT;
    }

    protected int maxElitePlusEnemyCount() {
        return DEFAULT_MAX_ELITE_PLUS_ENEMY_COUNT;
    }

    protected int maxEliteProEnemyCount() {
        return DEFAULT_MAX_ELITE_PRO_ENEMY_COUNT;
    }

    protected int maxTotalEliteCount() {
        return DEFAULT_MAX_TOTAL_ELITE_COUNT;
    }

    protected int maxBossCount() {
        return DEFAULT_MAX_BOSS_COUNT;
    }

    protected double mobEnemyProbability() {
        return MOB_ENEMY_PROBABILITY;
    }

    protected double eliteEnemyProbability() {
        return ELITE_ENEMY_PROBABILITY;
    }

    protected double elitePlusEnemyProbability() {
        return ELITE_PLUS_ENEMY_PROBABILITY;
    }

    protected int bossScoreThreshold() {
        return BOSS_SCORE_THRESHOLD;
    }

    protected double supplyDropProbability() {
        return SUPPLY_DROP_PROBABILITY;
    }

    protected int bossSupplyDropCount() {
        return BOSS_SUPPLY_DROP_COUNT;
    }

    protected boolean canCreateBoss() {
        return true;
    }

    protected AbstractAircraft createBossEnemy(int locationX, int locationY) {
        return BossEnemy.createDefault(locationX, locationY);
    }

    protected int difficultyProgressCycle() {
        return 250;
    }

    protected void applyDifficultyProgression() {
    }

    private void addScore(int value) {
        score += value;
        if (score >= 1000) {
            achievementManager.unlock(Achievement.SCORE_1000);
        }
    }

    private void unlockBombSweep(int scoreBonus) {
        if (scoreBonus >= 30) {
            achievementManager.unlock(Achievement.BOMB_SWEEP);
        }
    }

    private void unlockFreezeControl(int affectedTargetCount) {
        if (affectedTargetCount >= 3) {
            achievementManager.unlock(Achievement.FROST_CONTROL);
        }
    }

    // ***********************
    // 测试钩子：仅同包测试可见
    // ***********************

    AbstractAircraft createBossForTest(int score) {
        if (!canCreateBoss() || score < bossScoreThreshold()) {
            return null;
        }
        return createBossEnemy(World.WIDTH / 2, ImageManager.BOSS_ENEMY_IMAGE.getHeight() / 2);
    }

    void applyDifficultyProgressionForTest() {
        applyDifficultyProgression();
    }

    double getEnemySpawnCycleForTest() {
        return enemySpawnCycle;
    }

    double getHeroShootCycleForTest() {
        return heroShootCycle;
    }

    void scaleEnemyForTest(AbstractAircraft aircraft) {
        scaleEnemyForDifficulty(aircraft);
    }

    double getSupplyDropProbabilityForTest() {
        return supplyDropProbability();
    }

    int getBossSupplyDropCountForTest() {
        return bossSupplyDropCount();
    }

    AchievementManager getAchievementManagerForTest() {
        return achievementManager;
    }

    void addScoreForTest(int value) {
        addScore(value);
    }

    void unlockBombSweepForTest(int scoreBonus) {
        unlockBombSweep(scoreBonus);
    }

    void unlockFreezeControlForTest(int affectedTargetCount) {
        unlockFreezeControl(affectedTargetCount);
    }

    List<AbstractAircraft> enemyAircraftsForTest() {
        return enemyAircrafts;
    }

    List<BaseBullet> heroBulletsForTest() {
        return heroBullets;
    }

    List<BaseBullet> enemyBulletsForTest() {
        return enemyBullets;
    }

    List<AbstractProp> propsForTest() {
        return props;
    }

    void createSupplyAfterEnemyCrashForTest(AbstractAircraft enemyAircraft) {
        createSupplyAfterEnemyCrash(enemyAircraft);
    }

    void crashCheckForTest() {
        crashCheckAction();
    }
}
