package edu.hitsz.ui;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import java.util.List;

import edu.hitsz.MainActivity;
import edu.hitsz.R;
import edu.hitsz.application.ImageManager;
import edu.hitsz.application.PlayerNameRules;
import edu.hitsz.net.BestScore;
import edu.hitsz.net.Challenge;
import edu.hitsz.net.ChallengeIndex;
import edu.hitsz.net.GlobalLeaderboard;
import edu.hitsz.net.LeaderboardService;
import edu.hitsz.net.NetConfig;
import edu.hitsz.net.NetResult;
import edu.hitsz.platform.ChallengeStore;
import edu.hitsz.platform.DrawableSpriteLoader;
import edu.hitsz.platform.PlayerNameStore;

/**
 * @brief 特殊挑战页的 Controller：拉取挑战、展示次数、开始对局、上传成绩。
 * <p>
 * 次数规则在这里集中实现：
 * <ul>
 *   <li>进页面时读本机次数，再尝试用远端分片里的次数合并（取较大值），
 *       防止重装应用或换设备刷次数。</li>
 *   <li>点「开始挑战」先在本地扣一次并落盘，再开对局。哪怕接下来崩溃，
 *       也不会白白多出一次机会。</li>
 *   <li>次数用尽后按钮变成「查看榜单」，仍然能看到自己的成绩与全服排名，
 *       不会把页面变成死路。</li>
 * </ul>
 * <p>
 * 没有新挑战时的回落：索引里的 {@code latest} 指向哪个就用哪个；索引为空
 * 才提示「还没有挑战」。这样即使发布脚本几天没跑，玩家仍能挑战当前最新的一期。
 */
public class ChallengeActivity extends Activity {

    /** @brief 日志标签。 */
    private static final String TAG = "AircraftWar";
    /** @brief 传给 {@code MainActivity} 的额外键：挑战标识。 */
    public static final String EXTRA_CHALLENGE_ID = "edu.hitsz.extra.CHALLENGE_ID";
    /** @brief 传给 {@code MainActivity} 的额外键：随机种子。 */
    public static final String EXTRA_CHALLENGE_SEED = "edu.hitsz.extra.CHALLENGE_SEED";
    /** @brief 传给 {@code MainActivity} 的额外键：补给系数。 */
    public static final String EXTRA_CHALLENGE_SUPPLY = "edu.hitsz.extra.CHALLENGE_SUPPLY";

    /**
     * @brief 本局得分，由对局结束后回传。
     * <p>
     * 没有这个值时表示「从主界面正常进入」，页面不显示本局成绩行。
     */
    public static final String EXTRA_RESULT_SCORE = "edu.hitsz.extra.CHALLENGE_RESULT_SCORE";

