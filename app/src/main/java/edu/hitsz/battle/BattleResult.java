package edu.hitsz.battle;

/**
 * @brief 结算结果。
 * <p>
 * 胜负<b>完全由服务端裁决</b>，客户端不自己比较分数——那样两边可能算得不一样。
 *
 * @param win    本方是否获胜
 * @param my     本方最终分数
 * @param rival  对方最终分数
 * @param reason 结算原因：{@code both_dead}（都阵亡）、{@code rival_left}（对手断线）、
 *               {@code draw}（同分）
 */
public record BattleResult(boolean win, int my, int rival, String reason) {

    /** @brief 结算原因：双方都阵亡。 */
    public static final String REASON_BOTH_DEAD = "both_dead";
    /** @brief 结算原因：对手离开或断线。 */
    public static final String REASON_RIVAL_LEFT = "rival_left";
    /** @brief 结算原因：同分。 */
    public static final String REASON_DRAW = "draw";

    /**
     * @brief 是否是平局。
     *
     * @return {@code true} 表示同分
     */
    public boolean draw() {
        return REASON_DRAW.equals(reason);
    }

    /**
     * @brief 胜负的一句话描述，直接贴到结算框标题上。
     *
     * @return 「胜利」/「失败」/「平局」
     */
    public String title() {
        if (draw()) {
            return "平局";
        }
        return win ? "胜利" : "失败";
    }
}
