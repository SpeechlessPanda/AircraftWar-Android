package edu.hitsz.ui;

import android.content.Context;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.util.Locale;

import edu.hitsz.R;
import edu.hitsz.battle.RoomInfo;

/**
 * @brief 联机对战大厅：入口态与房间态共用一个布局，靠可见性切换。
 * <p>
 * 为什么不做成两个 Activity：房间状态由服务端全量广播，<b>同一个 View 重绘</b>
 * 比跨 Activity 传状态稳得多；断线、房主离开这些情况也只需要回到入口态，
 * 不涉及返回栈。
 * <p>
 * 本类只负责「显示」与「收集用户意图」，不碰网络：四个回调把意图交给
 * {@code MainActivity}，由它调 {@code BattleClient}。这条分工与项目已有的
 * MVC 约定一致（View 不直接动 Model）。
 */
public class BattleLobbyView extends FrameLayout {

    /**
     * @brief 用户意图回调，全部在主线程。
     */
    public interface Listener {

        /**
         * @brief 点「创建房间」。
         *
         * @param difficulty 当前选中的难度
         */
        void onCreateRoom(String difficulty);

        /**
         * @brief 点「加入」。
         *
         * @param address 房主地址（房主屏幕上显示的那串数字）
         * @param code    四位房间号
         */
        void onJoinRoom(String address, String code);

        /**
         * @brief 点「准备 / 取消准备」。
         *
         * @param ready 目标状态
         */
        void onToggleReady(boolean ready);

        /**
         * @brief 点「退出房间」。
         */
        void onExitRoom();
    }

    /** @brief 默认选中的难度。 */
    private static final String DEFAULT_DIFFICULTY = "normal";
    /** @brief 房间号位数。 */
    private static final int CODE_LENGTH = 4;

    private final Listener listener;

    private final View entryContainer;
    private final View roomContainer;
    private final TextView easyChip;
    private final TextView normalChip;
    private final TextView hardChip;
    private final View createButton;
    private final EditText addressInput;
    private final EditText codeInput;
    private final View joinButton;
    private final TextView roomCode;
    private final TextView roomDiff;
    private final TextView roomAddress;
    private final TextView hostRow;
    private final TextView guestRow;
    private final TextView readyButton;
    private final View exitButton;
    private final TextView status;

    /** @brief 当前选中的难度。 */
    private String selectedDifficulty = DEFAULT_DIFFICULTY;
    /** @brief 当前是否处于「已准备」状态，用于按钮文案切换。 */
    private boolean readyNow;
    /**
     * @brief 房主地址。
     * <p>
     * 房主模式下就是本机地址（由 Controller 探测后传进来），加入方模式下是
     * 用户填的地址。房间态据此决定显示「让对方填这个」还是「已连房主」。
     */
    private String peerAddress = "";

