package edu.hitsz;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import edu.hitsz.application.Game;
import edu.hitsz.application.GameFactory;
import edu.hitsz.application.ImageManager;
import edu.hitsz.application.PlayerNameRules;
import edu.hitsz.aircraft.HeroAircraft;
import edu.hitsz.basic.World;
import edu.hitsz.battle.BattleClient;
import edu.hitsz.battle.BattleListener;
import edu.hitsz.battle.BattleResult;
import edu.hitsz.battle.BattleSession;
import edu.hitsz.battle.RivalPosition;
import edu.hitsz.battle.RoomInfo;
import edu.hitsz.dao.ScoreRecord;
import edu.hitsz.dao.ScoreRecordDao;
import edu.hitsz.dao.ScoreRecordDaoFactory;
import edu.hitsz.dao.ScoreStorage;
import edu.hitsz.platform.BattleConfigStore;
import edu.hitsz.platform.ChallengeStore;
import edu.hitsz.platform.DeveloperModeStore;
import edu.hitsz.platform.DrawableSpriteLoader;
import edu.hitsz.platform.HostServerRuntime;
import edu.hitsz.platform.PlayerNameStore;
import edu.hitsz.ui.BaseGame;
import edu.hitsz.ui.BattleLobbyView;
import edu.hitsz.ui.BattleOverlay;
import edu.hitsz.ui.DifficultyActivity;
import edu.hitsz.ui.ChallengeActivity;
import edu.hitsz.ui.LeaderboardView;
import edu.hitsz.net.Challenge;
import edu.hitsz.net.LeaderboardService;
import edu.hitsz.net.NetResult;

import java.io.IOException;
import java.util.List;

/**
 * @brief 游戏与排行榜的宿主 Activity。
 * <p>
 * 难度页已独立为 {@link DifficultyActivity}，本类由它通过 {@link android.content.Intent}
 * 启动，并接住传来的难度字符串。
 * <p>
 * 游戏页结构（XML 见 {@code hud_bar.xml} / {@code pause_dialog.xml}）：
 * <pre>
 * root FrameLayout
 *  └ LinearLayout(vertical)
 *     ├ HUD            高 hud_height，常驻，右上角暂停 + 音乐
 *     └ FrameLayout    weight=1，游戏区
 *        ├ BaseGame
 *        └ 暂停弹窗    默认 GONE，只盖游戏区，不遮 HUD
 * </pre>
 * 把弹窗放进游戏区而不是 root，是为了让暂停按钮在弹窗打开时仍然可见可点。
 * <p>
 * 线程边界：游戏逻辑与绘制都在 {@link BaseGame} 的子线程里跑，因此
 * {@link Game.GameOverListener} 回调来自绘制线程。所有页面切换都必须
 * {@code mainHandler.post(...)} 回主线程执行，子线程不碰任何 View。
 * <p>
 * MVC 角色（知识点5）：本类是 <b>Controller</b>。View 不直接调 Model——
 * {@link BaseGame} 只通过 {@link BaseGame.Host} 把“该走一帧了”和触摸坐标交回本类，
 * 由本类调 {@code Game.tick()} / {@code moveHeroTo()}；排行榜数据也由本类查询后
 * 再传给 {@code LeaderboardView}。
 */
