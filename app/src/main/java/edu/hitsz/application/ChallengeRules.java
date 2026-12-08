package edu.hitsz.application;

/**
 * @brief 特殊挑战页的展示决策：还剩几次、按钮该写什么、该给什么提示。
 * <p>
 * 把这些规则从 {@code View} 里抽出来的原因很实际：它们是玩家最容易误解的
 * 部分（「还剩几次」「用完了还能不能看榜」），必须能被单元测试逐条钉住；
 * 留在 {@code Activity} 里就只能靠人眼点。
 * <p>
 * 本类不依赖 Android，也不读写存储：入参是已经读好的次数与成绩。
 */
public final class ChallengeRules {

    /** @brief 每人每个挑战的次数上限，与仓库协议一致。 */
    public static final int MAX_ATTEMPTS = 3;

    /**
     * @brief 主按钮的三种状态。
     */
    public enum Action {
        /** @brief 还能挑战，按钮是「开始挑战」。 */
        START,
        /** @brief 只剩一次，按钮额外提示「最后一次」。 */
        START_LAST,
        /** @brief 次数用尽，按钮变成「查看挑战榜单」。 */
        VIEW_BOARD
    }

    /** @brief 工具类不允许实例化。 */
    private ChallengeRules() {
    }

    /**
     * @brief 计算剩余次数。
     *
     * @param used 已用次数，负数按 0 处理
     * @param max  上限，小于 1 时按 {@link #MAX_ATTEMPTS} 处理
     * @return 剩余次数，不小于 0
     */
    public static int remaining(int used, int max) {
        int limit = max < 1 ? MAX_ATTEMPTS : max;
        return Math.max(0, limit - Math.max(0, used));
    }

    /**
     * @brief 判断能否开始新的一局。
     *
     * @param used 已用次数
     * @param max  上限
     * @return 还有剩余次数时返回 {@code true}
     */
    public static boolean canStart(int used, int max) {
        return remaining(used, max) > 0;
    }

    /**
     * @brief 按钮状态。
     *
     * @param used 已用次数
     * @param max  上限
     * @return 状态
     */
    public static Action action(int used, int max) {
        int left = remaining(used, max);
        if (left <= 0) {
            return Action.VIEW_BOARD;
        }
        return left == 1 ? Action.START_LAST : Action.START;
    }

    /**
     * @brief 次数提示文案。
     *
     * @param used 已用次数
     * @param max  上限
     * @return 形如 {@code 剩余挑战次数：2 / 3} 或「本挑战次数已用完，可查看榜单」
     */
    public static String attemptsText(int used, int max) {
        int limit = max < 1 ? MAX_ATTEMPTS : max;
        int left = remaining(used, limit);
        if (left <= 0) {
            return "本挑战次数已用完，可查看榜单";
        }
        return "剩余挑战次数：" + left + " / " + limit;
    }

    /**
     * @brief 本机最好成绩文案。
     *
     * @param best 最好成绩，负数表示没有
     * @return 文案
     */
    public static String bestText(int best) {
        return best < 0 ? "还没有成绩" : "我的最好成绩：" + best + " 分";
    }

    /**
     * @brief 次数与成绩的合并规则：取较大者，再夹到上限。
     * <p>
     * 本机与远端各存一份次数，目的是防两头作弊：本机记录让断网也能立刻扣，
     * 远端记录让重装/换设备不会恢复。合并取大值同时满足两边。
     *
     * @param local  本机次数，{@code null} 视为 0
     * @param remote 远端次数，{@code null} 表示未知
     * @param max    上限
     * @return 合并后的次数
     */
    public static int mergeAttempts(Integer local, Integer remote, int max) {
        int limit = max < 1 ? MAX_ATTEMPTS : max;
        int localValue = local == null ? 0 : Math.max(0, local);
        if (remote == null) {
            return Math.min(limit, localValue);
        }
        return Math.min(limit, Math.max(localValue, Math.max(0, remote)));
    }

    /**
     * @brief 是否需要把成绩补传到远端。
     * <p>
     * 有成绩但没上传成功（断网、令牌失效）时，进页面就该再试一次，
     * 而不是等玩家再打一局。
     *
     * @param best     本机最好成绩，负数表示没有
     * @param uploaded 是否已上传成功
     * @return 需要补传时返回 {@code true}
     */
    public static boolean needsUpload(int best, boolean uploaded) {
        return best >= 0 && !uploaded;
    }
}