    /** @brief 主线程 Handler。 */
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    /** @brief 页面 View。 */
    private ChallengeView view;
    /** @brief 网络服务。 */
    private LeaderboardService service;
    /** @brief 当前玩家名。 */
    private String playerName;
    /** @brief 当前挑战，拉取完成前为 {@code null}。 */
    private Challenge challenge;
    /** @brief 是否正在请求。 */
    private volatile boolean busy;
    /** @brief 本局得分，{@code -1} 表示本次进入不是刚打完一局。 */
    private int lastResultScore = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (ImageManager.getBackgroundImageForDifficulty("hard") == null) {
            ImageManager.init(new DrawableSpriteLoader(this));
        }
        // 同 OnlineLeaderboardActivity：被 adb 直接拉起时补装存储，避免回落到只读目录。
        edu.hitsz.dao.ScoreRecordDaoFactory.install(this);
        edu.hitsz.dao.ScoreStorage.setBaseDir(getFilesDir().toPath().resolve("scores"));
        playerName = PlayerNameStore.load(this);
        service = new LeaderboardService(new edu.hitsz.net.UrlConnectionTransport(),
                edu.hitsz.net.UploadToken.value());
        view = new ChallengeView(this, new Callbacks());
        setContentView(view);
        view.showLoading();
        applyResultFromIntent();
        loadChallenge();
    }

    /**
     * @brief 对局结束回到本页时接收本局成绩。
     * <p>
     * 页面栈里挑战页还在，所以走 {@code onNewIntent} 而不是重建。收到成绩后
     * 更新一次次数与榜单，玩家立刻能看到「本局 X 分」和最新名次。
     *
     * @param intent 新的 Intent
     */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        applyResultFromIntent();
    }

    /**
     * @brief 读 Intent 里的本局成绩并展示。
     */
    private void applyResultFromIntent() {
        Intent intent = getIntent();
        if (intent == null || !intent.hasExtra(EXTRA_RESULT_SCORE)) {
            return;
        }
        int score = intent.getIntExtra(EXTRA_RESULT_SCORE, -1);
        intent.removeExtra(EXTRA_RESULT_SCORE);
        if (score < 0) {
            return;
        }
        lastResultScore = score;
        view.showLastResult(score);
        if (challenge != null) {
            renderAttempts();
            loadBoard();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 从对局回到本页时刷新次数与成绩。
        if (challenge != null) {
            renderAttempts();
            loadBoard();
        }
    }

    /**
     * @brief 拉取索引 + 挑战定义。
     */
    private void loadChallenge() {
        busy = true;
        new Thread(() -> {
            NetResult<ChallengeIndex> indexResult = service.loadIndex();
            Challenge loaded = null;
            String message = "";
            if (!indexResult.isOk()) {
                message = indexResult.message;
            } else if (!indexResult.value.hasChallenge()) {
                message = getString(R.string.challenge_none);
            } else {
                NetResult<Challenge> challengeResult = service.loadChallenge(indexResult.value.latest());
                if (challengeResult.isOk()) {
                    loaded = challengeResult.value;
                } else {
                    message = challengeResult.message;
                }
            }
            // 次数也在后台线程读：Android 禁止主线程做网络请求。
            Integer remote = loaded == null ? null : service.loadAttempts(loaded, playerName);
            final Challenge resolved = loaded;
            final String failure = message;
            final Integer remoteAttempts = remote;
            mainHandler.post(() -> {
                busy = false;
                challenge = resolved;
                if (resolved == null) {
                    view.showNoChallenge(failure);
                    return;
                }
                // 远端次数与本机次数合并：取较大值，重装应用不会凭空恢复次数。
                int merged = edu.hitsz.application.ChallengeRules.mergeAttempts(
                        ChallengeStore.attempts(ChallengeActivity.this, resolved.id()),
                        remoteAttempts, resolved.maxAttempts());
                ChallengeStore.setAttempts(ChallengeActivity.this, resolved.id(), merged);
                view.showChallenge(resolved);
                renderAttempts();
                if (lastResultScore >= 0) {
                    view.showLastResult(lastResultScore);
                }
                loadBoard();
                // 上次可能因为断网/令牌失效没传上去，进页面补一次。
                retryPendingUpload(resolved);
            });
        }, "challenge-load").start();
    }

    /**
     * @brief 拉取挑战榜单。
     */
    private void loadBoard() {
        final Challenge current = challenge;
        if (current == null) {
            return;
        }
        view.showBoardLoading();
        new Thread(() -> {
            final NetResult<GlobalLeaderboard> result = service.loadChallengeBoard(current, playerName);
            mainHandler.post(() -> {
                if (result.isOk()) {
                    view.showBoard(result.value, result.message);
                } else {
                    view.showBoard(null, getString(R.string.global_load_failed, result.message));
                }
            });
        }, "challenge-board").start();
    }

    /**
     * @brief 补传上一次未成功的成绩。
     * <p>
     * 只在「有成绩且标记未上传」时执行，避免每次进页面都写一次远端。
     * 上传成功会清掉标记，失败则保持未上传状态，下次进页面再试。
     *
     * @param current 当前挑战
     */
    private void retryPendingUpload(Challenge current) {
        final int best = ChallengeStore.best(this, current.id());
        if (!edu.hitsz.application.ChallengeRules.needsUpload(
                best, ChallengeStore.isUploaded(this, current.id()))) {
            return;
        }
        final String name = playerName;
        final int used = ChallengeStore.attempts(this, current.id());
        final String time = ChallengeStore.bestTime(this, current.id());
        new Thread(() -> {
            NetResult<Boolean> uploaded = service.uploadChallenge(current, name, best, time, used);
            if (uploaded.isOk()) {
                ChallengeStore.setUploaded(ChallengeActivity.this, current.id(), true);
                mainHandler.post(ChallengeActivity.this::loadBoard);
            }
        }, "challenge-retry-upload").start();
    }

    /**
     * @brief 按当前次数刷新按钮与提示。
     */
    private void renderAttempts() {
        if (challenge == null) {
            return;
        }
        int used = ChallengeStore.attempts(this, challenge.id());
        int best = ChallengeStore.best(this, challenge.id());
        view.renderAttempts(used, challenge.maxAttempts(), best);
    }

    /**
     * @brief 开始一局挑战：先扣次数再开对局。
     */
    private void startChallenge() {
        if (challenge == null || busy) {
            return;
        }
        if (!PlayerNameRules.isUsable(playerName)) {
            Toast.makeText(this, R.string.name_required_message, Toast.LENGTH_SHORT).show();
            return;
        }
        int used = ChallengeStore.attempts(this, challenge.id());
        if (!edu.hitsz.application.ChallengeRules.canStart(used, challenge.maxAttempts())) {
            renderAttempts();
            return;
        }
        ChallengeStore.consumeAttempt(this, challenge.id());
        Toast.makeText(this, R.string.challenge_consumed, Toast.LENGTH_SHORT).show();
        Intent intent = new Intent(this, MainActivity.class);
        intent.putExtra(DifficultyActivity.EXTRA_DIFFICULTY, challenge.difficulty());
        intent.putExtra(EXTRA_CHALLENGE_ID, challenge.id());
        intent.putExtra(EXTRA_CHALLENGE_SEED, challenge.seed());
        intent.putExtra(EXTRA_CHALLENGE_SUPPLY, challenge.supplyMultiplier());
        startActivity(intent);
        finish();
    }

    /**
     * @brief 页面回调实现。
     */
    private final class Callbacks implements ChallengeView.Listener {
        @Override
        public void onAction() {
            if (challenge == null) {
                return;
            }
            if (ChallengeStore.attempts(ChallengeActivity.this, challenge.id())
                    >= challenge.maxAttempts()) {
                loadBoard();
            } else {
                startChallenge();
            }
        }

        @Override
        public void onRefresh() {
            loadBoard();
        }

        @Override
        public void onBack() {
            finish();
        }

        @Override
        public void onShowRules() {
            // 挑战还没加载出来时不能静默无反应：玩家分不清是按钮坏了还是没数据。
            if (challenge == null) {
                Toast.makeText(ChallengeActivity.this, R.string.challenge_rules_unavailable,
                        Toast.LENGTH_SHORT).show();
                return;
            }
            view.showRules(challenge);
        }

        @Override
        public void onCloseRules() {
            view.hideRules();
        }
    }
}
