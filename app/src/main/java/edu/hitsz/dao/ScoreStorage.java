package edu.hitsz.dao;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * 排行榜存储根目录。
 * <p>
 * Android 上工作目录不可写，必须在启动时把根目录改成
 * {@code context.getFilesDir()}（见 {@code MainActivity#onCreate}）。
 * 默认值是相对路径 {@code scores}，方便单元测试与不经过 Activity 的调用。
 */
public final class ScoreStorage {

    private static volatile Path baseDir = Paths.get("scores");

    private ScoreStorage() {
    }

    public static Path baseDir() {
        return baseDir;
    }

    public static void setBaseDir(Path dir) {
        if (dir == null) {
            throw new IllegalArgumentException("baseDir cannot be null");
        }
        baseDir = dir;
    }

    /**
     * 删除所有难度的成绩文件（只动 {@code records-*.txt}，不碰目录里的其他东西）。
     * <p>
     * 用于旧版数据的一次性清理：老记录的用户名是固定的 {@code "Player"}，
     * 与新版"用户自己设置的名字"语义不同，混在一起会让榜单看着莫名其妙。
     *
     * @return 实际删除的文件数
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
