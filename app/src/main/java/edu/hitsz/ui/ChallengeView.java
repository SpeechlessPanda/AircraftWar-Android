package edu.hitsz.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import edu.hitsz.R;
import edu.hitsz.application.ChallengeRules;
import edu.hitsz.application.ImageManager;
import edu.hitsz.net.Challenge;
import edu.hitsz.net.GlobalLeaderboard;
import edu.hitsz.render.Sprite;

/**
 * @brief 特殊挑战页（View）：挑战信息 + 次数 + 全服榜单 + 规则浮层。
 * <p>
 * 本类不计算次数、不判断能否挑战：次数与「用尽后点按钮做什么」都由
 * {@link ChallengeActivity} 决定，这里只负责把状态显示出来。
 */
public class ChallengeView extends FrameLayout {

    /**
     * @brief 页面向外发出的请求。
     */
    public interface Listener {
        /** @brief 主按钮：开始挑战或查看榜单。 */
        void onAction();

        /** @brief 刷新榜单。 */
        void onRefresh();

        /** @brief 返回主界面。 */
        void onBack();

        /** @brief 打开规则浮层。 */
        void onShowRules();

        /** @brief 关闭规则浮层。 */
        void onCloseRules();
    }

    /** @brief 回调。 */
    private final Listener listener;

    /** @brief 背景。 */
    private final ImageView background;
    /** @brief 种子与难度说明。 */
    private final TextView seedLabel;
    /** @brief 次数说明。 */
    private final TextView attemptsLabel;
    /** @brief 我的最好成绩。 */
    private final TextView bestLabel;
    /** @brief 本局得分，只在刚打完一局回到本页时显示。 */
    private final TextView lastResultLabel;
    /** @brief 主按钮。 */
    private final TextView action;
    /** @brief 空列表提示。 */
    private final TextView empty;
    /** @brief 加载指示。 */
    private final ProgressBar progress;
    /** @brief 列表。 */
    private final ListView listView;
    /** @brief 规则浮层。 */
    private final View rulesLayer;
    /** @brief 规则文本。 */
    private final TextView rulesText;

    /** @brief 榜单数据，Adapter 共享引用。 */
    private final List<GlobalLeaderboard.Row> rows = new ArrayList<>();
    /** @brief 适配器。 */
    private final RankAdapter adapter;

    /**
     * @brief 创建页面。
     *
     * @param context  宿主
     * @param listener 回调
     */
    public ChallengeView(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        LayoutInflater.from(context).inflate(R.layout.view_challenge, this, true);

        background = findViewById(R.id.challenge_background);
        seedLabel = findViewById(R.id.challenge_seed_label);
        attemptsLabel = findViewById(R.id.challenge_attempts_label);
        bestLabel = findViewById(R.id.challenge_best_label);
        lastResultLabel = findViewById(R.id.challenge_last_result);
        action = findViewById(R.id.challenge_action);
        empty = findViewById(R.id.challenge_empty);
        progress = findViewById(R.id.challenge_progress);
        listView = findViewById(R.id.challenge_list);
        rulesLayer = findViewById(R.id.challenge_rules_layer);
        rulesText = findViewById(R.id.challenge_rules_text);

        adapter = new RankAdapter(context, rows);
        listView.setAdapter(adapter);

        action.setOnClickListener(v -> listener.onAction());
        findViewById(R.id.challenge_refresh).setOnClickListener(v -> listener.onRefresh());
        findViewById(R.id.challenge_back).setOnClickListener(v -> listener.onBack());
        findViewById(R.id.challenge_rules).setOnClickListener(v -> listener.onShowRules());
        findViewById(R.id.challenge_rules_close).setOnClickListener(v -> listener.onCloseRules());

        Sprite sprite = ImageManager.getBackgroundImageForDifficulty("hard");
        if (sprite != null && sprite.nativeImage() instanceof Bitmap) {
            background.setImageBitmap((Bitmap) sprite.nativeImage());
        }
    }

    /**
     * @brief 显示加载中。
     */
    public void showLoading() {
        progress.setVisibility(VISIBLE);
        empty.setVisibility(GONE);
        empty.setText(R.string.challenge_loading);
        action.setEnabled(false);
    }

    /**
     * @brief 没有可用挑战。
     *
     * @param message 说明
     */
    public void showNoChallenge(String message) {
        progress.setVisibility(GONE);
        rows.clear();
        adapter.notifyDataSetChanged();
        empty.setVisibility(VISIBLE);
        empty.setText(message == null || message.isEmpty() ? getContext().getString(
                R.string.challenge_none) : message);
        action.setEnabled(false);
        action.setText(R.string.challenge_view_board);
        seedLabel.setText("");
        attemptsLabel.setText("");
        bestLabel.setText("");
    }

    /**
     * @brief 展示挑战基本信息。
     *
     * @param challenge 挑战
     */
    public void showChallenge(Challenge challenge) {
        progress.setVisibility(GONE);
        seedLabel.setText(getContext().getString(R.string.challenge_seed,
                challenge.seed(), difficultyLabel(challenge.difficulty())));
        action.setEnabled(true);
    }

