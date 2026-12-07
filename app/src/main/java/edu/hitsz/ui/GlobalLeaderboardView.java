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

import java.util.List;

import edu.hitsz.R;
import edu.hitsz.application.ImageManager;
import edu.hitsz.net.GlobalLeaderboard;
import edu.hitsz.render.Sprite;

/**
 * @brief 全服排行榜页（View）：三模式切换 + 前 100 名列表 + 参与/刷新/返回。
 * <p>
 * MVC 里本类是 View：<b>不持有网络服务</b>，只通过 {@link Listener} 把
 * 「用户点了参与」「用户要刷新」「切换了模式」交给 Controller
 * （{@code ui.OnlineLeaderboardActivity}），由 Controller 拉数据后回填。
 * <p>
 * 为什么切换模式不重新请求：一次拉取已经把三种模式的数据都拿到内存里，
 * 切标签只是换 {@code rows} 的数据源，没有网络等待。
 */
public class GlobalLeaderboardView extends FrameLayout {

    /**
     * @brief 页面向外发出的请求。
     */
    public interface Listener {
        /** @brief 用户点了「参与总榜排名」。 */
        void onParticipate();

        /** @brief 用户点了「刷新」。 */
        void onRefresh();

        /** @brief 用户点了「返回」。 */
        void onBack();

        /**
         * @brief 用户切换了模式标签。
         *
         * @param mode 模式键
         */
        void onModeSelected(String mode);
    }

    /** @brief 宿主回调。 */
    private final Listener listener;

    /** @brief 背景。 */
    private final ImageView background;
    /** @brief 标题。 */
    private final TextView title;
    /** @brief 状态说明（拉取失败原因、上传结果等）。 */
    private final TextView status;
    /** @brief 空列表提示。 */
    private final TextView empty;
    /** @brief 加载指示。 */
    private final ProgressBar progress;
    /** @brief 列表。 */
    private final ListView listView;
    /** @brief 参与按钮。 */
    private final TextView participate;
    /** @brief 三个模式标签。 */
    private final TextView tabEasy;
    /** @brief 三个模式标签。 */
    private final TextView tabNormal;
    /** @brief 三个模式标签。 */
    private final TextView tabHard;

    /** @brief 列表数据，Adapter 共享引用。 */
    private final List<GlobalLeaderboard.Row> rows = new java.util.ArrayList<>();
    /** @brief 列表适配器。 */
    private final GlobalRankAdapter adapter;

    /** @brief 当前模式。 */
    private String mode = "normal";
    /** @brief 当前榜单。 */
    private GlobalLeaderboard data;

    /**
     * @brief 创建页面。
     *
     * @param context  宿主
     * @param listener 回调
     */
    public GlobalLeaderboardView(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        LayoutInflater.from(context).inflate(R.layout.view_global_leaderboard, this, true);

        background = findViewById(R.id.global_background);
        title = findViewById(R.id.global_title);
        status = findViewById(R.id.global_status);
        empty = findViewById(R.id.global_empty);
        progress = findViewById(R.id.global_progress);
        listView = findViewById(R.id.global_list);
        participate = findViewById(R.id.global_participate);
        tabEasy = findViewById(R.id.global_tab_easy);
        tabNormal = findViewById(R.id.global_tab_normal);
        tabHard = findViewById(R.id.global_tab_hard);

        adapter = new GlobalRankAdapter(context, rows);
        listView.setAdapter(adapter);

        title.setText(R.string.global_title);
        tabEasy.setOnClickListener(v -> selectMode("easy"));
        tabNormal.setOnClickListener(v -> selectMode("normal"));
        tabHard.setOnClickListener(v -> selectMode("hard"));
        participate.setOnClickListener(v -> listener.onParticipate());
        findViewById(R.id.global_refresh).setOnClickListener(v -> listener.onRefresh());
        findViewById(R.id.global_back).setOnClickListener(v -> listener.onBack());

        applyBackground();
        renderTabs();
    }

    /**
     * @brief 显示加载中状态。
     */
    public void showLoading() {
        progress.setVisibility(VISIBLE);
        empty.setVisibility(GONE);
        status.setText(R.string.global_loading);
        participate.setEnabled(false);
    }

