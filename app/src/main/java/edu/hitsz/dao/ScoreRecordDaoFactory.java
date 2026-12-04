package edu.hitsz.dao;

import android.content.Context;

/**
 * @brief 按存储介质创建 {@link ScoreRecordDao} 的工厂（实验四：面向接口编程）。
 * <p>
 * 界面层启动时通过 {@link #install} 注入 ApplicationContext，之后所有 DAO 都是
 * SQLite 实现；不注入时（JVM 单元测试）回落到文本文件实现——因为
 * {@code android.database} 在本地单测里只有抛异常的桩，无法真正执行 SQL。
 * <p>
 * 这样 {@code Game} 与 {@code MainActivity} 都不必知道自己用的是哪种存储。
 */
public final class ScoreRecordDaoFactory {

    /** @brief 应用级 Context，{@code null} 表示未安装，使用文件实现。 */
    private static volatile Context appContext;

    /** @brief 工具类不允许实例化。 */
    private ScoreRecordDaoFactory() {
    }

    /**
     * @brief 安装应用 Context，切换成 SQLite 实现。
     * <p>
     * 只保留 {@code getApplicationContext()}，不持有 Activity：工厂是静态的，
     * 持有 Activity 会让页面销毁后无法回收。
     *
     * @param context 任意 Context，传 {@code null} 可恢复成文件实现
     */
    public static void install(Context context) {
        appContext = context == null ? null : context.getApplicationContext();
    }

    /**
     * @brief 为指定难度创建 DAO。
     *
     * @param difficulty 难度字符串，决定文件实现读哪个文件、SQLite 实现按哪一列过滤
     * @return 已安装 Context 时返回 SQLite 实现，否则返回文件实现
     */
    public static ScoreRecordDao create(String difficulty) {
        Context context = appContext;
        if (context == null) {
            return new FileScoreRecordDao(difficulty);
        }
        return new SqliteScoreRecordDao(context, difficulty);
    }
}
