package edu.hitsz.ui;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import edu.hitsz.MainActivity;
import edu.hitsz.R;
import edu.hitsz.application.PlayerNameRules;
import edu.hitsz.net.LeaderboardService;
import edu.hitsz.net.NetConfig;
import edu.hitsz.net.NetResult;
import edu.hitsz.platform.DeveloperModeStore;
import edu.hitsz.platform.PlayerNameStore;
import edu.hitsz.platform.PlayerRename;

/**
 * @brief 难度选择页（实验三）：应用唯一入口，界面来自 {@code activity_difficulty.xml}。
 * <p>
 * 本类只做三件事：显示 XML 布局；把用户点的难度通过 {@link Intent} 交给
 * {@link MainActivity}；维护右上角齿轮里的用户名设置。
 * <p>
 * 点击难度后<b>不调用 {@code finish()}</b>：本页留在返回栈里，游戏中按返回键
 * 才能回到这里。如果在这里 finish，游戏页按返回会直接退出应用。
 * <p>
 * 布局里有三个可叠加的浮层：设置框、未设置用户名的提示、以及本页本身。
 * 三者都加在 {@code android.R.id.content} 这个 {@link FrameLayout} 上，
 * 因此后加的浮层自然盖住前面的内容。
 */
public class DifficultyActivity extends Activity {

    /** @brief 传给 MainActivity 的难度键，取值 easy / normal / hard，与 GameFactory 一致。 */
    public static final String EXTRA_DIFFICULTY = "edu.hitsz.extra.DIFFICULTY";

    /** @brief 隐藏入口：连点英雄机多少次切换开发者模式。 */
    private static final int HERO_TAP_REQUIRED = 5;
    /** @brief 相邻两次点击超过这个间隔就重新计数（毫秒）。 */
    private static final long HERO_TAP_RESET_MILLIS = 2000L;

    /** @brief 三个覆盖层的宿主，就是 setContentView 撑满的那个 FrameLayout。 */
    private FrameLayout contentRoot;

    /** @brief 设置浮层，{@code null} 表示未打开。 */
    private View settingsLayer;
    /** @brief 设置浮层里的名字输入框。 */
    private EditText settingsInput;
    /** @brief 未设置用户名的提示浮层。 */
    private View messageLayer;

    /** @brief 连点计数。 */
    private int heroTapCount;
    /** @brief 上次点击的时间戳，用 {@link SystemClock#elapsedRealtime()} 而非系统时间。 */
    private long lastHeroTapAt;