    /**
     * @brief 结束加载并展示数据。
     *
     * @param leaderboard 合并后的榜单，可以为 {@code null}
     * @param message     状态说明，空串表示正常
     */
    public void showData(GlobalLeaderboard leaderboard, String message) {
        progress.setVisibility(GONE);
        data = leaderboard;
        status.setText(message == null ? "" : message);
        participate.setEnabled(false);
        refreshRows();
    }

    /**
     * @brief 设置状态文字（上传结果等）。
     *
     * @param text 文本
     */
    public void setStatus(CharSequence text) {
        status.setText(text);
    }

    /**
     * @brief 参与按钮的可用状态与文案。
     *
     * @param enabled 是否可点
     * @param label   文案
     */
    public void setParticipate(boolean enabled, CharSequence label) {
        participate.setEnabled(enabled);
        participate.setAlpha(enabled ? 1f : 0.55f);
        participate.setText(label);
    }

    /**
     * @brief 设置上传进行中（按钮禁用）。
     */
    public void setUploading() {
        participate.setEnabled(false);
        participate.setAlpha(0.55f);
        participate.setText(R.string.global_uploading);
    }

    /**
     * @brief 外部指定初始模式（例如从结算页进来时定位到本局难度）。
     * <p>
     * 只改标签与列表内容，不重新请求：数据已按三种模式全量取回。
     *
     * @param next 模式键，{@code null} 或未知值被忽略
     */
    public void setMode(String next) {
        if (next == null || next.equals(mode)
                || !("easy".equals(next) || "normal".equals(next) || "hard".equals(next))) {
            return;
        }
        mode = next;
        renderTabs();
        refreshRows();
    }

    /**
     * @brief 切换模式并通知宿主。
     *
     * @param next 模式键
     */
    private void selectMode(String next) {
        if (next.equals(mode)) {
            return;
        }
        mode = next;
        renderTabs();
        refreshRows();
        listener.onModeSelected(next);
    }

    /**
     * @brief 按当前模式刷新列表内容。
     */
    private void refreshRows() {
        rows.clear();
        int selfRank = 0;
        if (data != null) {
            rows.addAll(data.rows(mode));
            selfRank = data.rankOfSelf(mode);
        }
        adapter.notifyDataSetChanged();
        boolean isEmpty = rows.isEmpty();
        empty.setVisibility(isEmpty ? VISIBLE : GONE);
        empty.setText(R.string.global_empty);
        if (selfRank > 0 && data != null) {
            GlobalLeaderboard.Row self = data.selfRow(mode);
            status.setText(getContext().getString(R.string.global_self_rank, selfRank,
                    self == null ? 0 : self.score));
        } else if (!isEmpty) {
            status.setText(getContext().getString(R.string.global_count, rows.size()));
        }
    }

    /**
     * @brief 刷新三个标签的选中态。
     */
    private void renderTabs() {
        applyTab(tabEasy, "easy".equals(mode));
        applyTab(tabNormal, "normal".equals(mode));
        applyTab(tabHard, "hard".equals(mode));
    }

    /**
     * @brief 给一个标签套用选中/未选中外观。
     *
     * @param tab    标签
     * @param active 是否选中
     */
    private void applyTab(TextView tab, boolean active) {
        tab.setBackgroundResource(active
                ? R.drawable.global_tab_bg_active : R.drawable.global_tab_bg);
        tab.setTextColor(active ? 0xFFFFFFFF : 0xCCFFFFFF);
    }

    /**
     * @brief 背景跟随当前模式。
     */
    private void applyBackground() {
        Sprite sprite = ImageManager.getBackgroundImageForDifficulty(mode);
        if (sprite != null && sprite.nativeImage() instanceof Bitmap) {
            background.setImageBitmap((Bitmap) sprite.nativeImage());
        }
    }

    /**
     * @brief 排名行适配器：ViewHolder 复用。
     */
    private static final class GlobalRankAdapter extends BaseAdapter {

        /** @brief 布局加载器。 */
        private final LayoutInflater inflater;
        /** @brief 数据，与页面共享引用。 */
        private final List<GlobalLeaderboard.Row> rows;

        /**
         * @brief 创建适配器。
         *
         * @param context 宿主
         * @param rows    数据
         */
        GlobalRankAdapter(Context context, List<GlobalLeaderboard.Row> rows) {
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
            // 自己那一行加亮，方便在一百行里一眼找到。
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
             * @brief 绑定控件。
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
