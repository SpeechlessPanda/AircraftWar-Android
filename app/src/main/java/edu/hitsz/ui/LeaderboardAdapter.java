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
 * 排行榜列表适配器。
 * <p>
 * 用 {@link BaseAdapter} 而不是 {@code ArrayAdapter}：行内的 × 需要知道
 * "删的是第几名"，而 {@code ArrayAdapter} 只认字符串，拿不到行号，也绑不了行内控件。
 * <p>
 * ViewHolder 复用：滚动时不再重复 findViewById。
 */
public class LeaderboardAdapter extends BaseAdapter {

    /** 行内 × 的删除回调，参数是名次（从 1 开始）。 */
    public interface OnDeleteListener {
        void onDelete(int rank);
    }

    private final LayoutInflater inflater;
    private final List<LeaderboardRows.Row> rows;
    private final OnDeleteListener deleteListener;

    public LeaderboardAdapter(Context context, List<LeaderboardRows.Row> rows, OnDeleteListener deleteListener) {
        this.inflater = LayoutInflater.from(context);
        this.rows = rows;
        this.deleteListener = deleteListener;
    }

    @Override
    public int getCount() {
        return rows.size();
    }

    @Override
    public LeaderboardRows.Row getItem(int position) {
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
            view = inflater.inflate(R.layout.item_leaderboard, parent, false);
            view.setTag(new Holder(view));
        }
        Holder holder = (Holder) view.getTag();
        LeaderboardRows.Row row = rows.get(position);

        holder.rank.setText(String.valueOf(row.getRank()));
        holder.name.setText(row.getPlayerName());
        holder.score.setText(String.valueOf(row.getScore()));
        holder.time.setText(row.getFormattedTime());
        // 第一名高亮：换底色并把分数描成金色，复用时必须两个分支都显式设置，
        // 否则滚动后原先的第一行会把高亮状态带给别的行。
        boolean firstPlace = row.getRank() == 1;
        holder.background.setBackgroundResource(
                firstPlace ? R.drawable.leaderboard_row_bg_first : R.drawable.leaderboard_row_bg);
        holder.score.setTextColor(firstPlace ? FIRST_PLACE_COLOR : NORMAL_SCORE_COLOR);
        // 名次在排序后就是位置，但用 row.getRank() 更稳妥：复用行时不会绑错名次。
        holder.delete.setOnClickListener(v -> deleteListener.onDelete(row.getRank()));
        return view;
    }

    private static final int FIRST_PLACE_COLOR = 0xFFFFC107;
    private static final int NORMAL_SCORE_COLOR = 0xFFFFFFFF;

    private static final class Holder {
        private final TextView rank;
        private final TextView name;
        private final TextView score;
        private final TextView time;
        private final View background;
        private final View delete;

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