public class MainActivity extends Activity implements Game.GameOverListener,
        LeaderboardView.Listener, BaseGame.Host, BattleListener,
        BattleLobbyView.Listener {

    /**
     * @brief 联机对战标记。
     * <p>
     * 由 {@link DifficultyActivity} 写入。带这个标记启动时本页先显示大厅，
     * 不再要求 Intent 里必须有难度——难度要等房主建房时才确定。
     */
    public static final String EXTRA_BATTLE_MODE = "edu.hitsz.extra.BATTLE_MODE";

    /** @brief 日志标签。 */
    private static final String TAG = "AircraftWar";

    /** @brief 房主连自己用的回环地址：服务端就跑在本进程里，不经过任何网卡。 */
    private static final String LOOPBACK_HOST = "127.0.0.1";

    /** @brief 偏好文件名，与用户名、开发者开关共用。 */
    private static final String PREFS_NAME = PlayerNameStore.PREFS_NAME;
    /** @brief 静音开关在偏好文件里的键。 */
    private static final String PREF_MUTED = "music_muted";
    /** @brief 旧版记录（用户名固定 "Player"）只清一次，避免每次启动误删新记录。 */
    private static final String PREF_LEGACY_CLEARED = "legacy_scores_cleared";
    /** @brief 静音时图标调暗到这个 alpha，配合斜杠图标表示“已关闭”。 */
    private static final int ICON_ALPHA_MUTED = 110;

    /** @brief 上一次已上报的英雄机位置，用于「位置没变就不发」。 */
    private int lastSentX = Integer.MIN_VALUE;
    private int lastSentY = Integer.MIN_VALUE;

    /** @brief 页面根容器。 */
    private FrameLayout root;
    /** @brief 游戏画面。 */
    private BaseGame baseGame;
    /** @brief 当前对局，跨线程读写，因此声明为 {@code volatile}。 */
    private volatile Game currentGame;

    /** @brief 静音状态：由 Controller 持有，开新局时下发给 BaseGame，并写入偏好。 */
    private boolean muted;

    /** @brief 是否正在拖动。 */
    private boolean dragging;
    /** @brief 按下时手指与飞机中心的横向偏移。 */
    private int dragOffsetX;
    /** @brief 按下时手指与飞机中心的纵向偏移。 */
    private int dragOffsetY;

    /** @brief 排行榜页当前实例；删除记录后由 Controller 重新查询并把新列表传回去。 */
    private LeaderboardView leaderboardView;
    /** @brief 排行榜页对应的难度。 */
    private String leaderboardDifficulty;

    /** @brief 本局是否属于特殊挑战；{@code null} 表示常规对局。 */
    private String challengeId;
    /** @brief 特殊挑战的随机种子。 */
    private long challengeSeed;
    /** @brief 特殊挑战的补给系数。 */
    private double challengeSupply = 1.0;
    /** @brief 本局是否已在结算时处理过挑战成绩上传。 */
    private boolean challengeResultHandled;

    /** @brief HUD 上的暂停按钮。 */
    private ImageView pauseButton;
    /** @brief HUD 上的音乐开关。 */
    private ImageView musicButton;
    /** @brief 暂停弹窗。 */
    private View pauseLayer;

    // ***********************
    // 联机对战状态（单机模式下这些字段全部为默认值 / null）
    // ***********************

    /** @brief 是否联机模式：由 Intent 决定，整页生命周期内不变。 */
    private boolean battleMode;
    /** @brief 联机客户端；单机模式为 {@code null}。 */
    private BattleClient battleClient;
    /** @brief 本局联机状态（阵营、对手、双方分数）。 */
    private final BattleSession battleSession = new BattleSession();
    /** @brief 大厅视图。 */
    private BattleLobbyView battleLobby;
    /** @brief 对局中「等待对手结束」的遮罩。 */
    private View battleWaitLayer;
    /** @brief 结算框。 */
    private View battleResultLayer;
    /** @brief HUD 上的对手分数。 */
    private TextView hudRivalScore;
    /** @brief 上一次已上报的分数，{@code -1} 表示本局还没上报过。 */
    private int lastSentScore = -1;
    /** @brief 是否已收到 START、正在对局中。 */
    private boolean battling;
    /**
     * @brief 是否已收到结算。
     * <p>
     * 服务端结算完成后会主动关闭两条连接，客户端随即读到 EOF。如果不记这个标志，
     * 玩家会在结算框弹出的同一瞬间看到一句「连接已断开」——明明是正常结束，
     * 却像是出错了。
     */
    private boolean battleFinished;

    /**
     * @brief 房主模式下跑在本机进程里的服务端；加入方模式恒为 {@code null}。
     */
    private HostServerRuntime hostServer;
    /**
     * @brief 已排上「连上之后要建一个房」，等 {@code onConnected} 再发。
     * <p>
     * 房主模式必须先起服务端、再连自己，建连是异步的，所以请求要跨一次回调。
     */
    private String pendingCreate;
    /** @brief 已排上「连上之后要加入某房间」，等 {@code onConnected} 再发。 */
    private String pendingJoinCode;

    /**
     * @brief 主线程 Handler。
     * <p>
     * 结束回调来自绘制线程，必须靠它把切页动作投递回主线程。
     * {@code Looper.getMainLooper()} 保证消息排进 UI 线程的消息队列。
     */
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    /**
     * @brief 初始化资源、世界尺寸，并按 Intent 里的难度开局。
     * <p>
     * 顺序有严格依赖：
     * <ol>
     *   <li>{@code World.fitToScreen} 必须在任何游戏对象创建之前完成，
     *       因为英雄机初始位置与敌机出界判定都读 {@code World.HEIGHT}。
     *       这里按“游戏区”而不是整屏计算，顶部 HUD 吃掉的那条高度要减掉。</li>
     *   <li>存储工厂、存储目录、图片表也必须在创建对局之前准备好。</li>
     *   <li>最后读 Intent 的难度，缺失时直接 {@code finish()}：
     *       没有难度就没有对局可开，留在空白页没有意义。</li>
     * </ol>
     *
     * @param savedInstanceState 系统恢复的状态，本页不使用
     */
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        // 逻辑世界高度必须按屏幕比例算好，且要早于任何游戏对象创建：
        // 英雄机初始位置、敌机出界判定在 Game 构造时就依赖 World.HEIGHT。
        // 顶部 HUD 吃掉一条高度，所以按"游戏区"而不是整屏来算，否则画面会被裁掉一条。
        int hudHeight = getResources().getDimensionPixelSize(R.dimen.hud_height);
        DisplayMetrics metrics = getResources().getDisplayMetrics();
        // 联机与单机用<b>同一套</b>世界尺寸：都是按本机屏幕比例算。
        // 刻意不锁 2:3——锁死会带来上下黑边，而两台机型视野差带来的分数差
        // 在本课程场景里可以接受（用户明确选择「允许不公平，保留原视觉」）。
        // 副作用要清楚：纵向视野大的那台手机更容易拿分。
        battleMode = getIntent().getBooleanExtra(EXTRA_BATTLE_MODE, false);
        World.fitToScreen(metrics.widthPixels, metrics.heightPixels - hudHeight);
        Log.i(TAG, "world fitted: " + World.WIDTH + "x" + World.HEIGHT
                + " for screen " + metrics.widthPixels + "x" + metrics.heightPixels
                + " hud=" + hudHeight + " battle=" + battleMode);

        // 资源与存储路径必须先于任何游戏对象初始化。
        // SQLite DAO 需要 Context，因此先注入工厂；ScoreStorage 只服务文件实现与旧数据清理。
        ScoreRecordDaoFactory.install(this);
        ScoreStorage.setBaseDir(getFilesDir().toPath().resolve("scores"));
        clearLegacyScoresOnce();
        ImageManager.init(new DrawableSpriteLoader(this));
        // 静音偏好在这里读回；真正生效要等 BaseGame 建好（见 startGame）。
        muted = getSharedPreferences(PREFS_NAME, MODE_PRIVATE).getBoolean(PREF_MUTED, false);

        root = new FrameLayout(this);
        setContentView(root);

        // 联机模式：先显示大厅，难度要等房主建房时才确定，因此不需要 Intent 难度。
        if (battleMode) {
            showBattleLobby();
            return;
        }

        // 难度由 DifficultyActivity 通过 Intent 传入（实验三：Intent 数据传递）。
        // 本页不接受"无难度"启动：没有 extra 说明是直接拉起（如 adb），无局可开，直接退出。
        String requestedDifficulty = getIntent().getStringExtra(DifficultyActivity.EXTRA_DIFFICULTY);
        if (requestedDifficulty == null || requestedDifficulty.isEmpty()) {
            Log.w(TAG, "missing difficulty extra, finish and return to launcher");
            finish();
            return;
        }
        // 特殊挑战由 ChallengeActivity 通过额外参数标记；缺失表示常规对局。
        challengeId = getIntent().getStringExtra(ChallengeActivity.EXTRA_CHALLENGE_ID);
        challengeSeed = getIntent().getLongExtra(ChallengeActivity.EXTRA_CHALLENGE_SEED, 0L);
        challengeSupply = getIntent().getDoubleExtra(ChallengeActivity.EXTRA_CHALLENGE_SUPPLY, 1.0);
        challengeResultHandled = false;
        startGame(requestedDifficulty);
    }

    // ***********************
    // 页面切换（全部在主线程）
    // ***********************

    /**
     * @brief 创建游戏页并开一局。
     * <p>
     * 先 {@link #stopCurrentGame()} 再清空根容器：本方法可能因为重开一局、
     * 切换难度而被再次调用，旧的对局与音频必须先释放，否则会出现两个绘制线程
     * 同时往一块 Surface 上画。
     * <p>
     * 视图树按“垂直线性布局 + 固定高度 HUD + 权重 1 的游戏区”搭建。
     * 暂停弹窗挂在游戏区里，所以它盖不住 HUD，暂停按钮在弹窗打开时仍然可点。
     * <p>
     * 对局创建放在视图搭好之后：{@code GameFactory} 会读玩家名与开发者开关，
     * 而 {@link BaseGame#setGame} 需要视图已经存在才能播 BGM。
     *
     * @param difficulty 难度字符串
     */
    private void startGame(String difficulty) {
        startGame(difficulty, false);
    }

    /**
     * @brief 创建游戏页并开一局（联机或单机）。
     * <p>
     * 联机与单机走<b>同一条</b>建页路径，只差一个 {@code online} 开关：HUD 是否
     * 显示对手分数、以及本局是否上报分数与位置。这样「单机怎么玩」不会因为
     * 加了联机而改变，两边各自的回归风险都最小。
     *
     * @param difficulty 难度字符串
     * @param online     是否联机局
     */
    private void startGame(String difficulty, boolean online) {
        stopCurrentGame();
        root.removeAllViews();

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);

        int hudHeight = getResources().getDimensionPixelSize(R.dimen.hud_height);
        View hud = getLayoutInflater().inflate(R.layout.hud_bar, column, false);
        pauseButton = hud.findViewById(R.id.hud_pause);
        musicButton = hud.findViewById(R.id.hud_music);
        hudRivalScore = hud.findViewById(R.id.hud_rival_score);

        FrameLayout gameArea = new FrameLayout(this);
        baseGame = new BaseGame(this);
        // Controller 接管帧推进与触摸：View 只上报，不直接动 Model。
        baseGame.setHost(this);
        baseGame.setMuted(muted);
        gameArea.addView(baseGame, matchParent());

        pauseLayer = getLayoutInflater().inflate(R.layout.pause_dialog, gameArea, false);
        pauseLayer.setVisibility(View.GONE);
        gameArea.addView(pauseLayer, matchParent());

        column.addView(hud, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, hudHeight));
        // 高度 0 + weight 1：游戏区吃掉除 HUD 之外的全部剩余空间。
        column.addView(gameArea, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(column, matchParent());

        bindHud();

        // 联机局的 HUD 多一行对手分数；单机局把它隐藏，保持原样。
        hudRivalScore.setVisibility(online ? View.VISIBLE : View.GONE);
        hudRivalScore.setText(getString(R.string.battle_rival_waiting));

        battling = online;
        battleFinished = false;
        lastSentScore = -1;
        lastSentX = Integer.MIN_VALUE;
        lastSentY = Integer.MIN_VALUE;

        currentGame = GameFactory.create(difficulty, PlayerNameStore.load(this), this,
                DeveloperModeStore.isEnabled(this));
        if (challengeId != null && !challengeId.isEmpty()) {
            // 必须在第一帧之前注入种子与补给系数，否则随机序列已经被消耗过。
            currentGame.setSeed(challengeSeed);
            currentGame.setSupplyDropMultiplier(challengeSupply);
        }
        baseGame.setGame(currentGame);
        // 绘制线程在 surfaceCreated 里启动，游戏逻辑随 tick() 一起推进。
        currentGame.start();
        Log.i(TAG, "game started: " + difficulty + " online=" + online);
    }

    /**
     * @brief 切到排行榜页并展示指定难度的成绩。
     * <p>
     * 先停掉对局与音频，再清空根容器。成绩已在 {@code Game} 阵亡时写入，
     * 这里只查询不写入：查询由 Controller 发起，View 只接收结果
     * （MVC 第③④步）。
     *
     * @param difficulty         难度字符串
     * @param achievementSummary 本局成就摘要
     */
    private void showLeaderboard(String difficulty, String achievementSummary) {
        stopCurrentGame();
        root.removeAllViews();
        leaderboardDifficulty = difficulty;
        leaderboardView = new LeaderboardView(this, this);
        root.addView(leaderboardView, matchParent());
        // 成绩已在 Game 阵亡时写入。查询由 Controller 发起，View 只接收结果（MVC 第③④步）。
        leaderboardView.show(difficulty, queryRecords(difficulty), achievementSummary);
    }

    /**
     * @brief 查询某个难度的排行榜。
     * <p>
     * 每次新建一个 DAO 而不是缓存：DAO 本身很轻，SQLite 实现内部共享同一个
     * {@code RankDbHelper}，文件实现只拼一个路径。反而缓存会带来“切难度后
     * 还用旧 DAO”的风险。
     *
     * @param difficulty 难度字符串
     * @return 已排序的记录列表
     */
    private static List<ScoreRecord> queryRecords(String difficulty) {
        return ScoreRecordDaoFactory.create(difficulty).getAllSorted();
    }

    /**
     * @brief 一次性清理旧版成绩文件。
     * <p>
     * 旧版记录的用户名是固定的 "Player"，与新版用户自己设置的名字语义不同。
     * 只清一次：清完置位，之后不再执行，否则会把新记录也删掉。
     * <p>
     * 标记写在偏好文件里，而不是写进数据库或文件本身，因为清理动作发生在
     * 存储目录确定之后、图片表初始化之前，此时还没有 DAO。
     */
    private void clearLegacyScoresOnce() {
        android.content.SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        if (prefs.getBoolean(PREF_LEGACY_CLEARED, false)) {
            return;
        }
        int deleted = ScoreStorage.clearAllRecords();
        prefs.edit().putBoolean(PREF_LEGACY_CLEARED, true).apply();
        Log.i(TAG, "legacy score files cleared: " + deleted);
    }

    /**
     * @brief 停止当前对局并释放所有页面级资源。
     * <p>
     * 释放顺序是反着来的：先停 Model，再解绑 View 的对局（这会停 BGM），
     * 然后停绘制线程、释放音频。先停 Model 保证绘制线程不会在收尾过程中
     * 再推进一帧、再产生事件。
     * <p>
     * 方法可以重复调用，所有字段都判空后置空，因此重复调用不会重复释放。
     */
    private void stopCurrentGame() {
        if (currentGame != null) {
            currentGame.stop();
            currentGame = null;
        }
        if (baseGame != null) {
            baseGame.setGame(null);
            baseGame.stopDrawingThread();
            baseGame.release();
            baseGame = null;
        }
        pauseButton = null;
        musicButton = null;
        pauseLayer = null;
        leaderboardView = null;
        leaderboardDifficulty = null;
        // 联机相关的视图引用一并清掉：它们随 root.removeAllViews() 一起销毁了。
        // 注意这里<b>不关</b> battleClient——连接要跨「大厅 → 对局 → 结算」存活。
        battleLobby = null;
        hudRivalScore = null;
        BattleOverlay.hide(battleWaitLayer);
        battleWaitLayer = null;
        battleResultLayer = null;
    }

    // ***********************
    // HUD
    // ***********************

    /**
     * @brief 给 HUD 上的按钮绑点击回调。
     */
    private void bindHud() {
        pauseButton.setOnClickListener(v -> togglePause());
        musicButton.setOnClickListener(v -> toggleMusic());
        pauseLayer.findViewById(R.id.pause_resume).setOnClickListener(v -> togglePause());
        pauseLayer.findViewById(R.id.pause_menu).setOnClickListener(v -> onBackToMenu());
        refreshHudIcons();
    }

    /**
     * @brief 暂停 / 继续。
     * <p>
     * 暂停时按钮图标换成播放三角并变亮，表示“处于暂停态、点它继续”。
     * 这里只改 Model 的暂停标志与弹窗可见性，不碰绘制线程——线程继续跑，
     * 只是每帧的 {@code tick()} 会提前返回，画面因此停在最后一帧。
     */
    private void togglePause() {
        if (currentGame == null) {
            return;
        }
        if (currentGame.isPaused()) {
            currentGame.resume();
            pauseLayer.setVisibility(View.GONE);
        } else {
            currentGame.pause();
            pauseLayer.setVisibility(View.VISIBLE);
        }
        refreshHudIcons();
    }

    /**
     * @brief 切换静音，并把状态写进偏好。
     * <p>
     * 同时作用于 BGM 与音效；写入用 {@code apply()} 异步落盘，不阻塞点击。
     */
    private void toggleMusic() {
        muted = !muted;
        if (baseGame != null) {
            baseGame.setMuted(muted);
        }
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .edit()
                .putBoolean(PREF_MUTED, muted)
                .apply();
        refreshHudIcons();
    }

    /**
     * @brief 按当前状态刷新 HUD 图标。
     * <p>
     * 暂停图标取决于对局是否暂停，音乐图标取决于 Controller 的静音字段。
     * 两处都用三元表达式在两个资源之间选一个，保证每次刷新都会显式设置，
     * 不会残留上一次的图标。
     */
    private void refreshHudIcons() {
        if (pauseButton == null) {
            return;
        }
        boolean pausedNow = currentGame != null && currentGame.isPaused();
        pauseButton.setImageResource(pausedNow ? R.drawable.ic_play : R.drawable.ic_pause);
        pauseButton.setBackgroundResource(
                pausedNow ? R.drawable.hud_button_bg_active : R.drawable.hud_button_bg);

        boolean mutedNow = muted;
        musicButton.setImageResource(mutedNow ? R.drawable.ic_music_off : R.drawable.ic_music);
        musicButton.setImageAlpha(mutedNow ? ICON_ALPHA_MUTED : 255);
    }

    // ***********************
    // 联机对战：大厅 → 对局 → 结算
    // ***********************

    /**
     * @brief 切到联机大厅页。
     * <p>
     * 进大厅<b>不</b>预连接：服务端已经搬到房主手机里，连接地址要么是本机回环
     * （房主），要么是用户手填的地址（加入方），两者都要等用户点了按钮才知道。
     * 这也顺带省掉了「一进页面先连一个并不存在的服务器、再等 5 秒超时」。
     */
    private void showBattleLobby() {
        stopCurrentGame();
        root.removeAllViews();
        battling = false;
        battleSession.reset();
        battleLobby = new BattleLobbyView(this, this);
        // 回填上次用过的房主地址，重试时不用重敲。
        battleLobby.setPeerAddress(BattleConfigStore.loadHost(this));
        root.addView(battleLobby, matchParent());
    }

    /**
     * @brief 按给定地址建连，并记下「连上之后要发什么」。
     * <p>
     * 房主与加入方走同一条路径，差别只在地址：房主连自己的回环
     * {@link #LOOPBACK_HOST}（服务端刚在本机 bind 好），加入方连房主屏幕上
     * 显示的那个局域网地址。建连是异步的，所以待发请求先存字段，
     * 等 {@link #onConnected()} 再发。
     *
     * @param address          对端地址
     * @param createDifficulty 非空表示连上后建房，值为难度
     * @param joinCode         非空表示连上后加入该房间号
     */
    private void connectTo(String address, String createDifficulty, String joinCode) {
        if (battleClient != null) {
            battleClient.close();
            battleClient = null;
        }
        pendingCreate = createDifficulty;
        pendingJoinCode = joinCode;
        int port = BattleConfigStore.loadPort(this);
        Log.i(TAG, "connecting " + address + ":" + port
                + " create=" + createDifficulty + " join=" + joinCode);
        battleClient = new BattleClient(address, port, this);
        battleClient.connect();
    }

    /**
     * @brief 停掉本机服务端（房主模式）。
     * <p>
     * 不停的话端口一直被占着，第二次开房会撞 {@code Address already in use}。
     * 加入方模式下没有服务端，这里空转。
     */
    private void stopHostServer() {
        if (hostServer != null) {
            hostServer.stop();
        }
    }

    /**
     * @brief 判断当前是否可以发「建房 / 加入」。
     * <p>
     * 只剩一件事要验：有名字。服务端要拿名字广播给对手。
     * <p>
     * 不再检查「是否已连上」——连接改成点按钮时按需建立（见 {@link #connectTo}），
     * 点的时候本来就没连。
     *
     * @return {@code true} 表示可以继续
     */
    private boolean ensureNameReady() {
        String name = PlayerNameStore.load(this);
        if (!PlayerNameRules.isUsable(name)) {
            Toast.makeText(this, R.string.battle_name_required, Toast.LENGTH_SHORT).show();
            return false;
        }
        return true;
    }

    /**
     * @brief 取本方英雄机当前位置，用于上报给对手。
     * <p>
     * 只取英雄机，<b>不取敌机</b>：敌机是各自世界里的本地对象，同步过去既打不到、
     * 也不算分，还会和自己场上的敌机混淆。
     * <p>
     * 本方法在绘制线程上被调用，读的正是同一线程刚 {@code tick()} 完的状态，
     * 因此不存在并发修改问题。
     *
     * @param game 当前对局
     * @return 本方英雄机位置
     */
    private static RivalPosition captureRivalPosition(Game game) {
        HeroAircraft hero = game.getHeroAircraft();
        return new RivalPosition(hero.getLocationX(), hero.getLocationY());
    }

    /**
     * @brief 本局结束：上报阵亡并等待服务端结算。
     * <p>
     * 联机局<b>不跳排行榜</b>：胜负要等双方都阵亡（或一方断线）才由服务端裁决，
     * 这时候切页会让玩家看不到结算。
     *
     * @param score 本方最终分数
     */
    private void onBattleGameOver(int score) {
        if (!battleSession.markDeadOnce()) {
            return;
        }
        battleSession.noteMyScore(score);
        if (currentGame != null) {
            currentGame.stop();
        }
        if (battleClient != null) {
            battleClient.sendDead(score);
        }
        if (root != null && battleWaitLayer == null) {
            battleWaitLayer = BattleOverlay.showWait(root, getString(R.string.battle_wait_rival));
        }
        Log.i(TAG, "battle dead reported, score=" + score);
    }

    /**
     * @brief 收到结算，弹结算框。
     *
     * @param result 服务端裁决结果
     */
    private void showBattleResult(BattleResult result) {
        if (currentGame != null) {
            currentGame.stop();
        }
        BattleOverlay.hide(battleWaitLayer);
        battleWaitLayer = null;
        if (baseGame != null) {
            // 对局已经结束，把虚影清掉，避免结算框后面还挂着对手的飞机。
            baseGame.setRivalPosition(null);
        }
        if (root == null || battleResultLayer != null) {
            return;
        }
        battleResultLayer = BattleOverlay.showResult(root, result,
                battleSession.rivalName(), this::exitBattle);
        Log.i(TAG, "battle result: win=" + result.win() + " my=" + result.my()
                + " rival=" + result.rival() + " reason=" + result.reason());
    }

    /**
     * @brief 从结算框返回首页：关连接、清页面、退出本 Activity。
     */
    private void exitBattle() {
        if (battleClient != null) {
            battleClient.close();
            battleClient = null;
        }
        battling = false;
        stopHostServer();
        stopCurrentGame();
        finish();
    }

    // ***********************
    // BattleLobbyView.Listener：用户意图
    // ***********************

    /**
     * @brief 点「创建房间」：本机起服务端，然后连自己的回环建房。
     * <p>
     * 顺序不能反：{@code start()} 会同步 {@code bind} 端口，返回后监听已经就位，
     * 这时再去连 {@code 127.0.0.1} 才不会撞 connection refused。端口被占时不静默
     * 失败——最常见的原因是上一次开房没停干净，得让用户看见原因。
     *
     * @param difficulty 当前选中的难度
     */
    @Override
    public void onCreateRoom(String difficulty) {
        if (!ensureNameReady()) {
            return;
        }
        if (hostServer == null) {
            hostServer = new HostServerRuntime();
        }
        int port = BattleConfigStore.loadPort(this);
        try {
            hostServer.start(port);
        } catch (IOException e) {
            Log.w(TAG, "host server start failed on " + port + ": " + e.getMessage());
            if (battleLobby != null) {
                battleLobby.setBusy(false);
                battleLobby.setStatus(getString(R.string.battle_host_start_failed, port));
            }
            return;
        }
        String address = hostServer.lanAddress();
        if (battleLobby != null) {
            battleLobby.setBusy(true);
            battleLobby.setStatus(getString(R.string.lobby_status_connecting));
            // 房主自己也看得见地址，方便念给对手。
            battleLobby.setPeerAddress(address);
        }
        // 房主自己也是玩家：连本机回环，走与加入方完全相同的客户端路径。
        connectTo(LOOPBACK_HOST, difficulty, null);
    }

    /**
     * @brief 点「加入」：连对方手机的地址并申请进房。
     *
     * @param address 房主地址
     * @param code    四位房间号
     */
    @Override
    public void onJoinRoom(String address, String code) {
        if (!ensureNameReady()) {
            return;
        }
        // 记住这次填的地址，下次进大厅直接回填。
        BattleConfigStore.saveHost(this, address);
        if (battleLobby != null) {
            battleLobby.setBusy(true);
            battleLobby.setStatus(getString(R.string.lobby_status_connecting));
            battleLobby.setPeerAddress(address);
        }
        connectTo(address, null, code);
    }

    /**
     * @brief 点「准备 / 取消准备」。
     *
     * @param ready 目标状态
     */
    @Override
    public void onToggleReady(boolean ready) {
        if (battleClient != null) {
            battleClient.setReady(ready);
        }
    }

    /**
     * @brief 点「退出房间」：通知服务端并回到入口态。
     * <p>
     * 先 {@code leave()} 再重建大厅：服务端会把房间号释放（房主）或让房主回到
     * 等待态（加入方），对端能立刻看到变化。
     */
    @Override
    public void onExitRoom() {
        if (battleClient != null) {
            battleClient.leave();
            battleClient = null;
        }
        pendingCreate = null;
        pendingJoinCode = null;
        // 房主退房就把服务端关掉：端口必须释放，否则再开一次房会 bind 失败。
        stopHostServer();
        showBattleLobby();
    }

    // ***********************
    // BattleListener：网络回调（全部在网络线程，必须 post 回主线程）
    // ***********************

    /**
     * @brief 已连上对端：把攒下的建房 / 加入请求发出去。
     * <p>
     * 按钮保持灰色，等房间快照回来（{@link #onRoom}）再解除——连上不代表
     * 建房成功（房间号冲突、房间已满都会失败），提前放开会让用户连点。
     */
    @Override
    public void onConnected() {
        mainHandler.post(() -> {
            if (battleLobby != null) {
                battleLobby.setStatus(getString(R.string.lobby_status_connected));
                battleLobby.setBusy(true);
            }
            BattleClient client = battleClient;
            if (client == null) {
                return;
            }
            String difficulty = pendingCreate;
            String code = pendingJoinCode;
            pendingCreate = null;
            pendingJoinCode = null;
            String name = PlayerNameStore.load(this);
            if (difficulty != null) {
                client.createRoom(name, difficulty);
            } else if (code != null) {
                client.joinRoom(name, code);
            }
        });
    }

    /**
     * @brief 收到房间快照，照着重绘。
     *
     * @param room 房间快照
     */
    @Override
    public void onRoom(RoomInfo room) {
        mainHandler.post(() -> {
            battleSession.applyRoom(room);
            if (battleLobby != null) {
                battleLobby.setBusy(false);
                battleLobby.showRoom(room);
            }
        });
    }

    /**
     * @brief 双方就绪，开局。
     * <p>
     * 不加人为延迟：服务端在同一个循环里先后给两侧发 {@code START}，热点下 RTT
     * 只有 1–2ms，两侧实际开局时间差在毫秒级；反而人为等待会受各端主线程排队影响，
     * 把差距放大。
     *
     * @param side       本方阵营
     * @param rival      对手名字
     * @param difficulty 难度
     */
    @Override
    public void onStart(String side, String rival, String difficulty) {
        mainHandler.post(() -> {
            battleSession.markStarted(side, rival, difficulty);
            battleLobby = null;
            root.removeAllViews();
            startGame(difficulty, true);
        });
    }

    /**
     * @brief 对手分数变化。
     *
     * @param score 对手当前分数
     */
    @Override
    public void onRivalScore(final int score) {
        mainHandler.post(() -> {
            battleSession.noteRivalScore(score);
            if (hudRivalScore != null) {
                hudRivalScore.setText(getString(R.string.battle_rival_score, score));
            }
        });
    }

    /**
     * @brief 对手英雄机位置更新，交给 View 画虚影。
     * <p>
     * 25Hz 回调，只做一次「转交」，任何耗时操作都会在两次回调之间堆积成延迟。
     *
     * @param position 对手英雄机位置
     */
    @Override
    public void onRivalPosition(final RivalPosition position) {
        mainHandler.post(() -> {
            if (baseGame != null) {
                baseGame.setRivalPosition(position);
            }
        });
    }

    /**
     * @brief 服务端裁决完毕。
     *
     * @param result 结算结果
     */
    @Override
    public void onResult(final BattleResult result) {
        mainHandler.post(() -> {
            battleFinished = true;
            showBattleResult(result);
        });
    }

    /**
     * @brief 房间被销毁（房主离开）。
     */
    @Override
    public void onClosed() {
        mainHandler.post(() -> {
            BattleOverlay.hide(battleWaitLayer);
            battleWaitLayer = null;
            Toast.makeText(this, "房主已离开，房间已关闭", Toast.LENGTH_LONG).show();
            battleClient = null;
            showBattleLobby();
        });
    }

    /**
     * @brief 网络层报错。
     * <p>
     * 分两类处理：连不上 / 断开 → 释放客户端，让下次点击重新建连；
     * 房间号不存在、房间已满 → 连接还是好的，只提示，不动连接。
     *
     * @param code    错误码
     * @param message 说明
     */
    @Override
    public void onError(final String code, final String message) {
        mainHandler.post(() -> {
            Log.w(TAG, "battle error " + code + ": " + message);
            // 结算之后服务端会主动断开，这是正常收尾，不该当成错误提示给玩家。
            if ("DISCONNECTED".equals(code) && battleFinished) {
                battleClient = null;
                return;
            }
            if (battleLobby != null) {
                battleLobby.setBusy(false);
                battleLobby.setStatus(message);
            }
            Toast.makeText(this, message, Toast.LENGTH_LONG).show();
            if ("CONNECT_FAILED".equals(code) || "DISCONNECTED".equals(code)) {
                battleClient = null;
                pendingCreate = null;
                pendingJoinCode = null;
                // 房主连不上自己，说明本机服务端没起来，一并停掉，下次开房重新 bind。
                stopHostServer();
            }
        });
    }

    // ***********************
    // 回调
    // ***********************

    /**
     * @brief 返回主界面。
     * <p>
     * 主页已独立为 {@link DifficultyActivity}，本页退出即可回到它。
     * 不能再用旧的“动态构建难度页”做法：那条路径只在没有 Intent 难度的
     * 兜底场景里出现，正常流程不会走到。
     */
    @Override
    public void onBackToMenu() {
        // 主页已独立为 DifficultyActivity，本页退出即可回到它。
        // 不能再用 showDifficultySelection()：那是旧的 Java 动态构建页面，
        // 只在「没有 Intent 难度」的兜底路径里出现。
        // 联机局先告诉对端「我走了」，对手才能立刻判胜而不是等超时。
        if (battleClient != null) {
            battleClient.leave();
            battleClient = null;
        }
        battling = false;
        // 房主模式下服务端就在本进程里，退页必须一并关掉，否则端口一直挂着。
        stopHostServer();
        stopCurrentGame();
        finish();
    }

    // ***********************
    // BaseGame.Host：Controller 接住 View 上报的事件
    // ***********************

    /**
     * @brief 绘制线程每帧回调一次。
     * <p>
     * Model 的推进只在这里发生，View 不直接调 {@code tick()}。先取局部变量
     * 再判空，避免判空与调用之间 {@code currentGame} 被主线程置空。
     * <p>
     * 联机局在 {@code tick()} 之后做两件事，都只是<b>入队</b>、不阻塞绘制线程：
     * <ol>
     *   <li>分数变了就发一条 {@code SCORE}——分数是事件，要即时；</li>
     *   <li>每 3 帧发一条 {@code STATE}——位置是连续数据，降频发送即可。</li>
     * </ol>
     * 这也是本方案能「{@code Game} 一行不改」的关键：接缝在这里，而不在网络层。
     */
    @Override
    public void onFrame() {
        Game game = currentGame;
        if (game == null) {
            return;
        }
        game.tick();

        if (!battling || battleClient == null) {
            return;
        }
        int score = game.getScore();
        battleSession.noteMyScore(score);
        if (score != lastSentScore) {
            lastSentScore = score;
            battleClient.sendScore(score);
        }
        // 位置每帧都判断，但只有真正动了才发：静止时零流量，移动时 25Hz 跟上，
        // 再由接收端的 RivalTracker 做插值，画面才连续。
        RivalPosition position = captureRivalPosition(game);
        if (position.x() != lastSentX || position.y() != lastSentY) {
            lastSentX = position.x();
            lastSentY = position.y();
            battleClient.sendState(position);
        }
    }

    /**
     * @brief 手指按下：只记录“手指与飞机中心”的偏移，<b>不移动飞机</b>。
     * <p>
     * 这样轻点屏幕不会让飞机瞬移，按住拖动才跟手。偏移量的符号是
     * “飞机坐标减手指坐标”，之后用“手指坐标加偏移”就能还原目标位置。
     *
     * @param x 按下点世界 x 坐标
     * @param y 按下点世界 y 坐标
     */
    @Override
    public void onTouchDown(int x, int y) {
        Game game = currentGame;
        if (game == null) {
            dragging = false;
            return;
        }
        dragging = true;
        HeroAircraft hero = game.getHeroAircraft();
        dragOffsetX = hero.getLocationX() - x;
        dragOffsetY = hero.getLocationY() - y;
    }

    /**
     * @brief 手指拖动：目标位置 = 手指位置 + 按下时的偏移。
     * <p>
     * 夹边界时按飞机半宽计算，避免贴边时半个机身跑出世界。飞机的
     * 宽高来自图片尺寸，因此夹取范围会随素材变化自动调整。
     *
     * @param x 拖动点世界 x 坐标
     * @param y 拖动点世界 y 坐标
     */
    @Override
    public void onTouchMove(int x, int y) {
        Game game = currentGame;
        if (game == null || !dragging) {
            return;
        }
        HeroAircraft hero = game.getHeroAircraft();
        int halfWidth = hero.getWidth() / 2;
        int halfHeight = hero.getHeight() / 2;
        int targetX = clamp(x + dragOffsetX, halfWidth, World.WIDTH - halfWidth);
        int targetY = clamp(y + dragOffsetY, halfHeight, World.HEIGHT - halfHeight);
        game.moveHeroTo(targetX, targetY);
    }

    /**
     * @brief 手指抬起，结束拖动状态。
     */
    @Override
    public void onTouchUp() {
        dragging = false;
    }

    /**
     * @brief 把值夹到 {@code [min, max]}。
     * <p>
     * {@code min > max} 时取两者中点：这是飞机比世界还大的极端情况，
     * 此时没有合法区间，取中点至少保证飞机居中而不是贴边。
     *
     * @param value 原始值
     * @param min   下限
     * @param max   上限
     * @return 夹取后的值
     */
    private static int clamp(int value, int min, int max) {
        if (min > max) {
            return (min + max) / 2;
        }
        return Math.max(min, Math.min(max, value));
    }

    /**
     * @brief 排行榜行内 × 被点击。
     * <p>
     * 删除与重新查询都在 Controller 侧完成，再把新列表交回 View 刷新
     * （View 不持有 DAO）。删除结果用 Toast 反馈，失败时也能看出是名次越界
     * 还是其他原因。
     *
     * @param rank 名次，从 1 开始
     */
    @Override
    public void onDeleteRequested(int rank) {
        if (leaderboardView == null || leaderboardDifficulty == null) {
            return;
        }
        ScoreRecordDao dao = ScoreRecordDaoFactory.create(leaderboardDifficulty);
        boolean deleted = dao.deleteByRank(rank);
        Toast.makeText(this,
                deleted ? R.string.leaderboard_deleted : R.string.leaderboard_delete_failed,
                Toast.LENGTH_SHORT).show();
        leaderboardView.updateRecords(dao.getAllSorted());
    }

    /**
     * @brief 一局结束，切到排行榜页。
     * <p>
     * 回调来自绘制线程，必须切回主线程再改 View。用 {@code post} 而不是
     * {@code runOnUiThread}：这里明确知道用的是主线程 Looper 的 Handler，
     * 与页面生命周期无关，页面正在销毁时也不会丢消息。
     *
     * @param difficulty         难度
     * @param score              最终得分
     * @param achievementSummary 成就摘要
     */
    @Override
    public void onViewGlobal() {
        onViewGlobal(leaderboardDifficulty);
    }

    /**
     * @brief 打开全服总榜并定位到指定难度。
     *
     * @param difficulty 难度键，可以为 {@code null}
     */
    private void onViewGlobal(String difficulty) {
        Intent intent = new Intent(this, edu.hitsz.ui.OnlineLeaderboardActivity.class);
        intent.putExtra(edu.hitsz.ui.OnlineLeaderboardActivity.EXTRA_MODE, difficulty);
        startActivity(intent);
    }

    @Override
    public void onGameOver(String difficulty, int score, String achievementSummary) {
        // 来自绘制线程：必须切回主线程再改 View。
        mainHandler.post(() -> {
            // 联机局不跳排行榜：胜负要等双方都阵亡（或一方断线）由服务端裁决。
            if (battling) {
                onBattleGameOver(score);
                return;
            }
            if (challengeId != null && !challengeId.isEmpty()) {
                handleChallengeResult(score);
                // 挑战局结束后回挑战页，而不是本机难度榜：玩家刚打完挑战，
                // 最想知道的是「这一局在挑战榜上排第几、还剩几次」。
                returnToChallenge(score);
                return;
            }
            showLeaderboard(difficulty, achievementSummary);
        });

    }

    /**
     * @brief 挑战局结束：回到挑战页，并带着本局成绩。
     * <p>
     * 用 {@code FLAG_ACTIVITY_CLEAR_TOP} + {@code SINGLE_TOP}：挑战页还在返回栈里，
     * 回到它而不是新开一个，返回键才不会退回已经结束的对局。
     * <p>
     * 本局成绩通过 Intent 传过去，让挑战页直接显示「本局 X 分」，
     * 玩家不需要自己去榜单里找。
     *
     * @param score 本局得分
     */
    private void returnToChallenge(int score) {
        Intent intent = new Intent(this, ChallengeActivity.class);
        intent.putExtra(ChallengeActivity.EXTRA_RESULT_SCORE, score);
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        startActivity(intent);
        finish();
    }

    /**
     * @brief 结算特殊挑战：本机记成绩，再尝试上传。
     * <p>
     * 本机记录先写：即使上传失败（没网、令牌失效），玩家也能在挑战页看到
     * 自己的成绩，下次进页面刷新时还会再尝试同步。
     * <p>
     * 上传在后台线程完成，不阻塞排行榜页的展示。失败只记日志与偏好标记，
     * 不弹窗打扰——结算页已经显示了本局分数，上传失败属于次要信息。
     */
    private void handleChallengeResult(int score) {
        if (challengeResultHandled) {
            return;
        }
        challengeResultHandled = true;
        final String id = challengeId;
        String time = edu.hitsz.platform.LocalBestScores.now();
        boolean improved = ChallengeStore.recordBest(this, id, score, time);
        Log.i(TAG, "challenge " + id + " result " + score + " improved=" + improved);
        final int used = ChallengeStore.attempts(this, id);
        final String name = PlayerNameStore.load(this);
        new Thread(() -> {
            LeaderboardService service = new LeaderboardService(
                    new edu.hitsz.net.UrlConnectionTransport(),
                    edu.hitsz.net.UploadToken.value());
            NetResult<Challenge> challengeResult = service.loadChallenge(id);
            if (!challengeResult.isOk()) {
                Log.w(TAG, "challenge upload skipped: " + challengeResult.message);
                return;
            }
            NetResult<Boolean> uploaded = service.uploadChallenge(challengeResult.value, name,
                    score, time, used);
            ChallengeStore.setUploaded(MainActivity.this, id, uploaded.isOk());
            if (!uploaded.isOk()) {
                Log.w(TAG, "challenge upload failed: " + uploaded.message);
            }
        }, "challenge-upload").start();
    }

    // ***********************
    // 生命周期
    // ***********************

    /**
     * @brief 退到后台：停止推进与绘制。
     * <p>
     * 不停音频，因为 {@code BaseGame.surfaceDestroyed} 会处理挂起；这里只保证
     * 逻辑与绘制不空转耗电。注意调的是 {@code stop()} 而不是 {@code pause()}：
     * 切后台不是玩家主动暂停，回来时应当自动继续。
     */
    @Override
    protected void onPause() {
        super.onPause();
        // 退到后台时不推进逻辑也不绘制，避免空转耗电。
        if (currentGame != null) {
            currentGame.stop();
        }
        if (baseGame != null) {
            baseGame.stopDrawingThread();
        }
    }

    /**
     * @brief 回到前台：恢复推进。
     * <p>
     * {@code surfaceCreated} 会重新拉起绘制线程，这里只恢复“运行”标志。
     * 不动 {@code paused}：暂停中的对局回来后仍然是暂停的，这是玩家主动
     * 选择的状态，不该被生命周期覆盖。
     */
    @Override
    protected void onResume() {
        super.onResume();
        // 回到前台且仍停在游戏页时恢复循环：surfaceCreated 会重新拉起绘制线程。
        // 注意这里只恢复"运行"，不动 paused——暂停中的对局回来仍然是暂停的。
        if (currentGame != null && baseGame != null && !currentGame.isRunning()) {
            currentGame.start();
        }
    }

    /**
     * @brief 页面销毁：释放对局与音频。
     */
    @Override
    protected void onDestroy() {
        // 音频资源随 BaseGame 一起释放（见 stopCurrentGame）。
        stopCurrentGame();
        // 无论走哪条路径离开，都要把联机连接关掉，否则服务端会一直挂着一个
        // 已经没人用的房间，对端也收不到「对手已离开」。
        if (battleClient != null) {
            battleClient.close();
            battleClient = null;
        }
        // 房主模式的服务端线程也跑在本进程里，页面销毁时要一并停掉。
        stopHostServer();
        super.onDestroy();
    }

    /**
     * @brief 生成匹配父容器的布局参数。
     *
     * @return 宽高都匹配父容器的参数
     */
    private static FrameLayout.LayoutParams matchParent() {
        return new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
    }
}
