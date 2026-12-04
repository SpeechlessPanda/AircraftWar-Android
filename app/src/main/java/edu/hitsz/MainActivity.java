package edu.hitsz;

import android.app.Activity;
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
import edu.hitsz.platform.PlayerNameStore;
import edu.hitsz.ui.BaseGame;
import edu.hitsz.ui.DifficultyActivity;
import edu.hitsz.ui.LeaderboardView;

import java.util.List;

/**
 * 游戏与排行榜的宿主 Activity。难度页已独立为 {@link DifficultyActivity}，
 * 本类由它通过 Intent 启动，并接住传来的难度字符串。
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
 * {@link BaseGame} 只通过 {@link BaseGame.Host} 把"该走一帧了"和触摸坐标交回本类，
 * 由本类调 {@code Game.tick()} / {@code moveHeroTo()}；排行榜数据也由本类查询后
 * 再传给 {@code LeaderboardView}。
 */
public class MainActivity extends Activity implements Game.GameOverListener,
        LeaderboardView.Listener, BaseGame.Host {

    private static final String TAG = "AircraftWar";

    private static final String PREFS_NAME = PlayerNameStore.PREFS_NAME;
    private static final String PREF_MUTED = "music_muted";
    /** 旧版记录（用户名固定 "Player"）只清一次，避免每次启动误删新记录。 */
    private static final String PREF_LEGACY_CLEARED = "legacy_scores_cleared";
    /** 静音时图标调暗到这个 alpha，配合斜杠图标表示"已关闭"。 */
    private static final int ICON_ALPHA_MUTED = 110;

    private FrameLayout root;
    private BaseGame baseGame;
    private volatile Game currentGame;

    /** 静音状态：由 Controller 持有，开新局时下发给 BaseGame，并写入偏好。 */
    private boolean muted;

    /** 拖动状态：按下时记录“手指与飞机中心”的偏移，移动时按偏移换算目标位置。 */
    private boolean dragging;
    private int dragOffsetX;
    private int dragOffsetY;

    /** 排行榜页当前实例；删除记录后由 Controller 重新查询并把新列表传回去。 */
    private LeaderboardView leaderboardView;
    private String leaderboardDifficulty;

    private ImageView pauseButton;
    private ImageView musicButton;
    private View pauseLayer;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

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
        startGame(requestedDifficulty);
    }

    // ***********************
    // 页面切换（全部在主线程）
    // ***********************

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
        column.addView(gameArea, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(column, matchParent());

        bindHud();

        currentGame = GameFactory.create(difficulty, PlayerNameStore.load(this), this,
                DeveloperModeStore.isEnabled(this));
        baseGame.setGame(currentGame);
        // 绘制线程在 surfaceCreated 里启动，游戏逻辑随 tick() 一起推进。
        currentGame.start();
        Log.i(TAG, "game started: " + difficulty);
    }

    private void showLeaderboard(String difficulty, String achievementSummary) {
        stopCurrentGame();
        root.removeAllViews();
        leaderboardDifficulty = difficulty;
        leaderboardView = new LeaderboardView(this, this);
        root.addView(leaderboardView, matchParent());
        // 成绩已在 Game 阵亡时写入。查询由 Controller 发起，View 只接收结果（MVC 第③④步）。
        leaderboardView.show(difficulty, queryRecords(difficulty), achievementSummary);
    }

    private static List<ScoreRecord> queryRecords(String difficulty) {
        return ScoreRecordDaoFactory.create(difficulty).getAllSorted();
    }

    /**
     * 旧版记录的用户名是固定的 "Player"，与新版用户自己设置的名字语义不同。
     * 只清一次：清完置位，之后不再执行，否则会把新记录也删掉。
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

    private void bindHud() {
        pauseButton.setOnClickListener(v -> togglePause());
        musicButton.setOnClickListener(v -> toggleMusic());
        pauseLayer.findViewById(R.id.pause_resume).setOnClickListener(v -> togglePause());
        pauseLayer.findViewById(R.id.pause_menu).setOnClickListener(v -> onBackToMenu());
        refreshHudIcons();
    }

    /**
     * 暂停 / 继续。暂停时按钮图标换成播放三角并变亮，表示"处于暂停态、点它继续"。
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
     * 绘制线程每帧回调一次。Model 的推进只在这里发生，View 不直接调 tick()。
     */
    @Override
    public void onFrame() {
        Game game = currentGame;
        if (game != null) {
            game.tick();
        }
    }

    /**
     * 手指按下：只记录“手指与飞机中心”的偏移，<b>不移动飞机</b>。
     * 这样轻点屏幕不会让飞机瞬移，按住拖动才跟手。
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
     * 手指拖动：目标位置 = 手指位置 + 按下时的偏移。
     * 夹边界时按飞机半宽计算，避免贴边时半个机身跑出世界。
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

    @Override
    public void onTouchUp() {
        dragging = false;
    }

    /** 把值夹到 [min, max]；min > max 时取两者中点（飞机比世界还大的极端情况）。 */
    private static int clamp(int value, int min, int max) {
        if (min > max) {
            return (min + max) / 2;
        }
        return Math.max(min, Math.min(max, value));
    }

    /**
     * 排行榜行内 × 被点击。删除与重新查询都在 Controller 侧完成，
     * 再把新列表交回 View 刷新（View 不持有 DAO）。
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
     * 排行榜「＋ 添加记录」被点击。写库与重新查询都在 Controller 侧，
     * 写成功后把新列表交回 View 刷新（Adapter 的 notifyDataSetChanged 在 View 内）。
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

    @Override
    public void onGameOver(String difficulty, int score, String achievementSummary) {
        // 来自绘制线程：必须切回主线程再改 View。
        mainHandler.post(() -> showLeaderboard(difficulty, achievementSummary));
    }

    // ***********************
    // 生命周期
    // ***********************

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

    @Override
    protected void onResume() {
        super.onResume();
        // 回到前台且仍停在游戏页时恢复循环：surfaceCreated 会重新拉起绘制线程。
        // 注意这里只恢复"运行"，不动 paused——暂停中的对局回来仍然是暂停的。
        if (currentGame != null && baseGame != null && !currentGame.isRunning()) {
            currentGame.start();
        }
    }

    @Override
    protected void onDestroy() {
        // 音频资源随 BaseGame 一起释放（见 stopCurrentGame）。
        stopCurrentGame();
        super.onDestroy();
    }

    private static FrameLayout.LayoutParams matchParent() {
        return new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
    }
}