    /**
     * @brief 加载布局并绑定所有控件。
     *
     * @param context  宿主 Context
     * @param listener 用户意图回调
     */
    public BattleLobbyView(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        LayoutInflater.from(context).inflate(R.layout.view_battle_lobby, this, true);

        entryContainer = findViewById(R.id.lobby_entry);
        roomContainer = findViewById(R.id.lobby_room);
        easyChip = findViewById(R.id.lobby_diff_easy);
        normalChip = findViewById(R.id.lobby_diff_normal);
        hardChip = findViewById(R.id.lobby_diff_hard);
        createButton = findViewById(R.id.lobby_create);
        addressInput = findViewById(R.id.lobby_address_input);
        codeInput = findViewById(R.id.lobby_code_input);
        joinButton = findViewById(R.id.lobby_join);
        roomCode = findViewById(R.id.lobby_room_code);
        roomDiff = findViewById(R.id.lobby_room_diff);
        roomAddress = findViewById(R.id.lobby_room_address);
        hostRow = findViewById(R.id.lobby_host_row);
        guestRow = findViewById(R.id.lobby_guest_row);
        readyButton = findViewById(R.id.lobby_ready);
        exitButton = findViewById(R.id.lobby_exit);
        status = findViewById(R.id.lobby_status);

        bindDifficulty(easyChip, "easy");
        bindDifficulty(normalChip, "normal");
        bindDifficulty(hardChip, "hard");
        refreshDifficultyChips();

        createButton.setOnClickListener(v -> listener.onCreateRoom(selectedDifficulty));
        joinButton.setOnClickListener(v -> submitJoin());
        readyButton.setOnClickListener(v -> {
            readyNow = !readyNow;
            listener.onToggleReady(readyNow);
            refreshReadyButton();
        });
        exitButton.setOnClickListener(v -> listener.onExitRoom());

        // 房间里房间号只有 4 位：到手就校验，输够 4 位自动把「加入」点亮，少点一次键盘。
        codeInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                joinButton.setEnabled(s.length() == CODE_LENGTH);
                joinButton.setAlpha(s.length() == CODE_LENGTH ? 1f : 0.5f);
            }
        });
        joinButton.setEnabled(false);
        joinButton.setAlpha(0.5f);

        showEntry();
    }

    // ***********************
    // 两种形态
    // ***********************

    /**
     * @brief 切到入口态（选难度 / 创建 / 加入）。
     */
    public void showEntry() {
        entryContainer.setVisibility(View.VISIBLE);
        roomContainer.setVisibility(View.GONE);
        readyNow = false;
        codeInput.setText("");
        setStatus("");
    }

    /**
     * @brief 切到房间态并按快照重绘。
     * <p>
     * 服务端每次状态变化都广播一条完整快照，这里只做「照着填」，
     * 不维护自己的状态机。
     *
     * @param room 房间快照
     */
    public void showRoom(RoomInfo room) {
        entryContainer.setVisibility(View.GONE);
        roomContainer.setVisibility(View.VISIBLE);

        roomCode.setText(room.code());
        roomDiff.setText(getResources().getString(R.string.lobby_room_diff,
                difficultyLabel(room.difficulty())));
        refreshRoomAddress(room);

        hostRow.setText(seatText(room.host(), getResources().getString(R.string.lobby_host_tag),
                room.hostReady(), true));
        guestRow.setText(room.full()
                ? seatText(room.guest(), getResources().getString(R.string.lobby_guest_tag),
                        room.guestReady(), false)
                : getResources().getString(R.string.lobby_seat_empty));

        readyNow = room.myReady();
        refreshReadyButton();
        // 房间态底部不再堆提示文字：等人、准备这些状态已经写在两个玩家槽里了。
        setStatus("");
    }

    /**
     * @brief 显示一条状态文字（连接中 / 已连接 / 错误）。
     *
     * @param text 状态文字
     */
    public void setStatus(String text) {
        status.setText(text == null ? "" : text);
    }

    /**
     * @brief 置灰 / 恢复入口态的两个按钮。
     * <p>
     * 等服务端回包期间禁用，避免连点建出两个房间。
     *
     * @param busy {@code true} 表示正在等回包
     */
    public void setBusy(boolean busy) {
        createButton.setEnabled(!busy);
        createButton.setAlpha(busy ? 0.5f : 1f);
        joinButton.setEnabled(!busy && codeInput.getText().length() == CODE_LENGTH);
        joinButton.setAlpha(busy ? 0.5f : 1f);
    }

    /**
     * @brief 读取输入框里的房间号。
     *
     * @return 四位房间号；位数不足时返回空串
     */
    public String codeOrEmpty() {
        String raw = codeInput.getText().toString().trim();
        return raw.length() == CODE_LENGTH ? raw : "";
    }

    /**
     * @brief 读取输入框里的房主地址。
     *
     * @return 去掉首尾空白的地址；没填时为空串
     */
    public String addressOrEmpty() {
        return addressInput.getText().toString().trim();
    }

    /**
     * @brief 设置房主地址并回填输入框。
     * <p>
     * 房主模式下传的是本机探测到的地址（房主自己也能看见，方便念给对手）；
     * 加入方模式下传的是上次填过的地址，重试时不用重敲。
     *
     * @param address 地址，{@code null} 视为空
     */
    public void setPeerAddress(String address) {
        peerAddress = address == null ? "" : address.trim();
        addressInput.setText(peerAddress);
    }

    // ***********************
    // 内部
    // ***********************

    private void submitJoin() {
        String address = addressOrEmpty();
        if (address.isEmpty()) {
            setStatus(getResources().getString(R.string.battle_need_address));
            return;
        }
        String code = codeOrEmpty();
        if (code.isEmpty()) {
            setStatus(getResources().getString(R.string.battle_need_code));
            return;
        }
        listener.onJoinRoom(address, code);
    }

    /**
     * @brief 刷新房间态里那行地址。
     * <p>
     * 房主看到的是「本机地址…让对方填这个」，加入方看到的是「已连房主…」。
     * 阵营由服务端广播（房主固定 A、加入方固定 B），本类不做判断。
     *
     * @param room 房间快照
     */
    private void refreshRoomAddress(RoomInfo room) {
        if (peerAddress.isEmpty()) {
            roomAddress.setVisibility(View.GONE);
            return;
        }
        roomAddress.setVisibility(View.VISIBLE);
        roomAddress.setText(getResources().getString(
                "A".equals(room.mySide())
                        ? R.string.lobby_room_address_host
                        : R.string.lobby_room_address_guest,
                peerAddress));
    }

    private void bindDifficulty(TextView chip, String value) {
        chip.setOnClickListener(v -> {
            selectedDifficulty = value;
            refreshDifficultyChips();
        });
    }

    /**
     * @brief 刷新三个难度按钮的选中态。
     * <p>
     * 选中用蓝色实底（{@code pause_action_primary}），未选中用半透明描边
     * （{@code input_bg}），与项目其它按钮保持同一套资源。
     */
    private void refreshDifficultyChips() {
        applyChip(easyChip, "easy");
        applyChip(normalChip, "normal");
        applyChip(hardChip, "hard");
    }

    private void applyChip(TextView chip, String value) {
        boolean on = value.equals(selectedDifficulty);
        chip.setBackgroundResource(on ? R.drawable.pause_action_primary : R.drawable.input_bg);
        chip.setTextColor(on ? 0xFFFFFFFF : 0xE6FFFFFF);
    }

    private void refreshReadyButton() {
        readyButton.setText(getResources().getString(
                readyNow ? R.string.lobby_ready_cancel : R.string.lobby_ready));
        readyButton.setBackgroundResource(readyNow
                ? R.drawable.btn_hard : R.drawable.btn_easy);
    }

    /**
     * @brief 拼一行玩家槽文字：{@code 名字（角色）· 状态}。
     *
     * @param name  玩家名
     * @param tag   角色标签
     * @param ready 是否已准备
     * @param isMe  这一行是不是本方
     * @return 一行文字
     */
    private String seatText(String name, String tag, boolean ready, boolean isMe) {
        String state = getResources().getString(
                ready ? R.string.lobby_seat_ready : R.string.lobby_seat_not_ready);
        String suffix = isMe ? "（我）" : "";
        return String.format(Locale.CHINA, "%s%s · %s · %s", name, suffix, tag, state);
    }

    private String difficultyLabel(String difficulty) {
        if ("easy".equals(difficulty)) {
            return getResources().getString(R.string.difficulty_easy);
        }
        if ("hard".equals(difficulty)) {
            return getResources().getString(R.string.difficulty_hard);
        }
        return getResources().getString(R.string.difficulty_normal);
    }
}
