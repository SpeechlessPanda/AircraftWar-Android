package edu.hitsz.ui;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.widget.TextView;

import edu.hitsz.MainActivity;
import edu.hitsz.R;

/**
 * 难度选择页：应用唯一入口，界面来自 {@code activity_difficulty.xml}。
 * <p>
 * 本类只做两件事：把 XML 布局显示出来；把用户点的难度通过 {@link Intent}
 * 交给 {@link MainActivity}。它不持有游戏对象，也不初始化任何游戏资源。
 * <p>
 * 点击后**不调用 finish()**：本页留在返回栈里，游戏中按返回键才能回到这里。
 */
public class DifficultyActivity extends Activity {

    /** 传给 MainActivity 的难度键，取值 easy / normal / hard，与 GameFactory 一致。 */
    public static final String EXTRA_DIFFICULTY = "edu.hitsz.extra.DIFFICULTY";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_difficulty);

        bindDifficulty(R.id.button_easy, "easy");
        bindDifficulty(R.id.button_normal, "normal");
        bindDifficulty(R.id.button_hard, "hard");
    }

    private void bindDifficulty(int viewId, String difficulty) {
        TextView button = findViewById(viewId);
        button.setOnClickListener(v -> {
            Intent intent = new Intent(this, MainActivity.class);
            intent.putExtra(EXTRA_DIFFICULTY, difficulty);
            startActivity(intent);
        });
        button.setOnTouchListener(DifficultyActivity::pressFeedback);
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
}
