package edu.hitsz.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

import edu.hitsz.R;
import edu.hitsz.application.ImageManager;
import edu.hitsz.application.PlayerNameRules;
import edu.hitsz.dao.ScoreRecord;
import edu.hitsz.render.Sprite;

/**
 * 排行榜页：背景用当前难度的图，面板半透明，行内 × 删除，全中文。
 * <p>
 * MVC 角色（知识点5）：本类是 <b>View</b>，只负责"显示 Model 的数据结果"。
 * 它<b>不持有 DAO</b>：列表数据由 Controller 查询后经 {@link #show} 传入，
 * 删除也先回调 {@link Listener#onDeleteRequested(int)}，由 Controller 删完再回传新列表。
 * <p>
 * 与旧版的关键区别：这里**不再录入成绩**。成绩在游戏结束时由 {@code Game}
 * 写入，本类只负责展示与删除——旧版"阵亡写一条 + 弹框再写一条"的重复记录
 * 就是从这里产生的。
 */
public class LeaderboardView extends FrameLayout {

    public interface Listener {

        /** 返回主界面。 */
        void onBackToMenu();

        /** 请求删除第 rank 名（从 1 开始）；由 Controller 执行后再调 {@link #updateRecords}。 */
        void onDeleteRequested(int rank);

        /**
         * 请求添加一条记录；由 Controller 写库后把新列表传回 {@link #updateRecords}。
         * 本类不持有 DAO，也不自己生成 {@link ScoreRecord}。
         */
        void onAddRequested(String playerName, int score);
    }

    private final Listener listener;

    private final ImageView background;
    private final TextView titleLabel;
    private final TextView achievementLabel;
    private final TextView emptyLabel;
    private final ListView listView;

    private final List<LeaderboardRows.Row> rows = new ArrayList<>();
    private final LeaderboardAdapter adapter;

    private View addRecordLayer;

    private String currentDifficulty = "normal";

    public LeaderboardView(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        LayoutInflater.from(context).inflate(R.layout.view_leaderboard, this, true);

        background = findViewById(R.id.leaderboard_background);
        titleLabel = findViewById(R.id.leaderboard_title);
        achievementLabel = findViewById(R.id.leaderboard_achievement);
        emptyLabel = findViewById(R.id.leaderboard_empty);
        listView = findViewById(R.id.leaderboard_list);

        adapter = new LeaderboardAdapter(context, rows, rank -> listener.onDeleteRequested(rank));
        listView.setAdapter(adapter);

        findViewById(R.id.leaderboard_back_home).setOnClickListener(v -> listener.onBackToMenu());
        findViewById(R.id.leaderboard_add_record).setOnClickListener(v -> openAddRecordDialog());
    }

    /**
     * 弹出「添加记录」浮层。分数与玩家名的校验在浮层内完成，
     * 真正写库由 {@link Listener#onAddRequested} 交给 Controller。
     */
    private void openAddRecordDialog() {
        if (addRecordLayer != null) {
            return;
        }
        addRecordLayer = LayoutInflater.from(getContext())
                .inflate(R.layout.dialog_add_record, this, false);
        EditText nameInput = addRecordLayer.findViewById(R.id.add_record_name_input);
        EditText scoreInput = addRecordLayer.findViewById(R.id.add_record_score_input);
        addRecordLayer.findViewById(R.id.add_record_cancel)
                .setOnClickListener(v -> dismissAddRecordDialog());
        addRecordLayer.findViewById(R.id.add_record_confirm).setOnClickListener(v -> {
            String playerName = PlayerNameRules.sanitize(textOf(nameInput));
            if (!PlayerNameRules.isUsable(playerName)) {
                Toast.makeText(getContext(), R.string.leaderboard_add_name_required,
                        Toast.LENGTH_SHORT).show();
                return;
            }
            Integer score = parseScore(textOf(scoreInput));
            if (score == null) {
                Toast.makeText(getContext(), R.string.leaderboard_add_score_invalid,
                        Toast.LENGTH_SHORT).show();
                return;
            }
            dismissAddRecordDialog();
            listener.onAddRequested(playerName, score);
        });
        addView(addRecordLayer);
        nameInput.requestFocus();
    }

    private void dismissAddRecordDialog() {
        if (addRecordLayer == null) {
            return;
        }
        removeView(addRecordLayer);
        addRecordLayer = null;
    }

    private static String textOf(EditText input) {
        CharSequence text = input.getText();
        return text == null ? "" : text.toString().trim();
    }

    /** 空串或非数字都返回 null；负数与超过 int 的值同样不可用。 */
    private static Integer parseScore(String raw) {
        if (raw.isEmpty()) {
            return null;
        }
        try {
            int score = Integer.parseInt(raw);
            return score < 0 ? null : score;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 展示某一难度的榜单。成绩已在游戏结束时入库，这里只读不写。
     *
     * @param records 由 Controller 查询好的记录（已按名次排序），View 不自己查库
     */
    public void show(String difficulty, List<ScoreRecord> records, String achievementSummary) {
        currentDifficulty = normalizeDifficulty(difficulty);
        titleLabel.setText(getContext().getString(R.string.leaderboard_title, difficultyLabel(currentDifficulty)));
        achievementLabel.setText(LeaderboardRows.formatAchievementSummary(achievementSummary));
        applyBackground();
        updateRecords(records);
    }

    /**
     * 用新数据刷新列表。删除记录后由 Controller 调用。
     */
    public void updateRecords(List<ScoreRecord> records) {
        rows.clear();
        if (records != null) {
            rows.addAll(LeaderboardRows.fromRecords(records));
        }
        adapter.notifyDataSetChanged();
        emptyLabel.setVisibility(rows.isEmpty() ? VISIBLE : GONE);
    }

    /** 背景跟随难度：easy→bg，normal→bg2，hard→bg3。 */
    private void applyBackground() {
        Sprite sprite = ImageManager.getBackgroundImageForDifficulty(currentDifficulty);
        if (sprite != null && sprite.nativeImage() instanceof Bitmap) {
            background.setImageBitmap((Bitmap) sprite.nativeImage());
        }
    }

    private String difficultyLabel(String difficulty) {
        switch (difficulty) {
            case "easy":
                return getContext().getString(R.string.difficulty_easy);
            case "hard":
                return getContext().getString(R.string.difficulty_hard);
            default:
                return getContext().getString(R.string.difficulty_normal);
        }
    }

    private static String normalizeDifficulty(String difficulty) {
        if (difficulty == null || difficulty.trim().isEmpty()) {
            return "normal";
        }
        return difficulty.trim().toLowerCase();
    }
}
