package edu.hitsz.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Insets;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.text.InputType;
import android.util.Log;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.Toast;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import edu.hitsz.R;
import edu.hitsz.application.PlayerNameRules;
import edu.hitsz.dao.FriendStore;
import edu.hitsz.dao.ScoreRecord;
import edu.hitsz.dao.ScoreRecordDaoFactory;
import edu.hitsz.dao.ScoreStorage;
import edu.hitsz.friend.FriendProtocol;
import edu.hitsz.friend.FriendScore;
import edu.hitsz.friend.FriendSyncService;
import edu.hitsz.platform.DeviceIdentity;
import edu.hitsz.platform.LanAddress;
import edu.hitsz.platform.LanDiscovery;
import edu.hitsz.platform.PlayerNameStore;

/**
 * @brief 好友页的 Controller：起停同步服务、把网络回调转成视图更新。
 * <p>
 * 职责边界与项目其他页面一致：Activity 是 Controller，{@link FriendView} 只显示，
 * 网络与存储在 {@code friend/} 与 {@code dao/} 里。
 * <p>
 * 一次页面生命周期就是一次"在线窗口"：进入时开始搜索与监听，离开时全部停掉。
 * 所以好友之间的成绩同步只在双方都开着这一页时发生——这是"不保活"的必然结果，
 * 没连上的部分由下次打开时全量交换补齐。
 */
public class FriendActivity extends Activity implements FriendView.Listener {

    private static final String TAG = "AircraftWar";

    /** @brief 校验码位数，与协议和输入框的限制保持一致。 */
    private static final int CODE_LENGTH = 4;

    /** @brief 主线程 Handler：网络回调都要靠它回到界面线程。 */
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    /** @brief 广播里发现的设备，key 是设备标识。 */
    private final Map<String, PeerEntry> peers = new LinkedHashMap<>();

    private FriendView view;
    private FriendStore store;
    private LanDiscovery discovery;
    private FriendSyncService syncService;

    private String deviceId = "";
    private String nickname = "";
    private String checkCode = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 好友页可能被 adb 直接拉起，这时上游没装过 DAO 工厂，会回落到文件实现并写崩溃。
        ScoreRecordDaoFactory.install(this);
        ScoreStorage.setBaseDir(getFilesDir().toPath().resolve("scores"));
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        // 全屏主题下窗口会盖住状态栏与挖孔区，系统不再替我们让位；
        // 关掉默认的 decor fits，改由本页自己按 inset 留白（见 applySafeInsets）。
        getWindow().setDecorFitsSystemWindows(false);

        deviceId = DeviceIdentity.id(this);
        nickname = usableName();
        checkCode = randomCode();

        store = new FriendStore(this);
        view = new FriendView(this, this);
        view.setCode(checkCode);
        setContentView(view);
        applySafeInsets();
        showLocalAddress();

