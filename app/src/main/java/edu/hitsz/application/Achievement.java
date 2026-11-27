package edu.hitsz.application;

public enum Achievement {
    SCORE_1000("单局千分", "单局得分达到 1000"),
    FIRST_BOSS_DOWN("首杀 Boss", "首次击毁 Boss 敌机"),
    BOMB_SWEEP("炸弹清场", "一枚炸弹击毁至少三架敌机"),
    FROST_CONTROL("冰冻控场", "一份冰冻道具冻住至少三架敌机"),
    ACE_HUNTER("精英猎手", "击毁一架精英敌机");

    private final String displayName;
    private final String description;

    Achievement(String displayName, String description) {
        this.displayName = displayName;
        this.description = description;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getDescription() {
        return description;
    }
}