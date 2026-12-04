package edu.hitsz.dao;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

/**
 * 排行榜数据库的建库与升级入口（实验四：SQLiteOpenHelper）。
 * <p>
 * 数据库文件位于沙箱 {@code data/data/edu.hitsz.aircraftwar/databases/rank.db}，
 * 只有本应用可访问，卸载即随应用目录一起删除。
 * <p>
 * 与 SQLiteDemo 的 {@code MyDBHelper} 一致采用单例：{@link SQLiteOpenHelper}
 * 内部会缓存同一个 {@link SQLiteDatabase}，每次 new 一个会多开连接。
 * 这里不加 getReadableDatabase()/getWritableDatabase() 的包装方法，由 DAO 直接调用，
 * 避免 helper 自己持有连接导致 Activity 销毁后无法关闭。
 */
public class RankDbHelper extends SQLiteOpenHelper {

    static final String DB_NAME = "rank.db";
    static final int DB_VERSION = 1;

    static final String TABLE_NAME = "rank";
    static final String COL_ID = "_id";
    static final String COL_NAME = "name";
    static final String COL_SCORE = "score";
    static final String COL_TIME = "time";
    /** 难度列：三档难度共用一张表，查询时按难度过滤。 */
    static final String COL_DIFFICULTY = "difficulty";

    private static volatile RankDbHelper instance;

    private RankDbHelper(Context context) {
        // 必须用 ApplicationContext：Activity 作为 Context 传入会让 helper 长期持有已销毁的页面。
        super(context.getApplicationContext(), DB_NAME, null, DB_VERSION);
    }

    public static RankDbHelper getInstance(Context context) {
        RankDbHelper helper = instance;
        if (helper == null) {
            synchronized (RankDbHelper.class) {
                helper = instance;
                if (helper == null) {
                    helper = new RankDbHelper(context);
                    instance = helper;
                }
            }
        }
        return helper;
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE " + TABLE_NAME + " ("
                + COL_ID + " INTEGER PRIMARY KEY AUTOINCREMENT,"
                + COL_NAME + " TEXT NOT NULL,"
                + COL_SCORE + " INTEGER NOT NULL,"
                + COL_TIME + " TEXT NOT NULL,"
                + COL_DIFFICULTY + " TEXT NOT NULL)");
        // 榜单查询固定是「某难度按分数降序」，建复合索引避免每次全表排序。
        db.execSQL("CREATE INDEX idx_rank_difficulty_score ON " + TABLE_NAME
                + "(" + COL_DIFFICULTY + ", " + COL_SCORE + " DESC)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // 榜单是可重建的派生数据，升级时直接重建表，不做列迁移。
        db.execSQL("DROP TABLE IF EXISTS " + TABLE_NAME);
        onCreate(db);
    }
}