        discovery = new LanDiscovery(this);
        syncService = new FriendSyncService(deviceId, nickname, checkCode, store,
                this::loadMyScores, discovery, syncListener);
        try {
            syncService.start(FriendSyncService.PORT);
            Log.i(TAG, "friend service started on " + FriendSyncService.PORT);
        } catch (IOException e) {
            Log.w(TAG, "friend service start failed: " + e.getMessage());
            view.setStatus(getString(R.string.friend_port_busy));
        }
        refreshCurrentTab();
    }

    @Override
    protected void onDestroy() {
        if (syncService != null) {
            syncService.stop();
            syncService = null;
        }
        view = null;
        super.onDestroy();
    }

    // ***********************
    // FriendView.Listener：用户意图
    // ***********************

    /**
     * @brief 切标签：发现页列设备，三个难度页列好友榜。
     *
     * @param tab 标签
     */
    @Override
    public void onTabChanged(String tab) {
        refreshCurrentTab();
    }

    /**
     * @brief 点了发现列表里的某台设备，主动连它。
     * <p>
     * 正常情况下由设备 ID 字典序小的一方自动发起；这里允许用户手动触发，
     * 重复连接没有副作用——双方各自交换、合并，结果是幂等的。
     *
     * @param peerDeviceId 对方设备标识
     * @param peerName     对方昵称
     * @param host         对方地址
     */
    @Override
    public void onConnectPeer(String peerDeviceId, String peerName, String host) {
        if (host == null || host.isEmpty()) {
            return;
        }
        // 已是好友：直接同步，不再要校验码——与「进页面自动同步」保持同一套规则，
        // 否则会出现「自动同步不要码、手动点一下反而要码」的矛盾。
        if (store != null && store.find(peerDeviceId) != null) {
            if (view != null) {
                view.setStatus(getString(R.string.friend_connecting,
                        peerName.isEmpty() ? host : peerName));
            }
            if (syncService != null) {
                syncService.connectTo(host, FriendSyncService.PORT, "");
            }
            return;
        }
        promptPeerCodeThenConnect(host, peerName);
    }

    /**
     * @brief 底部「连接」：用输入框里的地址连（发现失败时的兜底）。
     *
     * @param address 对方地址
     */
    @Override
    public void onConnectAddress(String address) {
        promptPeerCodeThenConnect(address, "");
    }

    /**
     * @brief 长按好友榜某行，确认后删除。
     * <p>
     * 删除不可撤销，所以必须二次确认；同时告诉用户上限——对方的历史分也会一起清掉。
     *
     * @param peerDeviceId 对方设备标识
     */
    @Override
    public void onDeleteFriend(String peerDeviceId) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.friend_delete_title)
                .setMessage(R.string.friend_delete_message)
                .setPositiveButton(R.string.friend_delete_confirm, (dialog, which) -> {
                    store.delete(peerDeviceId);
                    peers.remove(peerDeviceId);
                    refreshCurrentTab();
                })
                .setNegativeButton(R.string.friend_delete_cancel, null)
                .show();
    }

    // ***********************
    // 同步回调（网络线程 → 主线程）
    // ***********************

    private final FriendSyncService.Listener syncListener = new FriendSyncService.Listener() {

        @Override
        public void onSynced(final String peerDeviceId, final String peerName) {
            mainHandler.post(() -> {
                if (view == null) {
                    return;
                }
                view.setStatus(getString(R.string.friend_synced, peerName));
                refreshCurrentTab();
            });
        }

        @Override
        public void onRejected(final String peerDeviceId, final String error) {
            mainHandler.post(() -> {
                if (view != null) {
                    view.setStatus(getString(R.string.friend_rejected));
                }
            });
        }

        @Override
        public void onFailed(final String message) {
            mainHandler.post(() -> {
                if (view != null) {
                    view.setStatus(getString(R.string.friend_failed, message));
                }
            });
        }

        @Override
        public void onPeerFound(final String peerDeviceId, final String peerName, final String host) {
            mainHandler.post(() -> {
                peers.put(peerDeviceId, new PeerEntry(peerDeviceId, peerName, host));
                refreshCurrentTab();
            });
        }

        @Override
        public void onDiscoveryProgress(final String stage) {
            // 这串状态是排查「搜不到人」的唯一线索：能看出卡在注册、搜索、
            // 发现服务还是解析地址哪一步。失败时它会被错误文案覆盖，属于预期。
            mainHandler.post(() -> {
                if (view != null) {
                    view.setStatus(stage);
                }
            });
        }
    };

    // ***********************
    // 内部
    // ***********************

    /**
     * @brief 按 inset 给页面留出顶部安全区与会话键盘空间。
     * <p>
     * 本页用 {@code Theme.Material.NoActionBar.Fullscreen}，窗口铺满整个屏幕，
     * 不处理 inset 会有两个可见问题：
     * <ol>
     *   <li>标题钻到前置摄像头的挖孔底下，露不出来；</li>
     *   <li>底部输入框被软键盘顶住，一边打字一边看不见自己打了什么。</li>
     * </ol>
     * 顶部取「状态栏」与「挖孔」两者较大值；底部取「导航栏」与「软键盘」较大值
     * ——键盘收起时退回导航栏高度，收起/弹出切换时不会跳动。
     */
    private void applySafeInsets() {
        view.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
            Insets cutout = insets.getInsets(WindowInsets.Type.displayCutout());
            Insets ime = insets.getInsets(WindowInsets.Type.ime());
            view.applySafeInsets(Math.max(bars.top, cutout.top),
                    Math.max(bars.bottom, ime.bottom));
            return insets;
        });
        view.requestApplyInsets();
    }

    /**
     * @brief 弹框让用户输入「对方屏幕上的四位校验码」，输对才发起连接。
     * <p>
     * 为什么必须走这一步：握手协议里 {@code hello} 带的是<b>对方的</b>校验码，
     * 对端会拿它和自己的码比对，比对通过才建好友。所以这里不给输入框，
     * 连接请求发出去必然被判 {@code bad_code}——表现就是"提示校验码不对，
     * 但找不到输入的地方"。
     * <p>
     * 弹框而不是在页面上常驻一个输入框：这个码是"这一次连接"的一次性凭据，
     * 连完就没用了，常驻会让人以为要一直留着。
     *
     * @param host     对方地址
     * @param peerName 对方昵称，可为空（手输地址时不知道名字）
     */
    private void promptPeerCodeThenConnect(final String host, final String peerName) {
        if (syncService == null || host == null || host.isEmpty()) {
            return;
        }
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setMaxLines(1);
        input.setHint(R.string.friend_code_peer_hint);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(CODE_LENGTH)});

        // 包一层容器给留白：直接把 EditText 交给 setView 会紧贴对话框边缘。
        int pad = Math.round(getResources().getDisplayMetrics().density * 20);
        FrameLayout box = new FrameLayout(this);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(input, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(this)
                .setTitle(R.string.friend_code_peer_title)
                .setMessage(R.string.friend_code_peer_message)
                .setView(box)
                .setPositiveButton(R.string.friend_code_peer_confirm, (dialog, which) -> {
                    String code = input.getText().toString().trim();
                    if (code.length() != CODE_LENGTH) {
                        Toast.makeText(this, R.string.friend_code_peer_invalid,
                                Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (view != null) {
                        view.setStatus(getString(R.string.friend_connecting,
                                peerName.isEmpty() ? host : peerName));
                    }
                    syncService.connectTo(host, FriendSyncService.PORT, code);
                })
                .setNegativeButton(R.string.friend_delete_cancel, null)
                .show();
    }

    /**
     * @brief 显示本机局域网地址，供对方在「发现」不到时手动输入。
     * <p>
     * 探测本身是读网卡列表，耗时在毫秒级，放主线程即可。
     * 同时把全部私网地址打进日志：万一挑错了网卡（比如显示成移动数据的地址），
     * 从日志一眼就能看出机器上到底有几张网卡。
     */
    private void showLocalAddress() {
        String ip = LanAddress.detect();
        if (view != null) {
            view.setLocalAddress(ip);
        }
        Log.i(TAG, "local addresses=" + LanAddress.detectAll() + " chosen=" + ip);
    }

    /**
     * @brief 按当前标签重画列表。
     */
    private void refreshCurrentTab() {
        if (view == null) {
            return;
        }
        String tab = view.selectedTab();
        if (FriendView.TAB_DISCOVER.equals(tab)) {
            List<FriendView.Row> rows = new ArrayList<>();
            for (PeerEntry peer : peers.values()) {
                rows.add(FriendView.Row.peer(peer.deviceId, peer.nickname, peer.host,
                        store.find(peer.deviceId) != null));
            }
            view.showPeers(rows);
            return;
        }
        List<LeaderRow> all = new ArrayList<>();
        for (FriendStore.RankRow row : store.rankingOf(tab)) {
            // 好友表里理论上不会有自己；万一有（比如手动改库），跳过以免榜上出现两条我。
            if (deviceId.equals(row.deviceId())) {
                continue;
            }
            all.add(new LeaderRow(row.deviceId(), row.nickname(), row.score(),
                    row.achievedAt(), row.lastSync(), false));
        }
        // 把自己也放进来：好友榜的用途是"和同学比"，看不到自己的名次等于没比。
        ScoreRecord mine = topScoreOf(tab);
        if (mine != null) {
            all.add(new LeaderRow(deviceId, nickname, mine.getScore(),
                    mine.getFormattedTime(), "", true));
        }
        // 与 rankingOf 的 SQL 保持同一套排序：分数高的在前，同分先达成的在前。
        // 两边规则不一致会出现"我的分一样却排在后面"这种没法解释的错位。
        all.sort((a, b) -> a.score != b.score
                ? Integer.compare(b.score, a.score)
                : a.achievedAt.compareTo(b.achievedAt));

        List<FriendView.Row> rows = new ArrayList<>();
        int index = 1;
        for (LeaderRow row : all) {
            rows.add(row.self
                    ? FriendView.Row.selfRank(index, row.deviceId, row.nickname,
                            row.score, row.achievedAt)
                    : FriendView.Row.rank(index, row.deviceId, row.nickname,
                            row.score, row.achievedAt, row.syncAt));
            index++;
        }
        view.showRank(tab, rows);
    }

    /**
     * @brief 读本机三个模式的历史最高分，作为要交换出去的快照。
     * <p>
     * 直接复用排行榜的 DAO：每个难度取已排序的第一条。不新开存储——
     * 成绩本来就在那儿，复制一份只会多一处不同步的地方。
     *
     * @return 最多三条快照
     */
    private List<FriendScore> loadMyScores() {
        List<FriendScore> scores = new ArrayList<>();
        for (String mode : FriendProtocol.MODES) {
            ScoreRecord top = topScoreOf(mode);
            if (top == null) {
                continue;
            }
            scores.add(new FriendScore(mode, top.getScore(), top.getFormattedTime()));
        }
        return scores;
    }

    /**
     * @brief 本机某个难度的历史最高分。
     * <p>
     * {@code getAllSorted()} 已按「分数降序、同分时间升序」排好，取第一条即可。
     * 抽出来是因为两处都要用：一是发给好友的快照，二是好友榜里自己那一行。
     *
     * @param mode 难度键
     * @return 最高分记录；该难度还没打过时为 {@code null}
     */
    private ScoreRecord topScoreOf(String mode) {
        List<ScoreRecord> records = ScoreRecordDaoFactory.create(mode).getAllSorted();
        return records.isEmpty() ? null : records.get(0);
    }

    private String usableName() {
        String name = PlayerNameStore.load(this);
        return PlayerNameRules.isUsable(name) ? name : "玩家";
    }

    /**
     * @brief 生成四位校验码：每次进页面重新生成，离开即作废。
     *
     * @return 四位数字字符串
     */
    private static String randomCode() {
        return String.format(Locale.CHINA, "%04d", new SecureRandom().nextInt(10000));
    }

    /**
     * @brief 排榜用的中间行：好友的一行或我自己的一行。
     * <p>
     * 单独一个类而不是复用 {@code FriendStore.RankRow}，因为那个类只代表"好友的分"，
     * 而榜上要混入自己这一条；它的构造器也不是公开的，界面层造不出来。
     */
    private static final class LeaderRow {

        private final String deviceId;
        private final String nickname;
        private final int score;
        private final String achievedAt;
        private final String syncAt;
        private final boolean self;

        LeaderRow(String deviceId, String nickname, int score,
                  String achievedAt, String syncAt, boolean self) {
            this.deviceId = deviceId;
            this.nickname = nickname;
            this.score = score;
            this.achievedAt = achievedAt;
            this.syncAt = syncAt;
            this.self = self;
        }
    }

    /**
     * @brief 发现的设备：地址先留空，真正连接时用的是广播里解析出的 host。
     * <p>
     * 这里单独存一份而不是直接引用 {@code PeerDiscovery.Peer}，是为了让界面
     * 只依赖自己的数据结构——网络层的类变了，界面不用跟着动。
     */
    private static final class PeerEntry {

        private final String deviceId;
        private String nickname;
        private final String host;

        PeerEntry(String deviceId, String nickname, String host) {
            this.deviceId = deviceId;
            this.nickname = nickname;
            this.host = host;
        }
    }
}
