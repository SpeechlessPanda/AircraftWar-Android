package edu.hitsz.dao;

import java.util.List;

/**
 * @brief 排行榜数据访问接口。
 * <p>
 * 文件实现与 SQLite 实现都实现这套方法，{@code Game} 与界面层只依赖接口，
 * 不知道自己用的是哪种介质。这是实验四“改成 SQLite 只换实现类”的前提。
 * <p>
 * 约定：{@link #getAllSorted()} 决定名次，{@link #deleteByRank(int)} 按名次删，
 * 两者必须使用同一套排序规则，否则点击删除会删错行。
 */
public interface ScoreRecordDao {

    /**
     * @brief 返回存储中的原始记录顺序。
     * <p>
     * 文件实现是写入顺序，SQLite 实现按主键升序，两者语义一致。
     * 主要给内部“整体重写”逻辑使用。
     *
     * @return 未排序的记录列表
     */
    List<ScoreRecord> getAll();

    /**
     * @brief 返回按排行榜规则排序后的记录。
     * <p>
     * 排序规则是分数降序、同分时时间升序。界面展示与按名次删除都基于它。
     *
     * @return 已排序的记录列表
     */
    List<ScoreRecord> getAllSorted();

    /**
     * @brief 追加一条记录。
     *
     * @param scoreRecord 待写入的记录
     */
    void add(ScoreRecord scoreRecord);

    /**
     * @brief 按名次删除一条记录。
     *
     * @param rank 名次，从 1 开始，对应玩家在榜单里看到的位置
     * @return {@code true} 表示删除成功；名次非法或超出范围时返回 {@code false}
     */
    boolean deleteByRank(int rank);
}
