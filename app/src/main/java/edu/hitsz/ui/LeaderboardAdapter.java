package edu.hitsz.ui;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;

import java.util.List;

import edu.hitsz.R;

/**
 * @brief 排行榜列表适配器（实验四：ListView + 自定义 BaseAdapter）。
 * <p>
 * 用 {@link BaseAdapter} 而不是 {@code ArrayAdapter}：行内的 × 需要知道
 * “删的是第几名”，而 {@code ArrayAdapter} 只认字符串，拿不到行号，也不能
 * 在 Adapter 内部给行内控件绑事件。
 * <p>
 * ViewHolder 复用：{@link #getView} 只在 {@code convertView} 为空时 inflate 一次，
 * 滚动时复用整行视图，不必重复 {@code findViewById}。
 */
public class LeaderboardAdapter extends BaseAdapter {

    /**
     * @brief 行内 × 的删除回调。
     */
    public interface OnDeleteListener {
        /**
         * @brief 请求删除某一名次。
         *
         * @param rank 名次，从 1 开始
         */
        void onDelete(int rank);
    }

    /** @brief 布局加载器。 */
    private final LayoutInflater inflater;
    /** @brief 行数据，与 {@code LeaderboardView} 共享同一个列表引用。 */
    private final List<LeaderboardRows.Row> rows;
    /** @brief 删除回调。 */
    private final OnDeleteListener deleteListener;

    /**
     * @brief 创建适配器。
     *
     * @param context        宿主 Context，用于取布局加载器
     * @param rows           行数据，共享引用，数据变化后由外部调 {@code notifyDataSetChanged}
     * @param deleteListener 删除回调
     */
    public LeaderboardAdapter(Context context, List<LeaderboardRows.Row> rows, OnDeleteListener deleteListener) {
        this.inflater = LayoutInflater.from(context);
        this.rows = rows;
        this.deleteListener = deleteListener;
    }

    /**
     * @brief 返回行数。
     * @return 数据条数
     */
    @Override
    public int getCount() {
        return rows.size();
    }

    /**
     * @brief 返回指定位置的行数据。
     *
     * @param position 位置下标，从 0 开始
     * @return 行数据
     */
    @Override
    public LeaderboardRows.Row getItem(int position) {
        return rows.get(position);
    }

    /**
     * @brief 返回行 ID，这里直接用位置。
     * @param position 位置下标
     * @return 与位置相同的 ID
     */
    @Override
    public long getItemId(int position) {
        return position;
    }

    /**
     * @brief 创建或复用行视图并绑定数据。
     * <p>
     * 这是 BaseAdapter 的核心方法，ListView 每显示一行就调用一次。
     * 流程分三步：{@code convertView} 为空时 inflate 一份新布局并把控件引用
     * 塞进 {@link Holder} 作为 tag；否则直接取出已有的 Holder。之后把这一行的
     * 四个字段写进控件，最后给 × 绑一个点击回调。
     * <p>
     * 高亮的处理要特别注意：复用行时，上一行可能是第一名、这一行不是，
     * 因此两个分支都必须显式设置背景与文字颜色，不能只在“是第一名”时设置。
     * 否则滚动后高亮会粘在不该亮的行上。
     * <p>
     * 删除回调用 {@code row.getRank()} 而不是 {@code position}：名次是业务值，
     * 即使将来列表顺序与位置不一致也不会删错。
     *
     * @param position    位置下标
     * @param convertView 可复用的旧行视图，可以为 {@code null}
     * @param parent      父容器，用于正确解析布局参数
     * @return 绑定完成的视图
     */
    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        View view = convertView;
        if (view == null) {
            view = inflater.inflate(R.layout.item_leaderboard, parent, false);
            view.setTag(new Holder(view));
        }
        Holder holder = (Holder) view.getTag();
        LeaderboardRows.Row row = rows.get(position);

        holder.rank.setText(String.valueOf(row.getRank()));
        holder.name.setText(row.getPlayerName());
        holder.score.setText(String.valueOf(row.getScore()));
        holder.time.setText(row.getFormattedTime());
        // 第一名高亮：换底色并把分数描成金色。复用时必须两个分支都显式设置，
        // 否则滚动后原先的第一行会把高亮状态带给别的行。
        boolean firstPlace = row.getRank() == 1;
        holder.background.setBackgroundResource(
                firstPlace ? R.drawable.leaderboard_row_bg_first : R.drawable.leaderboard_row_bg);
        holder.score.setTextColor(firstPlace ? FIRST_PLACE_COLOR : NORMAL_SCORE_COLOR);
        // 名次在排序后就是位置，但用 row.getRank() 更稳妥：复用行时不会绑错名次。
        holder.delete.setOnClickListener(v -> deleteListener.onDelete(row.getRank()));
        return view;
    }

    /** @brief 第一名分数颜色：金色。 */
    private static final int FIRST_PLACE_COLOR = 0xFFFFC107;
    /** @brief 其他行分数颜色：白色。 */
    private static final int NORMAL_SCORE_COLOR = 0xFFFFFFFF;

    /**
     * @brief 行内控件的缓存。
     * <p>
     * 做成静态内部类，不持有 Adapter 或 Context：ViewHolder 会被塞进行视图的
     * tag 里，若持有外部类引用，ListView 的回收池会连带留住更多对象。
     */
    private static final class Holder {
        /** @brief 名次文本。 */
        private final TextView rank;
        /** @brief 玩家名。 */
        private final TextView name;
        /** @brief 分数。 */
        private final TextView score;
        /** @brief 时间。 */
        private final TextView time;
        /** @brief 行背景容器，用于切整行底色。 */
        private final View background;
        /** @brief 行末删除按钮。 */
        private final View delete;

        /**
         * @brief 一次性找出所有子控件。
         *
         * @param root 行视图根节点
         */
        Holder(View root) {
            rank = root.findViewById(R.id.row_rank);
            name = root.findViewById(R.id.row_name);
            score = root.findViewById(R.id.row_score);
            time = root.findViewById(R.id.row_time);
            background = root.findViewById(R.id.row_background);
            delete = root.findViewById(R.id.row_delete);
        }
    }
}
