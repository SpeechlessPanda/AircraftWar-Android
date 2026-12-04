package edu.hitsz.dao;

import android.content.Context;

/**
 * 按存储介质创建 {@link ScoreRecordDao} 的工厂（实验四：面向接口编程）。
 * <p>
 * 界面层启动时通过 {@link #install} 注入 ApplicationContext，之后所有 DAO 都是
 * SQLite 实现；不注入时（JVM 单元测试）回落到文本文件实现——因为
 * {@code android.database} 在本地单测里只有抛异常的桩，无法真正执行 SQL。
 * <p>
 * 这样 {@code Game} 与 {@code MainActivity} 都不必知道自己用的是哪种存储。
 */
public final class ScoreRecordDaoFactory {

    private static volatile Context appContext;

    private ScoreRecordDaoFactory() {
    }

    /** 由界面层在进程内首次进入游戏前调用一次；传 null 可恢复成文件实现。 */
    public static void install(Context context) {
        appContext = context == null ? null : context.getApplicationContext();
    }

    public static ScoreRecordDao create(String difficulty) {
        Context context = appContext;
        if (context == null) {
            return new FileScoreRecordDao(difficulty);
        }
        return new SqliteScoreRecordDao(context, difficulty);
    }
}
