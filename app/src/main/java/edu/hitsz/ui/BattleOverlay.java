package edu.hitsz.ui;

import android.content.Context;
import android.graphics.Color;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.util.Locale;

import edu.hitsz.R;
import edu.hitsz.battle.BattleResult;

/**
 * @brief 联机对局里的两个浮层：等待遮罩、结算框。
 * <p>
 * 为什么单独一个类而不是塞进 {@code MainActivity}：{@code MainActivity} 已经
 * 背了页面切换、HUD、触摸、排行榜四件事，再放几十行 inflate 与字段赋值会把
 * 「只做接线」这条分工破坏掉。
 * <p>
 * 两个方法都返回 {@code View}，由调用方负责何时 {@code removeView}——
 * 移除时机与业务状态有关（例如结算框要留到玩家点「返回首页」），
 * 不在这里做自动回收。
 */
public final class BattleOverlay {

    /** @brief 等待遮罩的背景色：半透明黑，盖住画面但还能隐约看到战况。 */
    private static final int SCRIM_COLOR = 0xB3000000;

    private BattleOverlay() {
    }

    /**
     * @brief 显示一个居中的等待遮罩。
     *
     * @param parent 宿主容器
     * @param text   提示文字
     * @return 遮罩 View，交给 {@link #hide(View)} 移除
     */
    public static View showWait(FrameLayout parent, String text) {
        Context context = parent.getContext();
        FrameLayout layer = new FrameLayout(context);
        layer.setBackgroundColor(SCRIM_COLOR);
        layer.setClickable(true);

        TextView label = new TextView(context);
        label.setText(text);
        label.setTextColor(Color.WHITE);
        label.setTextSize(15f);
        label.setGravity(Gravity.CENTER);
        int padding = Math.round(24 * context.getResources().getDisplayMetrics().density);
        label.setPadding(padding, padding, padding, padding);

        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        params.gravity = Gravity.CENTER;
        layer.addView(label, params);

        parent.addView(layer, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        return layer;
    }

    /**
     * @brief 移除一个浮层。
     *
     * @param overlay 浮层，可以为 {@code null}
     */
    public static void hide(View overlay) {
        if (overlay == null || overlay.getParent() == null) {
            return;
        }
        ((android.view.ViewGroup) overlay.getParent()).removeView(overlay);
    }

    /**
     * @brief 显示结算框。
     *
     * @param parent    宿主容器
     * @param result    服务端返回的结算结果
     * @param rivalName 对手名字，用于分数那一行的标签
     * @param onBack    点「返回首页」的动作
     * @return 结算框 View
     */
    public static View showResult(FrameLayout parent, BattleResult result, String rivalName,
            Runnable onBack) {
        View layer = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.dialog_battle_result, parent, false);

        TextView title = layer.findViewById(R.id.battle_result_title);
        TextView reason = layer.findViewById(R.id.battle_result_reason);
        TextView myScore = layer.findViewById(R.id.battle_result_my_score);
        TextView rivalLabel = layer.findViewById(R.id.battle_result_rival_label);
        TextView rivalScore = layer.findViewById(R.id.battle_result_rival_score);
        View back = layer.findViewById(R.id.battle_result_back);

        title.setText(result.title());
        // 胜负用颜色区分：胜=绿、负=红、平=白。与整体 UI 的深浅保持同一套色。
        title.setTextColor(result.draw() ? 0xFFFFFFFF : (result.win() ? 0xFF5CD98F : 0xFFE24B4A));

        if (BattleResult.REASON_RIVAL_LEFT.equals(result.reason())) {
            reason.setText(R.string.battle_result_rival_left);
            reason.setVisibility(View.VISIBLE);
        } else {
            reason.setVisibility(View.GONE);
        }

        myScore.setText(String.valueOf(result.my()));
        rivalLabel.setText(String.format(Locale.CHINA, "%s（%s）",
                parent.getContext().getString(R.string.battle_result_rival),
                rivalName == null || rivalName.isEmpty() ? "对手" : rivalName));
        rivalScore.setText(String.valueOf(result.rival()));

        back.setOnClickListener(v -> {
            if (onBack != null) {
                onBack.run();
            }
        });

        parent.addView(layer, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        return layer;
    }
}
