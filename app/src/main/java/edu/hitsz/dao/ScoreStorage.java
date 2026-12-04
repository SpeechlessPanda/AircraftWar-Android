package edu.hitsz.dao;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * @brief 排行榜文本存储的根目录。
 * <p>
 * Android 上进程的工作目录不可写，必须在启动时把根目录改成
 * {@code context.getFilesDir()}（见 {@code MainActivity#onCreate}）。
 * 默认值是相对路径 {@code scores}，方便单元测试与不经过 Activity 的调用。
 * <p>
 * 只有文件实现用它；SQLite 实现的数据在 {@code databases/} 下，由
 * {@code SQLiteOpenHelper} 自己管理路径。
 */
public final class ScoreStorage {

    /** @brief 存储根目录，启动后由界面层替换。 */
    private static volatile Path baseDir = Paths.get("scores");

    /** @brief 工具类不允许实例化。 */
    private ScoreStorage() {
    }

    /**
     * @brief 返回当前根目录。
     * @return 存储根目录
     */
    public static Path baseDir() {
        return baseDir;
    }

    /**
     * @brief 设置根目录。
     *
     * @param dir 新目录，不能为 {@code null}
     * @throws IllegalArgumentException 传入 {@code null} 时抛出
     */
    public static void setBaseDir(Path dir) {
        if (dir == null) {
            throw new IllegalArgumentException("baseDir cannot be null");
        }
        baseDir = dir;
    }

    /**
     * @brief 删除所有难度的成绩文件。
     * <p>
     * 只匹配 {@code records-*.txt}，不碰目录里的其他东西。用于旧版数据的一次性
     * 清理：老记录的用户名固定是 {@code "Player"}，与新版“用户自己设置的名字”
     * 语义不同，混在一起会让榜单看起来莫名其妙。
     * <p>
     * 用 {@code DirectoryStream} 的 glob 参数做过滤，比先列出全部再判断文件名
     * 更直接，也不会误删子目录。
     *
     * @return 实际删除的文件数；目录不存在时返回 0
     * @throws IllegalStateException 删除过程中发生 IO 错误
     */
    public static int clearAllRecords() {
        Path dir = baseDir;
        if (!Files.isDirectory(dir)) {
            return 0;
        }
        int deleted = 0;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, "records-*.txt")) {
            for (Path file : stream) {
                Files.deleteIfExists(file);
                deleted++;
            }
        } catch (IOException e) {
            throw new IllegalStateException("Failed to clear score records under " + dir, e);
        }
        return deleted;
    }
}