    /**
     * @brief 加载布局并绑定三个难度按钮。
     * <p>
     * {@code findViewById(android.R.id.content)} 拿到的是 Activity 的内容根容器，
     * 往它上面加浮层，浮层就会覆盖整个页面而不是只覆盖某个子布局。
     */
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_difficulty);

        contentRoot = findViewById(android.R.id.content);
        findViewById(R.id.settings_gear).setOnClickListener(v -> openSettings());
        findViewById(R.id.difficulty_hero).setOnClickListener(v -> onHeroTapped());

        bindDifficulty(R.id.button_easy, "easy");//将难度字符串easy与button_easy绑定
        bindDifficulty(R.id.button_normal, "normal");
        bindDifficulty(R.id.button_hard, "hard");
        bindOnline();

        // 联网入口：两个都要求先有用户名，理由与进游戏一致（榜单上要能认出是谁）。
        findViewById(R.id.button_global_rank).setOnClickListener(v -> {
            if (!requireName()) {
                return;
            }
            startActivity(new Intent(this, OnlineLeaderboardActivity.class));
        });
        findViewById(R.id.button_challenge).setOnClickListener(v -> {
            if (!requireName()) {
                return;
            }
            startActivity(new Intent(this, ChallengeActivity.class));
        });
        findViewById(R.id.button_friend).setOnClickListener(v -> {
            if (!requireName()) {
                return;
            }
            startActivity(new Intent(this, FriendActivity.class));
        });
    }

    /**
     * @brief 绑定「联机对战」入口（实验五）。
     * <p>
     * 与三个难度按钮同样先校验用户名：联机对局的房间广播里要带玩家名，
     * 没有名字就没法组局。用同一个 {@link MainActivity}，只多带一个
     * {@code EXTRA_BATTLE_MODE} 标记——大厅、对局、结算都在同一个页面里完成，
     * 不必再开一个 Activity，也不用跨 Activity 传递 Socket 连接。
     */
    private void bindOnline() {
        TextView button = findViewById(R.id.button_online);
        button.setOnClickListener(v -> {
            if (!requireName()) {
                return;
            }
            Intent intent = new Intent(this, MainActivity.class);
            intent.putExtra(MainActivity.EXTRA_BATTLE_MODE, true);
            startActivity(intent);
        });
        button.setOnTouchListener(DifficultyActivity::pressFeedback);
    }

    /**
     * @brief 给一个难度按钮绑定点击与按下反馈。
     * <p>
     * 点击回调先检查用户名：没有名字就不让进游戏，因为成绩记录里必须有个
     * 能认得出的名字。检查通过才构造 {@link Intent} 并写入难度。
     * <p>
     * {@code setOnTouchListener} 注册在点击之前，返回 {@code false} 表示不消费
     * 触摸事件，因此按下反馈与点击回调可以同时生效。
     *
     * @param viewId     按钮资源 ID
     * @param difficulty 该按钮对应的难度
     */
    private void bindDifficulty(int viewId, String difficulty) {
        TextView button = findViewById(viewId);
        button.setOnClickListener(v -> {
            // 没有用户名就不让进：成绩记录里必须有个能认得出的名字。
            if (!requireName()) {
                return;
            }
            Intent intent = new Intent(this, MainActivity.class);//写intent，表明从难度页转到游戏页
            intent.putExtra(EXTRA_DIFFICULTY, difficulty);//填写难度信息difficulty
            startActivity(intent);//运行intent
        });
        button.setOnTouchListener(DifficultyActivity::pressFeedback);
    }

    /**
     * @brief 检查用户名，缺失时弹提示并返回 {@code false}。
     * <p>
     * 所有「会产生排行榜数据」的入口都必须先过这一关：成绩记录里没有名字
     * 就无法归到具体玩家，联网榜单也无法把记录合并到同一个人。
     *
     * @return 用户名可用时返回 {@code true}
     */
    private boolean requireName() {
        if (PlayerNameRules.isUsable(PlayerNameStore.load(this))) {
            return true;
        }
        showNameRequired();
        return false;
    }

    // ***********************
    // 隐藏入口：连点英雄机切换开发者模式
    // ***********************

    /**
     * @brief 处理英雄机的点击，累计到五次就切换开发者模式。
     * <p>
     * 用 {@link SystemClock#elapsedRealtime()} 而不是 {@code System.currentTimeMillis()}：
     * 前者是开机后的单调时间，用户改系统时间不会影响判定。
     * <p>
     * 两次点击间隔超过 2 秒就清零，避免零散点击攒够五次误触发。
     */
    private void onHeroTapped() {
        long now = SystemClock.elapsedRealtime();
        if (now - lastHeroTapAt > HERO_TAP_RESET_MILLIS) {
            // 手停了就不算连点，避免零散点击攒够 5 次误触发。
            heroTapCount = 0;
        }
        lastHeroTapAt = now;
        heroTapCount++;
        if (heroTapCount < HERO_TAP_REQUIRED) {
            return;
        }
        heroTapCount = 0;
        boolean enabled = !DeveloperModeStore.isEnabled(this);
        DeveloperModeStore.setEnabled(this, enabled);
        Toast.makeText(this,
                enabled ? R.string.developer_mode_on : R.string.developer_mode_off,
                Toast.LENGTH_SHORT).show();
    }

    // ***********************
    // 设置框
    // ***********************

    /**
     * @brief 打开用户名设置浮层。
     * <p>
     * 先关掉“未设置用户名”的提示，避免两个浮层叠在一起。用
     * {@code inflate(..., contentRoot, false)} 只解析布局而不挂载，之后统一
     * {@code addView}，这样布局参数按 contentRoot 的规则生成。
     */
    private void openSettings() {
        dismissMessage();
        if (settingsLayer != null) {
            return;
        }
        settingsLayer = LayoutInflater.from(this).inflate(R.layout.dialog_settings, contentRoot, false);
        settingsInput = settingsLayer.findViewById(R.id.settings_name_input);
        settingsInput.setText(PlayerNameStore.load(this));
        settingsLayer.findViewById(R.id.settings_back).setOnClickListener(v -> closeSettings(false));
        settingsLayer.findViewById(R.id.settings_confirm)
                .setOnClickListener(v -> closeSettings(true));
        contentRoot.addView(settingsLayer, matchParent());
    }

    /**
     * @brief 关闭设置浮层。
     * <p>
     * 「确定」才保存并改名，「返回」放弃本次输入——返回按钮同时承担取消语义，
     * 误点不会把名字改掉。输入框可能返回 {@code null}（某些输入法清空内容时），
     * 这里转成空串再交给规则层清洗。
     *
     * @param save {@code true} 表示保存并同步改名，{@code false} 表示取消
     */
    private void closeSettings(boolean save) {
        if (settingsLayer == null) {
            return;
        }
        CharSequence typed = save && settingsInput != null ? settingsInput.getText() : null;
        contentRoot.removeView(settingsLayer);
        settingsLayer = null;
        settingsInput = null;
        if (!save) {
            return;
        }
        applyRename(typed == null ? "" : typed.toString());
    }

    /**
     * @brief 保存新用户名，并把本机与云端的历史成绩一起改名。
     * <p>
     * 本机改写很快，直接在主线程做；云端同步要走网络，放到后台线程，
     * 完成后再回主线程提示结果。
     *
     * @param typed 输入框里的原始文本
     */
    private void applyRename(String typed) {
        final String next = PlayerNameRules.sanitize(typed);
        if (!PlayerNameRules.isUsable(next)) {
            Toast.makeText(this, R.string.settings_name_invalid, Toast.LENGTH_SHORT).show();
            return;
        }
        final String previous = PlayerNameStore.load(this);
        if (previous.equals(next)) {
            // 名字没变，不必改任何数据。
            PlayerNameStore.save(this, next);
            return;
        }
        // 本机先改名：即使云端失败，本机也不会出现「新旧两个名字」。
        int local = PlayerRename.renameLocal(this, NetConfig.MODES, previous, next);
        PlayerNameStore.save(this, next);
        Toast.makeText(this, getString(R.string.settings_rename_done)
                + "（本机 " + local + " 条记录）", Toast.LENGTH_SHORT).show();

        final LeaderboardService service = new LeaderboardService(
                new edu.hitsz.net.UrlConnectionTransport(),
                edu.hitsz.net.UploadToken.value());
        if (!service.canUpload()) {
            return;
        }
        Toast.makeText(this, R.string.settings_rename_running, Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            final NetResult<Integer> cloud = previous.isEmpty()
                    ? NetResult.ok(0, "")
                    : service.renamePlayer(previous, next);
            runOnUiThread(() -> Toast.makeText(DifficultyActivity.this,
                    cloud.isOk() ? R.string.settings_rename_done
                            : R.string.settings_rename_local_only,
                    Toast.LENGTH_SHORT).show());
        }, "rename-cloud").start();
    }

    // ***********************
    // 未设置用户名的提示
    // ***********************

    /**
     * @brief 弹出“请先设置用户名”的提示。
     * <p>
     * 提示里有两个按钮：取消与去设置。去设置会先关提示再打开设置框，
     * 保证同一时刻只有一个浮层。
     */
    private void showNameRequired() {
        dismissMessage();
        messageLayer = LayoutInflater.from(this).inflate(R.layout.dialog_message, contentRoot, false);
        messageLayer.findViewById(R.id.message_cancel).setOnClickListener(v -> dismissMessage());
        messageLayer.findViewById(R.id.message_go_settings).setOnClickListener(v -> {
            dismissMessage();
            openSettings();
        });
        contentRoot.addView(messageLayer, matchParent());
    }

    /**
     * @brief 关闭提示浮层。
     */
    private void dismissMessage() {
        if (messageLayer == null) {
            return;
        }
        contentRoot.removeView(messageLayer);
        messageLayer = null;
    }

    /**
     * @brief 返回键优先关闭浮层。
     * <p>
     * 覆盖层是普通 View，不吃系统返回键：这里手动把它当成“关闭当前层”，
     * 否则按返回会直接退出 Activity，把设置框一起带走。
     * 两个浮层都不在时才交给父类走默认返回逻辑。
     */
    @Override
    public void onBackPressed() {
        if (settingsLayer != null) {
            // 系统返回键等同「返回」：取消本次输入，不保存。
            closeSettings(false);
            return;
        }
        if (messageLayer != null) {
            dismissMessage();
            return;
        }
        super.onBackPressed();
    }

    /**
     * @brief 按下变淡、抬起复原。
     * <p>
     * 用 {@code switch} 而不是 {@code if}：{@link MotionEvent#getActionMasked()}
     * 可能带多指信息，掩码后的值才是真正的事件类型。
     * <p>
     * 返回 {@code false} 表示不消费事件，点击回调照常触发。
     *
     * @param view  被按下的按钮
     * @param event 触摸事件
     * @return 恒为 {@code false}
     */
    private static boolean pressFeedback(View view, MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                view.setAlpha(0.75f);
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                view.setAlpha(1f);
                break;
            default:
                break;
        }
        return false;
    }

    /**
     * @brief 生成撑满父容器的布局参数。
     *
     * @return 匹配父容器宽高的参数
     */
    private static FrameLayout.LayoutParams matchParent() {
        return new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
    }
}
