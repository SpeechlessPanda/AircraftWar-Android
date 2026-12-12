package edu.hitsz.dao;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.util.ArrayList;
import java.util.List;

/**
 * @brief 基于 SQLite 的排行榜 DAO（实验四）。
 * <p>
 * 与 {@link FileScoreRecordDao} 实现同一个 {@link ScoreRecordDao} 接口，对外行为
 * 一致：分数降序、同分按时间升序、名次从 1 开始。差别只在存储介质——
 * 文件实现每次增删都要整体重写，SQLite 实现只动受影响的行。
 * <p>
 * 排序交给 SQL 的 {@code ORDER BY}：查询不再把全表读进内存再排序。
 * 末位追加 {@code _id ASC} 是为了让同分同时间的记录也有稳定顺序，
 * 否则同一屏刷新两次可能换位。这也说明 SQLite 的排序键必须和文件实现的
 * 比较器保持一致，否则按名次删除会删错。
 * <p>
 * 三个难度共用一张表，用 {@code difficulty} 列隔离。每个 DAO 实例绑定一个难度，
 * 构造时把它规范化后保存，之后所有读写都带上这个过滤条件。
 */
public class SqliteScoreRecordDao implements ScoreRecordDao {

    /** @brief 展示用排序：分数降序、时间升序、主键升序。 */
    private static final String ORDER_BY_SORTED = RankDbHelper.COL_SCORE + " DESC, "
            + RankDbHelper.COL_TIME + " ASC, " + RankDbHelper.COL_ID + " ASC";
    /** @brief 原始顺序：按写入时的自增主键。 */
    private static final String ORDER_BY_INSERTION = RankDbHelper.COL_ID + " ASC";

    /** @brief 数据库入口，全进程共用一个实例。 */
    private final RankDbHelper helper;
    /** @brief 本实例负责的难度。 */
    private final String difficulty;

    /**
     * @brief 创建某个难度的 DAO。
     *
     * @param context    任意 Context，{@code RankDbHelper} 内部会转成 ApplicationContext
     * @param difficulty 难度字符串，非法值按 normal 处理
     */
    public SqliteScoreRecordDao(Context context, String difficulty) {
        this.helper = RankDbHelper.getInstance(context);
        this.difficulty = normalizeDifficulty(difficulty);
    }

    /**
     * @brief 读取全部记录，按写入顺序。
     * <p>
     * 与文件实现语义对齐：原始顺序等于写入顺序。{@code limit} 传 {@code null}
     * 表示不限行数。
     *
     * @return 记录列表
     */
    @Override
    public synchronized List<ScoreRecord> getAll() {
        // 与文件实现语义对齐：原始顺序 = 写入顺序。
        return query(ORDER_BY_INSERTION, null);
    }

    /**
     * @brief 读取按排行榜规则排序的记录。
     *
     * @return 已排序的记录列表
     */
    @Override
    public synchronized List<ScoreRecord> getAllSorted() {
        return query(ORDER_BY_SORTED, null);
    }

    /**
     * @brief 插入一条记录。
     * <p>
     * {@link ContentValues} 是键值容器，{@code put} 的键必须与建表时的列名一致。
     * 难度不写进记录对象，而是由 DAO 在插入时补上，这样 {@code ScoreRecord}
     * 不必为了 SQLite 多一个字段。
     * <p>
     * {@code insert} 返回新行主键，失败返回 -1。失败必须显式抛出：
     * 静默吞掉会让玩家阵亡后榜单上少一条记录，而且没有任何迹象。
     *
     * @param scoreRecord 待写入的记录
     * @throws IllegalStateException 插入失败
     */
    @Override
    public synchronized void add(ScoreRecord scoreRecord) {
        ContentValues values = new ContentValues();
        values.put(RankDbHelper.COL_NAME, scoreRecord.getPlayerName());
        values.put(RankDbHelper.COL_SCORE, scoreRecord.getScore());
        values.put(RankDbHelper.COL_TIME, scoreRecord.getFormattedTime());
        values.put(RankDbHelper.COL_DIFFICULTY, difficulty);
        long rowId = helper.getWritableDatabase()
                .insert(RankDbHelper.TABLE_NAME, null, values);
        if (rowId == -1) {
            throw new IllegalStateException("Failed to insert score record into "
                    + RankDbHelper.DB_NAME + " for difficulty " + difficulty);
        }
    }

