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
import edu.hitsz.platform.DeveloperModeStore;
import edu.hitsz.platform.PlayerNameStore;

/**
 * 难度选择页：应用唯一入口，界面来自 {@code activity_difficulty.xml}。
 * <p>
 * 本类只做三件事：显示 XML 布局；把用户点的难度通过 {@link Intent} 交给
 * {@link MainActivity}；维护右上角齿轮里的用户名设置。
 * <p>
 * 点击难度后**不调用 finish()**：本页留在返回栈里，游戏中按返回键才能回到这里。
 */
public class DifficultyActivity extends Activity {

    /** 传给 MainActivity 的难度键，取值 easy / normal / hard，与 GameFactory 一致。 */
    public static final String EXTRA_DIFFICULTY = "edu.hitsz.extra.DIFFICULTY";

    /** 隐藏入口：连点英雄机多少次切换开发者模式。 */
    private static final int HERO_TAP_REQUIRED = 5;
    /** 相邻两次点击超过这个间隔就重新计数（毫秒）。 */
    private static final long HERO_TAP_RESET_MILLIS = 2000L;

    /** 三个覆盖层的宿主，就是 setContentView 撑满的那个 FrameLayout。 */
    private FrameLayout contentRoot;

    private View settingsLayer;
    private EditText settingsInput;
    private View messageLayer;

    private int heroTapCount;
    private long lastHeroTapAt;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_difficulty);

        contentRoot = findViewById(android.R.id.content);
        findViewById(R.id.settings_gear).setOnClickListener(v -> openSettings());
        findViewById(R.id.difficulty_hero).setOnClickListener(v -> onHeroTapped());

        bindDifficulty(R.id.button_easy, "easy");
        bindDifficulty(R.id.button_normal, "normal");
        bindDifficulty(R.id.button_hard, "hard");
    }

    private void bindDifficulty(int viewId, String difficulty) {
        TextView button = findViewById(viewId);
        button.setOnClickListener(v -> {
            // 没有用户名就不让进：成绩记录里必须有个能认得出的名字。
            if (!PlayerNameRules.isUsable(PlayerNameStore.load(this))) {
                showNameRequired();
                return;
            }
            Intent intent = new Intent(this, MainActivity.class);
            intent.putExtra(EXTRA_DIFFICULTY, difficulty);
            startActivity(intent);
        });
        button.setOnTouchListener(DifficultyActivity::pressFeedback);
    }

    // ***********************
    // 隐藏入口：连点英雄机切换开发者模式
    // ***********************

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

    private void openSettings() {
        dismissMessage();
        if (settingsLayer != null) {
            return;
        }
        settingsLayer = LayoutInflater.from(this).inflate(R.layout.dialog_settings, contentRoot, false);
        settingsInput = settingsLayer.findViewById(R.id.settings_name_input);
        settingsInput.setText(PlayerNameStore.load(this));
        settingsLayer.findViewById(R.id.settings_back).setOnClickListener(v -> closeSettings());
        contentRoot.addView(settingsLayer, matchParent());
    }

    /** 关闭即保存：不需要单独的「保存」按钮。 */
    private void closeSettings() {
        if (settingsLayer == null) {
            return;
        }
        CharSequence typed = settingsInput.getText();
        PlayerNameStore.save(this, typed == null ? "" : typed.toString());
        contentRoot.removeView(settingsLayer);
        settingsLayer = null;
        settingsInput = null;
    }

    // ***********************
    // 未设置用户名的提示
    // ***********************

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

    private void dismissMessage() {
        if (messageLayer == null) {
            return;
        }
        contentRoot.removeView(messageLayer);
        messageLayer = null;
    }

    /**
     * 覆盖层是普通 View，不吃系统返回键：这里手动把它当成"关闭当前层"，
     * 否则按返回会直接退出 Activity，把设置框一起带走。
     */
    @Override
    public void onBackPressed() {
        if (settingsLayer != null) {
            closeSettings();
            return;
        }
        if (messageLayer != null) {
            dismissMessage();
            return;
        }
        super.onBackPressed();
    }

    /** 按下变淡、抬起复原。返回 false 表示不消费事件，点击回调照常触发。 */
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

    private static FrameLayout.LayoutParams matchParent() {
        return new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
    }
}
