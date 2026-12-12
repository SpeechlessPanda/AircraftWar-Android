package edu.hitsz.dao;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.util.ArrayList;
import java.util.List;

import edu.hitsz.friend.Friend;
import edu.hitsz.friend.FriendScore;
import edu.hitsz.friend.FriendSink;

/**
 * @brief 好友与好友最高分的读写（独立 {@code friend.db}）。
 * <p>
 * 只负责"存进去、读出来"，<b>不做任何比较</b>：谁的分更高、同分该留哪条，
 * 都由 {@link edu.hitsz.friend.FriendScoreMerger} 这个纯函数决定。
 * 这样合并规则能在 JVM 单测里逐条钉住，而不是埋在 SQL 或界面代码里。
 * <p>
 * 与排行榜 DAO 的边界：本类<b>不碰</b> {@code rank.db}。排行榜里每一行的语义是
 * 「我自己打的分」，好友的分数是「别人告诉我的一个数」，混存会污染自己的榜，
 * 也会让同步出去的数据变成错的。
 */
public final class FriendStore implements FriendSink {

    /** @brief 数据库入口。 */
    private final FriendDbHelper helper;

    /**
     * @brief 创建好友存储。
     *
     * @param context 任意 Context
     */
    public FriendStore(Context context) {
        this.helper = FriendDbHelper.getInstance(context);
    }

    // ***********************
    // 好友
    // ***********************

    /**
     * @brief 读出全部好友，按成为好友的时间升序。
     *
     * @return 好友列表，永不为 {@code null}
     */
    public synchronized List<Friend> all() {
        List<Friend> friends = new ArrayList<>();
        try (Cursor cursor = helper.getReadableDatabase().query(
                FriendDbHelper.TABLE_FRIEND,
                new String[]{FriendDbHelper.COL_DEVICE_ID, FriendDbHelper.COL_NICKNAME,
                        FriendDbHelper.COL_ADDED_AT, FriendDbHelper.COL_LAST_SYNC},
                null, null, null, null,
                FriendDbHelper.COL_ADDED_AT + " ASC")) {
            while (cursor.moveToNext()) {
                friends.add(readFriend(cursor));
            }
        }
        return friends;
    }

    /**
     * @brief 按设备标识查好友。
     *
     * @param deviceId 设备标识
     * @return 好友；不存在时返回 {@code null}
     */
    public synchronized Friend find(String deviceId) {
        if (deviceId == null || deviceId.isEmpty()) {
            return null;
        }
        try (Cursor cursor = helper.getReadableDatabase().query(
                FriendDbHelper.TABLE_FRIEND,
                new String[]{FriendDbHelper.COL_DEVICE_ID, FriendDbHelper.COL_NICKNAME,
                        FriendDbHelper.COL_ADDED_AT, FriendDbHelper.COL_LAST_SYNC},
                FriendDbHelper.COL_DEVICE_ID + " = ?",
                new String[]{deviceId}, null, null, null)) {
            return cursor.moveToFirst() ? readFriend(cursor) : null;
        }
    }

    /**
     * @brief 写入或更新一个好友（按设备标识覆盖）。
     * <p>
     * 昵称会跟着一起更新：对方改名后，下次同步就能改过来。
     *
     * @param friend 好友
     */
    public synchronized void save(Friend friend) {
        if (friend == null || friend.deviceId().isEmpty()) {
            return;
        }
        ContentValues values = new ContentValues();
        values.put(FriendDbHelper.COL_DEVICE_ID, friend.deviceId());
        values.put(FriendDbHelper.COL_NICKNAME, friend.nickname());
        values.put(FriendDbHelper.COL_ADDED_AT, friend.addedAt());
        values.put(FriendDbHelper.COL_LAST_SYNC, friend.lastSync());
        helper.getWritableDatabase().insertWithOnConflict(
                FriendDbHelper.TABLE_FRIEND, null, values, SQLiteDatabase.CONFLICT_REPLACE);
    }

    /**
     * @brief 记一次同步时刻，顺带更新昵称。
     *
     * @param deviceId 设备标识
     * @param nickname 对方当前昵称
     * @param syncAt   本次同步时刻
     */
    public synchronized void touchSync(String deviceId, String nickname, String syncAt) {
        Friend existing = find(deviceId);
        if (existing == null) {
            return;
        }
        String name = nickname == null || nickname.isEmpty() ? existing.nickname() : nickname;
        save(new Friend(deviceId, name, existing.addedAt(), syncAt));
    }

