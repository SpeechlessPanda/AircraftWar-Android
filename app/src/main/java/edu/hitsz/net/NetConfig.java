package edu.hitsz.net;

import java.util.Arrays;
import java.util.List;

/**
 * @brief 网络仓库的固定坐标与容量参数。
 * <p>
 * 这些值必须与 {@code aircraftwar_network/docs/PROTOCOL.md} 和
 * {@code scripts/netlib.py} 保持一致：分片数、Top 上限、玩家名哈希算法
 * 任一处改动都会让客户端与仓库对不上。
 */
public final class NetConfig {

    /** @brief 仓库所有者。 */
    public static final String OWNER = "SpeechlessPanda";
    /** @brief 仓库名。 */
    public static final String REPO = "aircraftwar_network";
    /** @brief 数据所在分支。 */
    public static final String BRANCH = "master";

    /** @brief 总榜分片数量，与仓库脚本一致。 */
    public static final int SHARD_COUNT = 4;
    /** @brief 每个榜单最多展示与保留多少名。 */
    public static final int TOP_LIMIT = 100;

    /** @brief 三种常规模式，顺序即界面上的顺序。 */
    public static final List<String> MODES = Arrays.asList("easy", "normal", "hard");
    /** @brief 特殊挑战分片里使用的唯一模式键。 */
    public static final String CHALLENGE_MODE = "challenge";

    /** @brief 总榜分片目录。 */
    public static final String LEADERBOARD_PREFIX = "leaderboards/shards";

    /** @brief 工具类不允许实例化。 */
    private NetConfig() {
    }

    /**
     * @brief 公开只读地址前缀（Gitee raw，匿名可读）。
     * @return 以斜杠结尾的 URL 前缀
     */
    public static String rawBase() {
        return "https://gitee.com/" + OWNER + "/" + REPO + "/raw/" + BRANCH + "/";
    }

    /**
     * @brief OpenAPI 里某个文件的操作地址。
     *
     * @param path 仓库内相对路径
     * @return 不含查询串的接口地址
     */
    public static String apiContents(String path) {
        return "https://gitee.com/api/v5/repos/" + OWNER + "/" + REPO + "/contents/" + path;
    }

    /**
     * @brief 总榜第 index 个分片的仓库路径。
     *
     * @param index 分片下标，{@code [0, SHARD_COUNT)}
     * @return 相对路径
     */
    public static String leaderboardShardPath(int index) {
        return LEADERBOARD_PREFIX + "/" + index + ".json";
    }
}
