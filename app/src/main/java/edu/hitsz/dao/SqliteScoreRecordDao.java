package edu.hitsz.dao;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.util.ArrayList;
import java.util.List;

/**
 * 基于 SQLite 的排行榜 DAO（实验四）。
 * <p>
 * 与 {@link FileScoreRecordDao} 实现同一个 {@link ScoreRecordDao} 接口，对外行为一致：
 * 分数降序、同分按时间升序、名次从 1 开始。差别只在存储介质——
 * 文件实现每次增删都要整体重写，SQLite 实现只动受影响的行。
 * <p>
 * 排序交给 SQL 的 {@code ORDER BY}：查询不再把全表读进内存再排序。
 * 末位追加 {@code _id ASC} 是为了让同分同时间的记录也有稳定顺序，
 * 否则同一屏刷新两次可能换位。
 */
public class SqliteScoreRecordDao implements ScoreRecordDao {

    private static final String ORDER_BY_SORTED = RankDbHelper.COL_SCORE + " DESC, "
            + RankDbHelper.COL_TIME + " ASC, " + RankDbHelper.COL_ID + " ASC";
    private static final String ORDER_BY_INSERTION = RankDbHelper.COL_ID + " ASC";

    private final RankDbHelper helper;
    private final String difficulty;

    public SqliteScoreRecordDao(Context context, String difficulty) {
        this.helper = RankDbHelper.getInstance(context);
        this.difficulty = normalizeDifficulty(difficulty);
    }

    @Override
    public synchronized List<ScoreRecord> getAll() {
        // 与文件实现语义对齐：原始顺序 = 写入顺序。
        return query(ORDER_BY_INSERTION, null);
    }

    @Override
    public synchronized List<ScoreRecord> getAllSorted() {
        return query(ORDER_BY_SORTED, null);
    }

    @Override
    public synchronized void add(ScoreRecord scoreRecord) {
        ContentValues values = new ContentValues();
        values.put(RankDbHelper.COL_NAME, scoreRecord.getPlayerName());
        values.put(RankDbHelper.COL_SCORE, scoreRecord.getScore());
        values.put(RankDbHelper.COL_TIME, scoreRecord.getFormattedTime());
        values.put(RankDbHelper.COL_DIFFICULTY, difficulty);
        // 返回新行主键，失败返回 -1；失败必须显式暴露，静默吞掉会让榜单少一条记录。
        long rowId = helper.getWritableDatabase()
                .insert(RankDbHelper.TABLE_NAME, null, values);
        if (rowId == -1) {
            throw new IllegalStateException("Failed to insert score record into "
                    + RankDbHelper.DB_NAME + " for difficulty " + difficulty);
        }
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

    private static String normalizeDifficulty(String difficulty) {
        if (difficulty == null || difficulty.trim().isEmpty()) {
            return "normal";
        }
        return difficulty.trim().toLowerCase();
    }
}
