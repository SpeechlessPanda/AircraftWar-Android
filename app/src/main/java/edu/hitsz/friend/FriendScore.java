package edu.hitsz.friend;

/**
 * @brief 好友在某个模式下的最高分。
 * <p>
 * {@code achievedAt} 是「这个最高分是哪一局打的」，与「我什么时候和他同步」
 * 是两件事：前者说明成绩新旧，后者说明这份数据可不可信。好友一周没上线时，
 * 两者会差很远，界面上两个都要能看到。
 */
public final class FriendScore {

    private final String difficulty;
    private final int score;
    private final String achievedAt;

    /**
     * @brief 构造一条最高分。
     *
     * @param difficulty 难度键，{@code easy} / {@code normal} / {@code hard}
     * @param score      分数
     * @param achievedAt 达成该分数的时刻
     */
    public FriendScore(String difficulty, int score, String achievedAt) {
        this.difficulty = difficulty == null ? "" : difficulty;
        this.score = score;
        this.achievedAt = achievedAt == null ? "" : achievedAt;
    }

    public String difficulty() {
        return difficulty;
    }

    public int score() {
        return score;
    }

    public String achievedAt() {
        return achievedAt;
    }
}
