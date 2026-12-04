package edu.hitsz.application;

/**
 * @brief 成就定义：每个枚举常量自带中文名与达成条件描述。
 * <p>
 * 用枚举而不是字符串常量，好处是 {@code AchievementManager} 可以用
 * {@code Set<Achievement>} 去重，编译期也能防止写错成就名。
 * <p>
 * 描述文本直接给界面展示，不参与判定逻辑；是否达成由 {@code Game} 里
 * 对应的 {@code unlock} 调用决定。
 */
public enum Achievement {
    /** @brief 单局得分达到 1000。 */
    SCORE_1000("单局千分", "单局得分达到 1000"),
    /** @brief 首次击毁 Boss。 */
    FIRST_BOSS_DOWN("首杀 Boss", "首次击毁 Boss 敌机"),
    /** @brief 一枚炸弹击毁至少三架敌机。 */
    BOMB_SWEEP("炸弹清场", "一枚炸弹击毁至少三架敌机"),
    /** @brief 一份冰冻道具冻住至少三架敌机。 */
    FROST_CONTROL("冰冻控场", "一份冰冻道具冻住至少三架敌机"),
    /** @brief 击毁一架精英敌机。 */
    ACE_HUNTER("精英猎手", "击毁一架精英敌机");

    /** @brief 界面显示的名称。 */
    private final String displayName;
    /** @brief 达成条件说明。 */
    private final String description;

    /**
     * @brief 枚举构造，由上面的常量声明调用。
     *
     * @param displayName 显示名称
     * @param description 达成条件说明
     */
    Achievement(String displayName, String description) {
        this.displayName = displayName;
        this.description = description;
    }

    /**
     * @brief 返回显示名称。
     * @return 中文名
     */
    public String getDisplayName() {
        return displayName;
    }

    /**
     * @brief 返回达成条件说明。
     * @return 中文描述
     */
    public String getDescription() {
        return description;
    }
}
