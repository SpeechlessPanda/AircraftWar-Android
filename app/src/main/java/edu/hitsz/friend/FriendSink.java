package edu.hitsz.friend;

import java.util.List;

/**
 * @brief 好友数据的最小写入口，供同步服务使用。
 * <p>
 * 存在这个接口而不是直接依赖 {@link edu.hitsz.dao.FriendStore}，是为了让
 * {@link FriendSyncService} 保持纯 Java：存储实现走 Android SQLite，编排逻辑
 * 走 JVM 单测，两者通过本接口隔开。这与项目里 `SpriteLoader`、`GameEvent`
 * 的接缝思路一致。
 */
public interface FriendSink {

    /**
     * @brief 读出某个好友已存的最高分。
     *
     * @param deviceId 设备标识
     * @return 分数列表，永不为 {@code null}
     */
    List<FriendScore> scoresOf(String deviceId);

    /**
     * @brief 用合并后的快照覆盖某个好友的分数。
     *
     * @param deviceId 设备标识
     * @param scores   合并结果
     */
    void replaceScores(String deviceId, List<FriendScore> scores);

    /**
     * @brief 查好友。
     *
     * @param deviceId 设备标识
     * @return 好友；不存在时返回 {@code null}
     */
    Friend find(String deviceId);

    /**
     * @brief 写入或更新好友。
     *
     * @param friend 好友
     */
    void save(Friend friend);
}
