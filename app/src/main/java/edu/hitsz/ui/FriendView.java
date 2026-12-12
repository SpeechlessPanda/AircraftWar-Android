package edu.hitsz.ui;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import edu.hitsz.R;

/**
 * @brief 好友页：一个页面兼三个用途（显示校验码、发现列表、三档好友榜）。
 * <p>
 * 与其他页面同一套分工：本类只负责「显示」与「收集意图」，不碰网络也不碰数据库；
 * 四个回调把意图交给 {@code FriendActivity}，由它调同步服务与存储。
 * <p>
 * 列表只有一个，靠四个标签切换内容：「发现」显示搜到的设备，其余三个显示好友榜。
 * 这样不必维护两套 Adapter，也不必在两块列表之间同步状态。
 */
public class FriendView extends LinearLayout {

    /** @brief 「发现」标签的标识，与三个难度键并列。 */
    public static final String TAB_DISCOVER = "discover";

    /** @brief 榜上普通一行的名字颜色。 */
    private static final int COLOR_NORMAL = 0xFFFFFFFF;
    /** @brief 榜上「我自己」那一行的名字颜色，与分数列同色系便于一眼找到。 */
    private static final int COLOR_SELF = 0xFFFFE08A;

    /**
     * @brief 用户意图回调，全部在主线程。
     */
    public interface Listener {

        /**
         * @brief 切换标签。
         *
         * @param tab {@link #TAB_DISCOVER} 或 easy / normal / hard
         */
        void onTabChanged(String tab);

        /**
         * @brief 点击发现列表里的某台设备，主动连它。
         *
         * @param deviceId 设备标识
         * @param nickname 昵称
         * @param host     地址
         */
        void onConnectPeer(String deviceId, String nickname, String host);

        /**
         * @brief 点了底部「连接」，用输入框里的地址连。
         *
         * @param address 地址
         */
        void onConnectAddress(String address);

        /**
         * @brief 长按好友榜某行，删除该好友。
         *
         * @param deviceId 设备标识
         */
        void onDeleteFriend(String deviceId);
    }

    /**
     * @brief 列表里的一行：要么是「发现的设备」，要么是「好友榜的名次」。
     * <p>
     * 只带原始数据，文案在 {@link FriendAdapter#getView} 里拼——这样 Activity
     * 不需要知道「达成于 / 同步于」这类显示细节。
     */
    public static final class Row {

        private final boolean peer;
        private final boolean self;
        /** @brief 仅「发现」行有意义：这台设备是否已经是好友。 */
        private final boolean knownFriend;
        private final String deviceId;
        private final String nickname;
        private final String host;
        private final int rank;
        private final int score;
        private final String achievedAt;
        private final String syncAt;

        private Row(boolean peer, boolean self, boolean knownFriend, String deviceId,
                    String nickname, String host, int rank, int score,
                    String achievedAt, String syncAt) {
            this.peer = peer;
            this.self = self;
            this.knownFriend = knownFriend;
            this.deviceId = deviceId;
            this.nickname = nickname;
            this.host = host;
            this.rank = rank;
            this.score = score;
            this.achievedAt = achievedAt;
            this.syncAt = syncAt;
        }

        /**
         * @brief 造一行「发现的设备」。
         *
         * @param deviceId    设备标识
         * @param nickname    昵称
         * @param host        地址
         * @param knownFriend 是否已经是好友（决定副文案：自动同步 / 需要输码）
         * @return 行
         */
        public static Row peer(String deviceId, String nickname, String host,
                               boolean knownFriend) {
            return new Row(true, false, knownFriend, deviceId, nickname, host, 0, 0, "", "");
        }

        /**
         * @brief 造一行「好友榜名次」。
         *
         * @param rank       名次，从 1 开始
         * @param deviceId   设备标识
         * @param nickname   昵称
         * @param score      该模式最高分
         * @param achievedAt 该分数的达成时间
         * @param syncAt     最后一次同步时间
         * @return 行
         */
        public static Row rank(int rank, String deviceId, String nickname, int score,
                               String achievedAt, String syncAt) {
            return new Row(false, false, false, deviceId, nickname, "", rank, score,
                    achievedAt, syncAt);
        }

        /**
         * @brief 造一行「我自己」的名次。
         * <p>
         * 与好友行的区别只在显示：名字后面标「（我）」、整行高亮、
         * 副文案不写「同步时间」（自己的分是本机的，说"同步"没意义）。
         *
         * @param rank       名次，从 1 开始
         * @param deviceId   本机设备标识
         * @param nickname   本机昵称
         * @param score      该模式最高分
         * @param achievedAt 该分数的达成时间
         * @return 行
         */
        public static Row selfRank(int rank, String deviceId, String nickname, int score,
                                   String achievedAt) {
            return new Row(false, true, false, deviceId, nickname, "", rank, score, achievedAt, "");
        }
    }

