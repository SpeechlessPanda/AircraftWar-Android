package edu.hitsz.application;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * @brief 一局之内的成就记录，负责去重、按解锁顺序保存并生成结算文案。
 * <p>
 * 用 {@link LinkedHashSet} 而不是 {@link java.util.HashSet}：解锁顺序要保留，
 * 结算页按玩家达成的先后展示，比按枚举声明顺序更自然。
 * <p>
 * 本类不持久化，一局结束后随 {@code Game} 一起丢弃；跨局成就需要另加存储。
 */
public class AchievementManager {

    /** @brief 已解锁成就，按解锁顺序排列。 */
    private final Set<Achievement> unlockedAchievements = new LinkedHashSet<>();

    /**
     * @brief 解锁一个成就。
     * <p>
     * {@code Set.add} 返回 {@code false} 表示已存在，此时直接返回，不重复打印。
     * 一个表达式里同时完成“判空”和“加入”两件事，避免先 {@code contains}
     * 再 {@code add} 的两次查找。
     *
     * @param achievement 要解锁的成就，{@code null} 会被忽略
     * @return {@code true} 表示本次是新解锁
     */
    public boolean unlock(Achievement achievement) {
        if (achievement == null || !unlockedAchievements.add(achievement)) {
            return false;
        }
        System.out.println(
                "Achievement unlocked: " + achievement.getDisplayName() + " - " + achievement.getDescription());
        return true;
    }

    /**
     * @brief 返回已解锁成就的只读列表。
     * <p>
     * 先复制再包一层不可修改视图，调用方拿到的列表与内部集合脱钩，
     * 之后解锁新成就不影响这次返回的结果。
     *
     * @return 按解锁顺序排列的成就列表
     */
    public List<Achievement> getUnlockedAchievements() {
        return Collections.unmodifiableList(new ArrayList<>(unlockedAchievements));
    }

    /**
     * @brief 生成结算页展示的成就摘要。
     *
     * @return 形如“单局千分, 首杀 Boss”的文本；没有成就时返回“暂无成就”
     */
    public String summary() {
        if (unlockedAchievements.isEmpty()) {
            return "暂无成就";
        }
        return unlockedAchievements.stream()
                .map(Achievement::getDisplayName)
                .collect(Collectors.joining(", "));
    }
}