    /**
     * @brief 删除好友及其全部分数。
     * <p>
     * SQLite 外键默认关闭，级联删除得自己写。放在一个事务里，避免只删了一半。
     *
     * @param deviceId 设备标识
     */
    public synchronized void delete(String deviceId) {
        if (deviceId == null || deviceId.isEmpty()) {
            return;
        }
        SQLiteDatabase db = helper.getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete(FriendDbHelper.TABLE_SCORE,
                    FriendDbHelper.COL_DEVICE_ID + " = ?", new String[]{deviceId});
            db.delete(FriendDbHelper.TABLE_FRIEND,
                    FriendDbHelper.COL_DEVICE_ID + " = ?", new String[]{deviceId});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    // ***********************
    // 分数
    // ***********************

    /**
     * @brief 读出某个好友的三模式最高分。
     *
     * @param deviceId 设备标识
     * @return 分数列表，永不为 {@code null}
     */
    public synchronized List<FriendScore> scoresOf(String deviceId) {
        List<FriendScore> scores = new ArrayList<>();
        if (deviceId == null || deviceId.isEmpty()) {
            return scores;
        }
        try (Cursor cursor = helper.getReadableDatabase().query(
                FriendDbHelper.TABLE_SCORE,
                new String[]{FriendDbHelper.COL_DIFFICULTY, FriendDbHelper.COL_SCORE,
                        FriendDbHelper.COL_ACHIEVED_AT},
                FriendDbHelper.COL_DEVICE_ID + " = ?", new String[]{deviceId},
                null, null, FriendDbHelper.COL_DIFFICULTY + " ASC")) {
            while (cursor.moveToNext()) {
                scores.add(new FriendScore(
                        cursor.getString(0), cursor.getInt(1), cursor.getString(2)));
            }
        }
        return scores;
    }

    /**
     * @brief 用给定快照覆盖某个好友的全部分数。
     * <p>
     * 「覆盖」而不是「追加」：调用方应当先用
     * {@link edu.hitsz.friend.FriendScoreMerger#mergeAll} 把本地记录与收到的快照
     * 合并好再传进来。主键是（设备, 难度），同一模式不会出现两行。
     *
     * @param deviceId 设备标识
     * @param scores   合并后的三模式快照，可以为空
     */
    public synchronized void replaceScores(String deviceId, List<FriendScore> scores) {
        if (deviceId == null || deviceId.isEmpty()) {
            return;
        }
        SQLiteDatabase db = helper.getWritableDatabase();
        db.beginTransaction();
        try {
            db.delete(FriendDbHelper.TABLE_SCORE,
                    FriendDbHelper.COL_DEVICE_ID + " = ?", new String[]{deviceId});
            if (scores != null) {
                for (FriendScore score : scores) {
                    if (score == null || score.difficulty().isEmpty()) {
                        continue;
                    }
                    ContentValues values = new ContentValues();
                    values.put(FriendDbHelper.COL_DEVICE_ID, deviceId);
                    values.put(FriendDbHelper.COL_DIFFICULTY, score.difficulty());
                    values.put(FriendDbHelper.COL_SCORE, score.score());
                    values.put(FriendDbHelper.COL_ACHIEVED_AT, score.achievedAt());
                    db.insertWithOnConflict(FriendDbHelper.TABLE_SCORE, null, values,
                            SQLiteDatabase.CONFLICT_REPLACE);
                }
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /**
     * @brief 某个难度的好友榜：按分数降序、同分按达成时间升序。
     * <p>
     * 排序键与排行榜页一致（分数降序 + 时间升序），所以"同分先达成者排前面"
     * 这条规则在两边看起来是一样的。
     *
     * @param difficulty 难度键
     * @return 榜单行，永不为 {@code null}
     */
    public synchronized List<RankRow> rankingOf(String difficulty) {
        List<RankRow> rows = new ArrayList<>();
        if (difficulty == null || difficulty.isEmpty()) {
            return rows;
        }
        String sql = "SELECT f." + FriendDbHelper.COL_DEVICE_ID
                + ", f." + FriendDbHelper.COL_NICKNAME
                + ", f." + FriendDbHelper.COL_LAST_SYNC
                + ", s." + FriendDbHelper.COL_SCORE
                + ", s." + FriendDbHelper.COL_ACHIEVED_AT
                + " FROM " + FriendDbHelper.TABLE_SCORE + " s"
                + " INNER JOIN " + FriendDbHelper.TABLE_FRIEND + " f"
                + " ON f." + FriendDbHelper.COL_DEVICE_ID + " = s." + FriendDbHelper.COL_DEVICE_ID
                + " WHERE s." + FriendDbHelper.COL_DIFFICULTY + " = ?"
                + " ORDER BY s." + FriendDbHelper.COL_SCORE + " DESC, s."
                + FriendDbHelper.COL_ACHIEVED_AT + " ASC";
        try (Cursor cursor = helper.getReadableDatabase().rawQuery(sql, new String[]{difficulty})) {
            while (cursor.moveToNext()) {
                rows.add(new RankRow(cursor.getString(0), cursor.getString(1),
                        cursor.getString(2), cursor.getInt(3), cursor.getString(4)));
            }
        }
        return rows;
    }

    // ***********************
    // 内部
    // ***********************

    private static Friend readFriend(Cursor cursor) {
        return new Friend(cursor.getString(0), cursor.getString(1),
                cursor.getString(2), cursor.getString(3));
    }

    /**
     * @brief 好友榜的一行：好友信息 + 该模式成绩。
     */
    public static final class RankRow {

        private final String deviceId;
        private final String nickname;
        private final String lastSync;
        private final int score;
        private final String achievedAt;

        RankRow(String deviceId, String nickname, String lastSync, int score, String achievedAt) {
            this.deviceId = deviceId;
            this.nickname = nickname;
            this.lastSync = lastSync;
            this.score = score;
            this.achievedAt = achievedAt;
        }

        public String deviceId() {
            return deviceId;
        }

        public String nickname() {
            return nickname;
        }

        public String lastSync() {
            return lastSync;
        }

        public int score() {
            return score;
        }

        public String achievedAt() {
            return achievedAt;
        }
    }
}
