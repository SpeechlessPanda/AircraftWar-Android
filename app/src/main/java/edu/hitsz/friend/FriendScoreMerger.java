package edu.hitsz.friend;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * @brief 快照合并规则：<b>以收到的快照为准</b>，只做去重与防空。
 * <p>
 * 这里曾经是「同模式取较大分、同分取较早达成」。这条规则看着稳妥，实际只解决
 * 一个不存在的问题，却制造了一个真问题：
 * <ul>
 *   <li><b>不存在的</b>：每台设备只存「对方」的分数，这份数据的唯一来源就是
 *       对方本人——不存在「两份数据要挑信谁」，所以不需要挑大的。</li>
 *   <li><b>真问题</b>：取 max 意味着分数只增不减。玩家在本机删掉自己的高分记录
 *       后，同步过去的低分会被对方的 max 规则挡回去，他的榜上永远停着旧高分。
 *       也就是说，这条规则唯一的实际效果就是让「删除」失效。</li>
 * </ul>
 * <p>
 * 现在改为整体以新快照为准：对方说多少就是多少，他已经删掉的模式也跟着消失。
 */
public final class FriendScoreMerger {

    private FriendScoreMerger() {
    }

    /**
     * @brief 合并同一个模式的两次记录：新快照说了算。
     * <p>
     * 保留 {@code current} 的唯一场合是 {@code incoming} 为 {@code null}
     * （报文缺项/坏项），此时不拿空值覆盖已有数据。
     *
     * @param current  本地已有记录，可以为 {@code null}
     * @param incoming 刚收到的记录，可以为 {@code null}
     * @return 应当保留的那条；两者都为空时返回 {@code null}
     */
    public static FriendScore merge(FriendScore current, FriendScore incoming) {
        return incoming != null ? incoming : current;
    }

    /**
     * @brief 按模式合并两份快照，同模式以 {@code incoming} 为准。
     * <p>
     * 结果里每个模式最多一条，顺序与首次出现的顺序一致。
     * <p>
     * <b>同步路径固定传 {@code current = null}</b>：那是「整体以新快照为准」，
     * 对方删掉的模式会随之消失。传入非空 {@code current} 只用于「保留对方这次
     * 没发来的模式」，正常情况下不需要。
     *
     * @param current  本地快照，同步时应传 {@code null}
     * @param incoming 收到的快照，可以为 {@code null}
     * @return 合并后的快照，永不返回 {@code null}
     */
    public static List<FriendScore> mergeAll(List<FriendScore> current, List<FriendScore> incoming) {
        Map<String, FriendScore> byMode = new LinkedHashMap<>();
        if (current != null) {
            for (FriendScore score : current) {
                if (score != null) {
                    byMode.put(score.difficulty(), score);
                }
            }
        }
        if (incoming != null) {
            for (FriendScore score : incoming) {
                if (score == null) {
                    continue;
                }
                byMode.put(score.difficulty(), merge(byMode.get(score.difficulty()), score));
            }
        }
        return new ArrayList<>(byMode.values());
    }
}