    private final Listener listener;
    private final TextView codeView;
    private final TextView localIpView;
    private final TextView statusView;
    private final TextView tabDiscover;
    private final TextView tabEasy;
    private final TextView tabNormal;
    private final TextView tabHard;
    private final EditText addressInput;
    private final FriendAdapter adapter;

    /** @brief 当前标签，默认「发现」。 */
    private String selectedTab = TAB_DISCOVER;

    /**
     * @brief 加载布局并绑定控件。
     *
     * @param context  宿主 Context
     * @param listener 用户意图回调
     */
    public FriendView(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        setOrientation(VERTICAL);
        LayoutInflater.from(context).inflate(R.layout.view_friend, this, true);

        codeView = findViewById(R.id.friend_code);
        localIpView = findViewById(R.id.friend_local_ip);
        statusView = findViewById(R.id.friend_status);
        tabDiscover = findViewById(R.id.friend_tab_discover);
        tabEasy = findViewById(R.id.friend_tab_easy);
        tabNormal = findViewById(R.id.friend_tab_normal);
        tabHard = findViewById(R.id.friend_tab_hard);
        addressInput = findViewById(R.id.friend_address_input);
        ListView list = findViewById(R.id.friend_list);

        adapter = new FriendAdapter(context);
        list.setAdapter(adapter);

        list.setOnItemClickListener((parent, view, position, id) -> {
            Row row = adapter.itemAt(position);
            if (row != null && row.peer) {
                listener.onConnectPeer(row.deviceId, row.nickname, row.host);
            }
        });
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            Row row = adapter.itemAt(position);
            // 自己那一行也在榜上，但它不是好友——不排除掉的话长按会弹「删除自己」。
            if (row != null && !row.peer && !row.self) {
                listener.onDeleteFriend(row.deviceId);
                return true;
            }
            return false;
        });

        tabDiscover.setOnClickListener(v -> switchTab(TAB_DISCOVER));
        tabEasy.setOnClickListener(v -> switchTab("easy"));
        tabNormal.setOnClickListener(v -> switchTab("normal"));
        tabHard.setOnClickListener(v -> switchTab("hard"));

        findViewById(R.id.friend_connect).setOnClickListener(v -> {
            String address = addressInput.getText().toString().trim();
            if (!address.isEmpty()) {
                listener.onConnectAddress(address);
            }
        });

        refreshTabs();
    }

    /**
     * @brief 显示本机校验码。
     *
     * @param code 四位数字
     */
    public void setCode(String code) {
        codeView.setText(code == null ? "" : code);
    }

    /**
     * @brief 显示一行状态。
     *
     * @param text 状态文字，{@code null} 视为空
     */
    public void setStatus(String text) {
        statusView.setText(text == null ? "" : text);
    }

    /**
     * @brief 显示本机局域网地址。
     * <p>
     * 这个地址的唯一用途是「念给对方手动输入」：mDNS 在学校路由器、
     * 开了 AP 隔离的热点下经常发现不到人，那时唯一的出路就是手输 IP。
     *
     * @param ip 形如 {@code 192.168.43.1}；取不到时传空串
     */
    public void setLocalAddress(String ip) {
        if (ip == null || ip.isEmpty()) {
            localIpView.setText(R.string.friend_ip_unknown);
            return;
        }
        localIpView.setText(getResources().getString(R.string.friend_ip_self, ip));
    }

    /**
     * @brief 避开顶部挖孔/状态栏与底部软键盘。
     * <p>
     * 本页挂在 {@code Theme.Material.NoActionBar.Fullscreen} 下，窗口会铺满整个
     * 屏幕（包括挖孔区），系统不会替我们留白——不接管 inset 的话，标题会钻到
     * 前置摄像头底下，底部输入框会被软键盘顶住。
     * <p>
     * 传的是绝对值而不是增量，所以 inset 反复变化（键盘弹出/收起）也不会累加。
     *
     * @param topInset    顶部安全区高度，像素
     * @param bottomInset 底部安全区高度（含软键盘），像素
     */
    public void applySafeInsets(int topInset, int bottomInset) {
        setPadding(getPaddingLeft(), Math.max(0, topInset),
                getPaddingRight(), Math.max(0, bottomInset));
    }

    /**
     * @brief 当前选中的标签。
     *
     * @return {@link #TAB_DISCOVER} 或某个难度键
     */
    public String selectedTab() {
        return selectedTab;
    }

    /**
     * @brief 用发现的设备填充列表。
     *
     * @param rows 设备行
     */
    public void showPeers(List<Row> rows) {
        if (!TAB_DISCOVER.equals(selectedTab)) {
            return;
        }
        adapter.setRows(rows);
        // 只在状态条还空着时放这句静态提示：发现层的实时进展
        //（"搜索已开始"、"发现 N 个服务，正在解析…"）信息量更大，不该被它冲掉。
        if (rows.isEmpty() && statusView.getText().length() == 0) {
            setStatus(getResources().getString(R.string.friend_empty_discover));
        }
    }

    /**
     * @brief 用某个难度的好友榜填充列表。
     *
     * @param mode 难度键（与当前标签不符时忽略，避免慢回调覆盖快切换）
     * @param rows 名次行
     */
    public void showRank(String mode, List<Row> rows) {
        if (!mode.equals(selectedTab)) {
            return;
        }
        adapter.setRows(rows);
        if (rows.isEmpty()) {
            setStatus(getResources().getString(R.string.friend_empty_rank));
        }
    }

    // ***********************
    // 内部
    // ***********************

    private void switchTab(String tab) {
        if (tab.equals(selectedTab)) {
            return;
        }
        selectedTab = tab;
        refreshTabs();
        setStatus("");
        adapter.setRows(new ArrayList<>());
        listener.onTabChanged(tab);
    }

    private void refreshTabs() {
        applyTab(tabDiscover, TAB_DISCOVER.equals(selectedTab));
        applyTab(tabEasy, "easy".equals(selectedTab));
        applyTab(tabNormal, "normal".equals(selectedTab));
        applyTab(tabHard, "hard".equals(selectedTab));
    }

    private void applyTab(TextView tab, boolean selected) {
        tab.setBackgroundResource(selected
                ? R.drawable.pause_action_primary : R.drawable.input_bg);
    }

    /**
     * @brief 一个列表两种行，用同一种条目布局：左两行文字 + 右一个值。
     */
    private final class FriendAdapter extends BaseAdapter {

        private final Context context;
        private final List<Row> rows = new ArrayList<>();

        FriendAdapter(Context context) {
            this.context = context;
        }

        void setRows(List<Row> next) {
            rows.clear();
            if (next != null) {
                rows.addAll(next);
            }
            notifyDataSetChanged();
        }

        Row itemAt(int position) {
            return position >= 0 && position < rows.size() ? rows.get(position) : null;
        }

        @Override
        public int getCount() {
            return rows.size();
        }

        @Override
        public Object getItem(int position) {
            return rows.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View view = convertView;
            if (view == null) {
                view = LayoutInflater.from(context)
                        .inflate(R.layout.item_friend_row, parent, false);
            }
            Row row = rows.get(position);
            TextView primary = view.findViewById(R.id.friend_row_primary);
            TextView secondary = view.findViewById(R.id.friend_row_secondary);
            TextView tail = view.findViewById(R.id.friend_row_tail);

            if (row.peer) {
                String name = row.nickname.isEmpty()
                        ? context.getString(R.string.friend_unknown_name) : row.nickname;
                primary.setText(name);
                secondary.setText(row.knownFriend
                        ? context.getString(R.string.friend_peer_known)
                        : context.getString(R.string.friend_peer_new));
                tail.setText(row.host);
                // 同样要显式设色：convertView 可能刚从「我自己」那行复用过来。
                primary.setTextColor(COLOR_NORMAL);
            } else {
                String name = row.nickname.isEmpty() ? "?" : row.nickname;
                if (row.self) {
                    primary.setText(context.getString(R.string.friend_rank_self_prefix,
                            row.rank, name));
                    // 自己的分是本机实时数据，说「同步时间」没有意义，只显示达成时间。
                    secondary.setText(context.getString(R.string.friend_achieved_at,
                            row.achievedAt));
                } else {
                    primary.setText(context.getString(R.string.friend_rank_prefix, row.rank, name));
                    secondary.setText(context.getString(R.string.friend_achieved_at, row.achievedAt)
                            + " · " + context.getString(R.string.friend_sync_at, row.syncAt));
                }
                // convertView 会复用，颜色必须每次显式设置，否则高亮会串到别人行上。
                primary.setTextColor(row.self ? COLOR_SELF : COLOR_NORMAL);
                tail.setText(context.getString(R.string.friend_score_value, row.score));
            }
            return view;
        }
    }
}