    /**
     * @brief 按次数与成绩渲染按钮和两行说明。
     * <p>
     * 文案与按钮状态由 {@link ChallengeRules} 决定，本类只负责套到控件上：
     * 「还剩几次、能不能开、用完了显不显示榜单」这些规则集中在纯逻辑层，
     * 才能在单测里逐条钉住。
     *
     * @param used 已用次数
     * @param max  次数上限
     * @param best 本机最好成绩，负数表示没有
     */
    public void renderAttempts(int used, int max, int best) {
        ChallengeRules.Action state = ChallengeRules.action(used, max);
        action.setEnabled(true);
        action.setAlpha(1f);
        switch (state) {
            case VIEW_BOARD:
                action.setText(R.string.challenge_view_board);
                break;
            case START_LAST:
                action.setText(R.string.challenge_start_last);
                break;
            case START:
            default:
                action.setText(R.string.challenge_start);
                break;
        }
        attemptsLabel.setText(ChallengeRules.attemptsText(used, max));
        bestLabel.setText(ChallengeRules.bestText(best));
    }

    /**
     * @brief 榜单加载中。
     */
    public void showBoardLoading() {
        progress.setVisibility(VISIBLE);
        empty.setVisibility(GONE);
    }

    /**
     * @brief 展示榜单。
     *
     * @param board   榜单，{@code null} 表示失败
     * @param message 说明
     */
    public void showBoard(GlobalLeaderboard board, String message) {
        progress.setVisibility(GONE);
        rows.clear();
        if (board != null) {
            rows.addAll(board.rows(edu.hitsz.net.NetConfig.CHALLENGE_MODE));
        }
        adapter.notifyDataSetChanged();
        empty.setVisibility(rows.isEmpty() ? VISIBLE : GONE);
        empty.setText(message == null || message.isEmpty()
                ? getContext().getString(R.string.global_empty) : message);
    }

    /**
     * @brief 显示刚结束那一局的得分。
     * <p>
     * 挑战局结束后会回到本页，玩家第一眼要看的是「我刚打了多少分」，
     * 而不是自己去榜单里找。这个标签只在带成绩回来时显示，正常进入时隐藏。
     *
     * @param score 本局得分
     */
    public void showLastResult(int score) {
        lastResultLabel.setText(getContext().getString(R.string.challenge_last_result, score));
        lastResultLabel.setVisibility(VISIBLE);
    }

    /**
     * @brief 打开规则浮层。
     *
     * @param challenge 挑战，用于取远端规则条目
     */
    public void showRules(Challenge challenge) {
        StringBuilder text = new StringBuilder();
        for (String rule : challenge.rules()) {
            text.append("· ").append(rule).append('\n');
        }
        if (text.length() == 0) {
            text.append(getContext().getString(R.string.challenge_none));
        }
        rulesText.setText(text.toString().trim());
        rulesLayer.setVisibility(VISIBLE);
    }

    /**
     * @brief 关闭规则浮层。
     */
    public void hideRules() {
        rulesLayer.setVisibility(GONE);
    }

    /**
     * @brief 难度键转中文。
     *
     * @param difficulty 难度键
     * @return 中文名
     */
    private String difficultyLabel(String difficulty) {
        switch (difficulty) {
            case "easy":
                return getContext().getString(R.string.difficulty_easy);
            case "normal":
                return getContext().getString(R.string.difficulty_normal);
            default:
                return getContext().getString(R.string.difficulty_hard);
        }
    }

    /**
     * @brief 榜单行适配器。
     */
    private static final class RankAdapter extends BaseAdapter {

        /** @brief 布局加载器。 */
        private final LayoutInflater inflater;
        /** @brief 数据。 */
        private final List<GlobalLeaderboard.Row> rows;

        /**
         * @brief 创建适配器。
         *
         * @param context 宿主
         * @param rows    数据
         */
        RankAdapter(Context context, List<GlobalLeaderboard.Row> rows) {
            this.inflater = LayoutInflater.from(context);
            this.rows = rows;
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
            Holder holder;
            if (convertView == null) {
                convertView = inflater.inflate(R.layout.item_global_rank, parent, false);
                holder = new Holder(convertView);
                convertView.setTag(holder);
            } else {
                holder = (Holder) convertView.getTag();
            }
            GlobalLeaderboard.Row row = rows.get(position);
            holder.rank.setText(String.valueOf(position + 1));
            holder.name.setText(row.name);
            holder.score.setText(String.valueOf(row.score));
            holder.name.setTextColor(row.self ? 0xFF7FE07F : 0xFFFFFFFF);
            holder.score.setTextColor(row.self ? 0xFF7FE07F : 0xFFFFFFFF);
            return convertView;
        }

        /** @brief 行内控件。 */
        private static final class Holder {
            /** @brief 名次。 */
            private final TextView rank;
            /** @brief 名字。 */
            private final TextView name;
            /** @brief 分数。 */
            private final TextView score;

            /**
             * @brief 绑定。
             *
             * @param root 行视图
             */
            Holder(View root) {
                rank = root.findViewById(R.id.global_row_rank);
                name = root.findViewById(R.id.global_row_name);
                score = root.findViewById(R.id.global_row_score);
            }
        }
    }
}
