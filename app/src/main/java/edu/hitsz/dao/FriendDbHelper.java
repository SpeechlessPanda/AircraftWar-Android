package edu.hitsz.dao;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

/**
 * @brief 好友数据的数据库入口（独立 {@code friend.db}）。
 * <p>
 * <b>为什么单独一个库</b>：排行榜库 {@link RankDbHelper} 的 {@code onUpgrade}
 * 是「DROP TABLE + onCreate」，只要版本号涨一格就会清空全部成绩。好友数据与成绩
 * 的生命周期本就不同（成绩会被清空重来，好友不该跟着掉），放进同一个库等于把
 * 好友关系押在那段危险代码上。
 * <p>
 * 表结构与职责见 {@link FriendStore}。
 */
public final class FriendDbHelper extends SQLiteOpenHelper {

    /** @brief 数据库文件名。 */
    static final String DB_NAME = "friend.db";
    /** @brief 数据库版本，改表结构时递增。 */
    static final int DB_VERSION = 1;

    /** @brief 好友表：一个人一行。 */
    static final String TABLE_FRIEND = "friend";
    /** @brief 好友分数表：一个人每个模式一行。 */
    static final String TABLE_SCORE = "friend_score";

    /** @brief 设备标识，好友表的唯一键。 */
    static final String COL_DEVICE_ID = "device_id";
    /** @brief 昵称，只用于显示，允许重复。 */
    static final String COL_NICKNAME = "nickname";
    /** @brief 成为好友的时刻。 */
    static final String COL_ADDED_AT = "added_at";
    /** @brief 最后一次收到对方快照的时刻。 */
    static final String COL_LAST_SYNC = "last_sync";
    /** @brief 难度键。 */
    static final String COL_DIFFICULTY = "difficulty";
    /** @brief 最高分。 */
    static final String COL_SCORE = "score";
    /** @brief 该最高分的达成时刻。 */
    static final String COL_ACHIEVED_AT = "achieved_at";

    /** @brief 全进程共用一个实例，避免并发打开同一个库。 */
    private static volatile FriendDbHelper instance;

    /**
     * @brief 取单例。
     *
     * @param context 任意 Context，内部转成 ApplicationContext
     * @return 全局唯一的 Helper
     */
    public static FriendDbHelper getInstance(Context context) {
        FriendDbHelper local = instance;
        if (local == null) {
            synchronized (FriendDbHelper.class) {
                local = instance;
                if (local == null) {
                    local = new FriendDbHelper(context.getApplicationContext());
                    instance = local;
                }
            }
        }
        return local;
    }

    private FriendDbHelper(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    /**
     * @brief 建表。两张表加一个「按难度查名次」用的索引。
     *
     * @param db 数据库
     */
    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE " + TABLE_FRIEND + " ("
                + COL_DEVICE_ID + " TEXT PRIMARY KEY,"
                + COL_NICKNAME + " TEXT NOT NULL,"
                + COL_ADDED_AT + " TEXT NOT NULL,"
                + COL_LAST_SYNC + " TEXT NOT NULL)");

        db.execSQL("CREATE TABLE " + TABLE_SCORE + " ("
                + COL_DEVICE_ID + " TEXT NOT NULL,"
                + COL_DIFFICULTY + " TEXT NOT NULL,"
                + COL_SCORE + " INTEGER NOT NULL,"
                + COL_ACHIEVED_AT + " TEXT NOT NULL,"
                + "PRIMARY KEY (" + COL_DEVICE_ID + ", " + COL_DIFFICULTY + "))");

        db.execSQL("CREATE INDEX idx_friend_score_rank ON " + TABLE_SCORE
                + "(" + COL_DIFFICULTY + ", " + COL_SCORE + " DESC)");
    }

    /**
     * @brief 升级钩子。
     * <p>
     * 版本 1 是初始结构，没有历史升级路径，所以这里什么也不做。
     * <b>将来加字段必须按 {@code oldVersion} 逐级 {@code ALTER TABLE}</b>，
     * 不要学 {@code RankDbHelper} 的 DROP + onCreate——那会把好友关系一起清掉。
     *
     * @param db         数据库
     * @param oldVersion 旧版本
     * @param newVersion 新版本
     */
    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // 见方法注释：不做破坏性重建。
    }
}
