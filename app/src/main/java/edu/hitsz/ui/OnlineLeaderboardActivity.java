package edu.hitsz.ui;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import java.util.Map;

import edu.hitsz.R;
import edu.hitsz.application.PlayerNameRules;
import edu.hitsz.net.BestScore;
import edu.hitsz.net.GlobalLeaderboard;
import edu.hitsz.net.LeaderboardService;
import edu.hitsz.net.NetConfig;
import edu.hitsz.net.NetResult;
import edu.hitsz.net.NetStatus;
import edu.hitsz.platform.LocalBestScores;
import edu.hitsz.platform.PlayerNameStore;
import edu.hitsz.render.Sprite;
import edu.hitsz.application.ImageManager;

/**
 * @brief 全服排行榜页的 Controller。
 * <p>
 * 三件事：进入时异步拉榜、点「参与总榜排名」时上传三模式最好成绩、
 * 失败时给出可读的原因。所有网络调用都在后台线程，回主线程再改 View。
 * <p>
 * 为什么单独一个 Activity 而不是塞进 {@code MainActivity}：排行榜是独立页面，
 * 有自己的生命周期与返回栈；塞进游戏页会让那个已经 600 行的类再承担一份
 * 网络状态机。
 */
public class OnlineLeaderboardActivity extends Activity implements GlobalLeaderboardView.Listener {

    /** @brief 日志标签。 */
    private static final String TAG = "AircraftWar";

    /** @brief 主线程 Handler。 */
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    /** @brief 页面 View。 */
    private GlobalLeaderboardView view;
    /** @brief 网络服务。 */
    private LeaderboardService service;
    /** @brief 当前玩家名。 */
    private String playerName;
    /** @brief 是否正在请求，防止连点。 */
    private volatile boolean busy;

    /** @brief 指定初始模式的 Intent 参数名。 */
    public static final String EXTRA_MODE = "mode";

    /** @brief 上传后等待 CDN 生效的时间（毫秒）。 */
    private static final long CDN_SETTLE_MILLIS = 15000L;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 图片表由 MainActivity 初始化；从主界面进来时一定已经就绪，
        // 但从 adb 直接拉起本页时可能没初始化，这里补一次。
        if (ImageManager.getBackgroundImageForDifficulty("normal") == null) {
            ImageManager.init(new edu.hitsz.platform.DrawableSpriteLoader(this));
        }
        // 正常从主界面进来时 MainActivity 已经装好 SQLite 与存储目录；
        // 但本页也可能被 adb 直接拉起（调试与自动化测试），此时必须自己补一遍，
        // 否则 DAO 会回落到文件实现并尝试写进程工作目录（只读）而崩溃。
        edu.hitsz.dao.ScoreRecordDaoFactory.install(this);
        edu.hitsz.dao.ScoreStorage.setBaseDir(getFilesDir().toPath().resolve("scores"));
        playerName = PlayerNameStore.load(this);
        service = new LeaderboardService(new edu.hitsz.net.UrlConnectionTransport(),
                edu.hitsz.net.UploadToken.value());
        view = new GlobalLeaderboardView(this, this);
        // 从结算页进来时带上本局难度，直接定位到对应标签页。
        view.setMode(getIntent().getStringExtra(EXTRA_MODE));
        setContentView(view);
        view.setParticipate(true, getString(R.string.global_participate));
        reload();
    }

    /**
     * @brief 拉取全服榜单。
     */
    private void reload() {
        if (busy) {
            return;
        }
        busy = true;
        view.showLoading();
        final String name = playerName;
        new Thread(() -> {
            final NetResult<GlobalLeaderboard> result = service.loadGlobal(name);
            mainHandler.post(() -> {
                busy = false;
                if (result.isOk()) {
                    view.showData(result.value, result.message);
                } else {
                    view.showData(null, getString(R.string.global_load_failed, result.message));
                }
                view.setParticipate(service.canUpload(), getString(R.string.global_participate));
            });
        }, "global-leaderboard-load").start();
    }

    @Override
    public void onParticipate() {
        if (busy) {
            return;
        }
        if (!PlayerNameRules.isUsable(playerName)) {
            Toast.makeText(this, R.string.name_required_message, Toast.LENGTH_SHORT).show();
            return;
        }
        final Map<String, BestScore> best = LocalBestScores.read(playerName, NetConfig.MODES);
        if (best.isEmpty()) {
            Toast.makeText(this, R.string.global_upload_no_score, Toast.LENGTH_LONG).show();
            return;
        }
        busy = true;
        view.setUploading();
        new Thread(() -> {
            final NetResult<Boolean> result = service.uploadGlobal(playerName, best);
            final NetResult<GlobalLeaderboard> reloaded = result.isOk()
                    ? service.loadGlobal(playerName) : null;
            mainHandler.post(() -> {
                busy = false;
                view.setParticipate(service.canUpload(), getString(R.string.global_participate));
                if (result.isOk()) {
                    int partial = best.size() < NetConfig.MODES.size() ? R.string.global_upload_partial
                            : R.string.global_upload_ok;
                    Toast.makeText(OnlineLeaderboardActivity.this, partial, Toast.LENGTH_SHORT).show();
                    if (reloaded != null && reloaded.isOk()) {
                        view.showData(reloaded.value, getString(R.string.global_uploaded_waiting));
                    }
                    // CDN 有约一分钟延迟：稍后自动再拉一次，让刚上传的成绩出现。
                    mainHandler.postDelayed(this::reloadQuietly, CDN_SETTLE_MILLIS);
                } else {
                    Toast.makeText(OnlineLeaderboardActivity.this,
                            getString(R.string.global_upload_failed, result.message),
                            Toast.LENGTH_LONG).show();
                    view.setStatus(getString(R.string.global_upload_failed, result.message));
                }
            });
        }, "global-leaderboard-upload").start();
    }

    @Override
    public void onRefresh() {
        reload();
    }

    /**
     * @brief 静默刷新：不显示加载态，失败也不弹提示。
     * <p>
     * 只用于上传之后的自动补拉。用户此时已经看到「已上传」的反馈，
     * 再弹一次失败提示只会让人误以为上传没成功。
     */
    private void reloadQuietly() {
        final String name = playerName;
        new Thread(() -> {
            final NetResult<GlobalLeaderboard> result = service.loadGlobal(name);
            mainHandler.post(() -> {
                if (result.isOk()) {
                    view.showData(result.value, result.message);
                }
            });
        }, "global-leaderboard-refresh").start();
    }

    @Override
    public void onBack() {
        finish();
    }

    @Override
    public void onModeSelected(String mode) {
        // 数据已经全在内存里，切标签不需要再请求。
    }

}
