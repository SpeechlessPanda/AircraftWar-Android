package edu.hitsz.dao;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

/**
 * @brief 排行榜数据库的建库与升级入口（实验四：SQLiteOpenHelper）。
 * <p>
 * 数据库文件位于沙箱 {@code data/data/edu.hitsz.aircraftwar/databases/rank.db}，
 * 只有本应用可访问，卸载时随应用目录一起删除。
 * <p>
 * {@link SQLiteOpenHelper} 内部会缓存同一个 {@link SQLiteDatabase}，
 * 每次 new 一个会多开连接，因此这里做成单例。类中不提供
 * {@code getReadableDatabase()} 的包装方法，由 DAO 直接调用，
 * 避免 helper 自己长期持有连接导致页面销毁后无法关闭。
 */
public class RankDbHelper extends SQLiteOpenHelper {

    /** @brief 数据库文件名。 */
    static final String DB_NAME = "rank.db";
    /** @brief 数据库版本，改表结构时递增，{@code onUpgrade} 据此决定是否重建。 */
    static final int DB_VERSION = 1;

    /** @brief 表名。 */
    static final String TABLE_NAME = "rank";
    /** @brief 自增主键列，用来稳定排序与定位删除。 */
    static final String COL_ID = "_id";
    /** @brief 玩家名列。 */
    static final String COL_NAME = "name";
    /** @brief 分数列。 */
    static final String COL_SCORE = "score";
    /** @brief 记录时间列，存 {@code yyyy-MM-dd HH:mm:ss} 文本。 */
    static final String COL_TIME = "time";
    /** @brief 难度列：三档难度共用一张表，查询时按难度过滤。 */
    static final String COL_DIFFICULTY = "difficulty";

    /** @brief 单例实例，{@code volatile} 保证双重检查锁定的可见性。 */
    private static volatile RankDbHelper instance;

    /**
     * @brief 私有构造，只允许通过 {@link #getInstance(Context)} 创建。
     *
     * @param context 任意 Context
     */
    private RankDbHelper(Context context) {
        // 必须用 ApplicationContext：Activity 作为 Context 传入会让 helper 长期持有已销毁的页面。
        super(context.getApplicationContext(), DB_NAME, null, DB_VERSION);
    }

    /**
     * @brief 返回单例。
     * <p>
     * 与英雄机的单例写法一致：先读 {@code volatile} 字段，为空时进入同步块
     * 二次确认。第二次判断不能省，否则两个线程可能先后建出两个 helper，
     * 各自持有一个数据库连接。
     *
     * @param context 任意 Context，只在第一次创建时使用
     * @return 全局唯一的 helper
     */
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

    /**
     * @brief 首次创建数据库时建表并建索引。
     * <p>
     * 表结构：自增主键、名字、分数、时间、难度五列，后四列都不允许为
     * {@code null}。索引建在 {@code (difficulty, score DESC)} 上，
     * 正好覆盖“某难度按分数降序”这条唯一的查询路径。
     *
     * @param db 可读写的数据库
     */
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

    /**
     * @brief 版本升高时重建表。
     * <p>
     * 榜单是可重建的派生数据，删掉不会造成不可恢复的损失，因此这里直接
     * 删表再建，不写逐列迁移。真要保留历史数据，就需要按版本号分步 ALTER。
     *
     * @param db         可读写的数据库
     * @param oldVersion 旧版本号
     * @param newVersion 新版本号
     */
    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // 榜单是可重建的派生数据，升级时直接重建表，不做列迁移。
        db.execSQL("DROP TABLE IF EXISTS " + TABLE_NAME);
        onCreate(db);
    }
}
