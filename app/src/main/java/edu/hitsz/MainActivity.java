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
import android.widget.Toast;

import edu.hitsz.application.Game;
import edu.hitsz.application.GameFactory;
import edu.hitsz.application.ImageManager;
import edu.hitsz.aircraft.HeroAircraft;
import edu.hitsz.basic.World;
import edu.hitsz.dao.ScoreRecord;
import edu.hitsz.dao.ScoreRecordDao;
import edu.hitsz.dao.ScoreRecordDaoFactory;
import edu.hitsz.dao.ScoreStorage;
import edu.hitsz.platform.DeveloperModeStore;
import edu.hitsz.platform.DrawableSpriteLoader;
import edu.hitsz.platform.ChallengeStore;
import edu.hitsz.platform.PlayerNameStore;
import edu.hitsz.ui.BaseGame;
import edu.hitsz.ui.DifficultyActivity;
import edu.hitsz.ui.ChallengeActivity;
import edu.hitsz.ui.LeaderboardView;
import edu.hitsz.net.Challenge;
import edu.hitsz.net.LeaderboardService;
import edu.hitsz.net.NetResult;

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
        LeaderboardView.Listener, BaseGame.Host {

    /** @brief 日志标签。 */
    private static final String TAG = "AircraftWar";

    /** @brief 偏好文件名，与用户名、开发者开关共用。 */
    private static final String PREFS_NAME = PlayerNameStore.PREFS_NAME;
    /** @brief 静音开关在偏好文件里的键。 */
    private static final String PREF_MUTED = "music_muted";
    /** @brief 旧版记录（用户名固定 "Player"）只清一次，避免每次启动误删新记录。 */
    private static final String PREF_LEGACY_CLEARED = "legacy_scores_cleared";
    /** @brief 静音时图标调暗到这个 alpha，配合斜杠图标表示“已关闭”。 */
    private static final int ICON_ALPHA_MUTED = 110;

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
        World.fitToScreen(metrics.widthPixels, metrics.heightPixels - hudHeight);
        Log.i(TAG, "world fitted: " + World.WIDTH + "x" + World.HEIGHT
                + " for screen " + metrics.widthPixels + "x" + metrics.heightPixels
                + " hud=" + hudHeight);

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
        stopCurrentGame();
        root.removeAllViews();

        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);

        int hudHeight = getResources().getDimensionPixelSize(R.dimen.hud_height);
        View hud = getLayoutInflater().inflate(R.layout.hud_bar, column, false);
        pauseButton = hud.findViewById(R.id.hud_pause);
        musicButton = hud.findViewById(R.id.hud_music);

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
        Log.i(TAG, "game started: " + difficulty);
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
     */
    @Override
    public void onFrame() {
        Game game = currentGame;
        if (game != null) {
            game.tick();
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
     * @brief 排行榜「＋ 添加记录」被点击。
     * <p>
     * 写库与重新查询都在 Controller 侧，写成功后把新列表交回 View 刷新
     * （Adapter 的 {@code notifyDataSetChanged} 在 View 内）。
     * <p>
     * 这里的分数是玩家手工输入的，不是本局成绩，因此直接构造
     * {@link ScoreRecord#ofNow(String, int)}。
     *
     * @param playerName 已清洗的玩家名
     * @param score      已校验的分数
     */
    @Override
    public void onAddRequested(String playerName, int score) {
        if (leaderboardView == null || leaderboardDifficulty == null) {
            return;
        }
        ScoreRecordDao dao = ScoreRecordDaoFactory.create(leaderboardDifficulty);
        dao.add(ScoreRecord.ofNow(playerName, score));
        Toast.makeText(this, R.string.leaderboard_add_done, Toast.LENGTH_SHORT).show();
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
            if (challengeId != null && !challengeId.isEmpty()) {
                handleChallengeResult(score);
                showLeaderboard(difficulty, achievementSummary);
                return;
            }
            showLeaderboard(difficulty, achievementSummary);
        });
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
