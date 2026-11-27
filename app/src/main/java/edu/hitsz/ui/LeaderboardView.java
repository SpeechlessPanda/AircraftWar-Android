package edu.hitsz.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.view.LayoutInflater;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

import edu.hitsz.R;
import edu.hitsz.application.ImageManager;
import edu.hitsz.dao.FileScoreRecordDao;
import edu.hitsz.dao.ScoreRecord;
import edu.hitsz.dao.ScoreRecordDao;
import edu.hitsz.render.Sprite;

/**
 * 排行榜页：背景用当前难度的图，面板半透明，行内 × 删除，全中文。
 * <p>
 * 与旧版的关键区别：这里**不再录入成绩**。成绩在游戏结束时由 {@code Game}
 * 写入，本类只负责展示与删除——旧版"阵亡写一条 + 弹框再写一条"的重复记录
 * 就是从这里产生的。
 */
public class LeaderboardView extends FrameLayout {

    public interface Listener {
        void onBackToMenu();
    }

    private final Listener listener;

    private final ImageView background;
    private final TextView titleLabel;
    private final TextView achievementLabel;
    private final TextView emptyLabel;
    private final ListView listView;

    private final List<LeaderboardRows.Row> rows = new ArrayList<>();
    private final LeaderboardAdapter adapter;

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

        adapter = new LeaderboardAdapter(context, rows, this::deleteByRank);
        listView.setAdapter(adapter);

        findViewById(R.id.leaderboard_back_home).setOnClickListener(v -> listener.onBackToMenu());
    }

    /**
     * 展示某一难度的榜单。成绩已在游戏结束时入库，这里只读不写。
     */
    public void show(String difficulty, String achievementSummary) {
        currentDifficulty = normalizeDifficulty(difficulty);
        titleLabel.setText(getContext().getString(R.string.leaderboard_title, difficultyLabel(currentDifficulty)));
        achievementLabel.setText(LeaderboardRows.formatAchievementSummary(achievementSummary));
        applyBackground();
        refresh();
    }

    /** 背景跟随难度：easy→bg，normal→bg2，hard→bg3。 */
    private void applyBackground() {
        Sprite sprite = ImageManager.getBackgroundImageForDifficulty(currentDifficulty);
        if (sprite != null && sprite.nativeImage() instanceof Bitmap) {
            background.setImageBitmap((Bitmap) sprite.nativeImage());
        }
    }

    private void deleteByRank(int rank) {
        ScoreRecordDao dao = new FileScoreRecordDao(currentDifficulty);
        boolean deleted = dao.deleteByRank(rank);
        Toast.makeText(getContext(),
                deleted ? R.string.leaderboard_deleted : R.string.leaderboard_delete_failed,
                Toast.LENGTH_SHORT).show();
        refresh();
    }

    private void refresh() {
        List<ScoreRecord> records = new FileScoreRecordDao(currentDifficulty).getAllSorted();
        rows.clear();
        rows.addAll(LeaderboardRows.fromRecords(records));
        adapter.notifyDataSetChanged();
        emptyLabel.setVisibility(rows.isEmpty() ? VISIBLE : GONE);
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
