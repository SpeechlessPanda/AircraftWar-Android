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
 * @brief 排行榜页（实验四）：背景跟随难度，面板半透明，行内 × 删除。
 * <p>
 * MVC 角色（知识点5）：本类是 <b>View</b>，只负责“显示 Model 的数据结果”。
 * 它<b>不持有 DAO</b>：列表数据由 Controller 查询后经 {@link #show} 传入，
 * 删除也先回调 {@link Listener#onDeleteRequested(int)}，由 Controller 删完
 * 再回传新列表。
 * <p>
 * 与旧版的关键区别：这里<b>不再录入成绩</b>。成绩在游戏结束时由 {@code Game}
 * 写入，本类只负责展示与删除。旧版“阵亡写一条 + 弹框再写一条”的重复记录
 * 就是从这里产生的。
 * <p>
 * 整页是一个 {@link FrameLayout}：底层是背景图，中间是 XML 布局里的面板，
 * 添加记录时再叠一层浮层。三层都在同一个容器里，浮层天然盖住列表。
 */
public class LeaderboardView extends FrameLayout {

    /**
     * @brief 页面要向外发出的三种请求。
     * <p>
     * 用接口而不是直接持有 {@code MainActivity}，是为了让本类只依赖“有人能处理
     * 这三件事”，不依赖具体的宿主。这也是 MVC 里 View 不直接调 Model 的做法：
     * 删除与新增都交给 Controller 执行。
     */
    public interface Listener {

        /** @brief 返回主界面。 */
        void onBackToMenu();

        /**
         * @brief 去全服总榜页。
         * <p>
         * 结算后玩家最想知道的是「我在全服排第几」，把它放在本机榜单下面，
         * 不用退回主界面再逐层进入。
         */
        void onViewGlobal();

        /**
         * @brief 请求删除第 rank 名。
         *
         * @param rank 名次，从 1 开始
         */
        void onDeleteRequested(int rank);

        /**
         * @brief 请求添加一条记录。
         *
         * @param playerName 已清洗过的玩家名
         * @param score      已校验过的分数
         */
        void onAddRequested(String playerName, int score);
    }

    /** @brief 宿主提供的回调实现。 */
    private final Listener listener;

    /** @brief 背景图。 */
    private final ImageView background;
    /** @brief 标题，含难度名。 */
    private final TextView titleLabel;
    /** @brief 成就摘要。 */
    private final TextView achievementLabel;
    /** @brief 榜单为空时的提示。 */
    private final TextView emptyLabel;
    /** @brief 榜单列表。 */
    private final ListView listView;

    /** @brief 当前展示的行数据，Adapter 直接读这个列表。 */
    private final List<LeaderboardRows.Row> rows = new ArrayList<>();
    /** @brief 列表适配器。 */
    private final LeaderboardAdapter adapter;

    /** @brief 「添加记录」浮层，{@code null} 表示未打开。 */
    private View addRecordLayer;

    /** @brief 当前难度，决定背景与标题。 */
    private String currentDifficulty = "normal";

    /**
     * @brief 创建页面并绑定 XML 布局。
     * <p>
     * {@code inflate(..., this, true)} 的第三个参数为 {@code true} 表示把布局
     * 直接挂到本容器上，因此之后可以直接 {@code findViewById} 找控件。
     * <p>
     * Adapter 的删除回调用 lambda 转成 {@link Listener#onDeleteRequested(int)}，
     * 这样 Adapter 不必知道 Controller 的存在。
     *
     * @param context  宿主 Context
     * @param listener 三种请求的处理者
     */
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
        findViewById(R.id.leaderboard_view_global).setOnClickListener(v -> listener.onViewGlobal());
        findViewById(R.id.leaderboard_add_record).setOnClickListener(v -> openAddRecordDialog());
    }

    /**
     * @brief 弹出「添加记录」浮层。
     * <p>
     * 校验分两步：玩家名先清洗再判断是否可用，分数单独解析。两步都在浮层内完成，
     * 只有都合法才关闭浮层并把数据交给 Controller。
     * <p>
     * 分数用 {@code Integer} 而不是 {@code int} 接收解析结果，
     * 因为 {@code null} 正好表示“解析失败”，比用一个特殊值（如 -1）更清楚。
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

    /**
     * @brief 关闭并移除「添加记录」浮层。
     */
    private void dismissAddRecordDialog() {
        if (addRecordLayer == null) {
            return;
        }
        removeView(addRecordLayer);
        addRecordLayer = null;
    }

    /**
     * @brief 取出输入框文本并去掉首尾空白。
     *
     * @param input 输入框
     * @return 文本，控件为空时返回空串
     */
    private static String textOf(EditText input) {
        CharSequence text = input.getText();
        return text == null ? "" : text.toString().trim();
    }

    /**
     * @brief 解析分数。
     * <p>
     * 空串、非数字、负数都返回 {@code null}。{@code Integer.parseInt} 会拒绝
     * 超出 int 范围的输入，因此不需要额外判上界。
     *
     * @param raw 输入文本
     * @return 非负分数；非法输入返回 {@code null}
     */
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
     * @brief 展示某一难度的榜单。
     * <p>
     * 成绩已在游戏结束时入库，这里只读不写。展示顺序完全沿用 Controller
     * 传入的列表顺序，因此 DAO 的排序规则就是页面上的名次。
     *
     * @param difficulty         难度字符串
     * @param records            由 Controller 查询好的记录，已按名次排序
     * @param achievementSummary 本局成就摘要
     */
    public void show(String difficulty, List<ScoreRecord> records, String achievementSummary) {
        currentDifficulty = normalizeDifficulty(difficulty);
        titleLabel.setText(getContext().getString(R.string.leaderboard_title, difficultyLabel(currentDifficulty)));
        achievementLabel.setText(LeaderboardRows.formatAchievementSummary(achievementSummary));
        applyBackground();
        updateRecords(records);
    }

    /**
     * @brief 用新数据刷新列表。
     * <p>
     * 先原地清空再填入新行，而不是换一个新列表：Adapter 持有的是同一个
     * {@code rows} 引用，清空再填就足够，之后一次
     * {@code notifyDataSetChanged()} 让 ListView 重新绑定。
     * <p>
     * {@code records} 允许为 {@code null}，此时只显示空状态。
     *
     * @param records 新数据，可以为 {@code null}
     */
    public void updateRecords(List<ScoreRecord> records) {
        rows.clear();
        if (records != null) {
            rows.addAll(LeaderboardRows.fromRecords(records));
        }
        adapter.notifyDataSetChanged();
        emptyLabel.setVisibility(rows.isEmpty() ? VISIBLE : GONE);
    }

    /**
     * @brief 按难度换背景图。
     * <p>
     * 背景来自 {@code ImageManager} 的静态字段，类型是平台无关的 {@code Sprite}，
     * 这里先判断 {@code nativeImage()} 是不是 {@code Bitmap} 再强转，
     * 避免在测试环境（原生对象为 {@code null}）里崩掉。
     */
    private void applyBackground() {
        Sprite sprite = ImageManager.getBackgroundImageForDifficulty(currentDifficulty);
        if (sprite != null && sprite.nativeImage() instanceof Bitmap) {
            background.setImageBitmap((Bitmap) sprite.nativeImage());
        }
    }

    /**
     * @brief 把难度代码翻译成中文标签。
     *
     * @param difficulty 难度字符串
     * @return 中文难度名
     */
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

    /**
     * @brief 规范化难度，空值回落到 normal。
     *
     * @param difficulty 原始难度
     * @return 小写难度字符串
     */
    private static String normalizeDifficulty(String difficulty) {
        if (difficulty == null || difficulty.trim().isEmpty()) {
            return "normal";
        }
        return difficulty.trim().toLowerCase();
    }
}