    /**
     * @brief 按名次删除。
     * <p>
     * 分两步：先查出这一名对应的主键，再按主键删除。两步放在同一个事务里，
     * 避免查询与删除之间被别的写入插进来，导致删错行。
     * <p>
     * 查主键时给 {@code query} 传 {@code "1 OFFSET n"} 作为 limit 参数：
     * SQLite 支持 {@code LIMIT count OFFSET start} 的简写形式，这样可以直接
     * 跳到第 n 行，不需要把前 n 行都取出来。
     *
     * @param rank 名次，从 1 开始
     * @return {@code true} 表示删除成功
     */
    /**
     * @brief 把某玩家的所有记录改成新用户名。
     * <p>
     * 一条 UPDATE 完成，不改分数与时间。改了 0 行时直接返回 0。
     *
     * @param from 旧用户名（已清洗）
     * @param to   新用户名（已清洗）
     * @return 被改写的记录条数
     */
    @Override
    public synchronized int renamePlayer(String from, String to) {
        if (from == null || to == null || from.equals(to)) {
            return 0;
        }
        ContentValues values = new ContentValues();
        values.put(RankDbHelper.COL_NAME, to);
        return helper.getWritableDatabase().update(RankDbHelper.TABLE_NAME, values,
                RankDbHelper.COL_DIFFICULTY + "=? AND " + RankDbHelper.COL_NAME + "=?",
                new String[]{difficulty, from});
    }

    @Override
    public synchronized boolean deleteByRank(int rank) {
        if (rank <= 0) {
            return false;
        }
        SQLiteDatabase db = helper.getWritableDatabase();
        db.beginTransaction();
        try {
            long rowId;
            // limit 用 "1 OFFSET n" 直达目标名次，不需要遍历前 n 行。
            try (Cursor cursor = db.query(RankDbHelper.TABLE_NAME,
                    new String[]{RankDbHelper.COL_ID},
                    RankDbHelper.COL_DIFFICULTY + "=?",
                    new String[]{difficulty},
                    null, null, ORDER_BY_SORTED,
                    "1 OFFSET " + (rank - 1))) {
                if (!cursor.moveToFirst()) {
                    return false;
                }
                rowId = cursor.getLong(0);
            }
            int deleted = db.delete(RankDbHelper.TABLE_NAME,
                    RankDbHelper.COL_ID + "=?", new String[]{String.valueOf(rowId)});
            db.setTransactionSuccessful();
            return deleted > 0;
        } finally {
            db.endTransaction();
        }
    }

    /**
     * @brief 按难度查询记录。
     * <p>
     * 列只取 name、score、time 三列，不必把 {@code _id} 与 {@code difficulty}
     * 取回来再丢掉。{@code Cursor} 用 try-with-resources 关闭，否则频繁刷新
     * 榜单会泄漏游标。
     *
     * @param orderBy 排序子句
     * @param limit   行数限制，可以为 {@code null}
     * @return 记录列表
     */
    private List<ScoreRecord> query(String orderBy, String limit) {
        String[] columns = {
                RankDbHelper.COL_NAME, RankDbHelper.COL_SCORE, RankDbHelper.COL_TIME};
        List<ScoreRecord> records = new ArrayList<>();
        // Cursor 必须 close()，否则频繁刷新榜单会泄漏游标并让数据库无法收缩。
        try (Cursor cursor = helper.getReadableDatabase().query(RankDbHelper.TABLE_NAME, columns,
                RankDbHelper.COL_DIFFICULTY + "=?", new String[]{difficulty},
                null, null, orderBy, limit)) {
            while (cursor.moveToNext()) {
                records.add(ScoreRecord.fromStored(
                        cursor.getString(0), cursor.getInt(1), cursor.getString(2)));
            }
        }
        return records;
    }

    /**
     * @brief 规范化难度，空值回落到 normal。
     *
     * @param difficulty 原始难度
     * @return 小写难度字符串
     */
    private static String normalizeDifficulty(String difficulty) {
        if (difficulty == null || difficulty.trim().isEmpty()) {
            return "normal";
        }
        return difficulty.trim().toLowerCase();
    }
}
