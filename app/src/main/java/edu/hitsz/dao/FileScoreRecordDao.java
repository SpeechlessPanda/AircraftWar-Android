package edu.hitsz.dao;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * @brief 基于文本文件的排行榜 DAO 实现，也是 JVM 单测里的默认实现。
 * <p>
 * 每个难度一个文件，路径由 {@link ScoreStorage#baseDir()} 加
 * {@code records-<难度>.txt} 拼成，一行一条记录。
 * <p>
 * 文件存储的代价很直白：新增或删除一条记录都要把整个文件读出来、改完再整体写回；
 * 查询也只能先全量读入再排序。数据量小的时候够用，规模一大就该换成
 * {@link SqliteScoreRecordDao}。这也是实验四要做的事。
 * <p>
 * 所有公开方法都加了 {@code synchronized}：同一个 DAO 实例可能在游戏线程与界面
 * 线程间共享，而“读—改—写”三步必须原子完成。
 */
public class FileScoreRecordDao implements ScoreRecordDao {

    /** @brief 成绩文件的完整路径。 */
    private final Path storagePath;

    /**
     * @brief 按难度创建 DAO，使用默认存储根目录。
     *
     * @param difficulty 难度字符串，非法值按 normal 处理
     */
    public FileScoreRecordDao(String difficulty) {
        String safeDifficulty = normalizeDifficulty(difficulty);
        this.storagePath = ScoreStorage.baseDir().resolve("records-" + safeDifficulty + ".txt");
    }

    /**
     * @brief 直接指定文件路径创建 DAO，主要供测试使用。
     *
     * @param storagePath 成绩文件路径
     */
    public FileScoreRecordDao(Path storagePath) {
        this.storagePath = storagePath;
    }

    /**
     * @brief 读取全部记录，保持文件中的顺序。
     * <p>
     * 逐行解析，单行出错就跳过：排行榜是展示性数据，一行损坏不应该让整个榜单
     * 打不开。捕获的是 {@link RuntimeException}，因为它同时覆盖分数非数字与
     * 时间格式错误两种解析异常。
     *
     * @return 记录列表，文件不存在时会先创建空文件
     * @throws IllegalStateException 文件读写失败
     */
    @Override
    public synchronized List<ScoreRecord> getAll() {
        ensureStorageReady();
        try {
            List<String> lines = Files.readAllLines(storagePath, StandardCharsets.UTF_8);
            List<ScoreRecord> records = new ArrayList<>();
            for (String line : lines) {
                try {
                    ScoreRecord scoreRecord = ScoreRecord.fromStorageLine(line);
                    if (scoreRecord != null) {
                        records.add(scoreRecord);
                    }
                } catch (RuntimeException ignored) {
                    // 跳过格式错误的行，保证榜单整体可读。
                }
            }
            return records;
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read score records from " + storagePath, e);
        }
    }

    /**
     * @brief 读取并按排行榜规则排序。
     * <p>
     * 排序链是“分数降序，再按时间升序”：分数高的在前；同分时早记录的在前，
     * 后来者排后面。{@code comparingInt(...).reversed().thenComparing(...)}
     * 只把 reversed 作用在第一段比较器上，第二段仍是升序。
     *
     * @return 已排序的记录列表
     */
    @Override
    public synchronized List<ScoreRecord> getAllSorted() {
        List<ScoreRecord> records = new ArrayList<>(getAll());
        // 分数降序，分数相同时按记录时间升序，保证排行榜稳定可预期。
        records.sort(
                Comparator.comparingInt(ScoreRecord::getScore).reversed().thenComparing(ScoreRecord::getRecordTime));
        return records;
    }

    /**
     * @brief 追加一条记录，整体重写文件。
     *
     * @param scoreRecord 待写入的记录
     */
    @Override
    public synchronized void add(ScoreRecord scoreRecord) {
        List<ScoreRecord> records = new ArrayList<>(getAll());
        records.add(scoreRecord);
        writeAll(records);
    }

    /**
     * @brief 把某玩家的所有记录改成新用户名。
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
        List<ScoreRecord> records = new ArrayList<>(getAll());
        int changed = 0;
        List<ScoreRecord> rewritten = new ArrayList<>(records.size());
        for (ScoreRecord record : records) {
            if (!from.equals(record.getPlayerName())) {
                rewritten.add(record);
                continue;
            }
            // 保留原分数与达成时间：改名不该改动成绩本身。
            rewritten.add(new ScoreRecord(to, record.getScore(), record.getRecordTime()));
            changed++;
        }
        if (changed > 0) {
            writeAll(rewritten);
        }
        return changed;
    }

    /**
     * @brief 按名次删除一条记录。
     * <p>
     * 名次基于排序结果而不是文件行号：文件里第 3 行可能是最低分，
     * 玩家点的是榜单第 3 名。因此先排序、再按下标移除、最后整体写回。
     *
     * @param rank 名次，从 1 开始
     * @return {@code true} 表示删除成功
     */
    @Override
    public synchronized boolean deleteByRank(int rank) {
        if (rank <= 0) {
            return false;
        }
        // 删除逻辑基于排序后的名次，而不是原始文件中的行号。
        List<ScoreRecord> sorted = new ArrayList<>(getAllSorted());
        if (rank > sorted.size()) {
            return false;
        }
        sorted.remove(rank - 1);
        writeAll(sorted);
        return true;
    }

    /**
     * @brief 把整个列表写回文件，每行一条记录。
     * <p>
     * 先一次性组装好所有行再调用 {@code Files.write}，而不是边转换边追加：
     * 一次写入失败时文件不会被截断成半份内容。
     *
     * @param records 要写入的记录
     * @throws IllegalStateException 写入失败
     */
    private void writeAll(List<ScoreRecord> records) {
        ensureStorageReady();
        List<String> lines = new ArrayList<>();
        for (ScoreRecord record : records) {
            lines.add(record.toStorageLine());
        }
        try {
            Files.write(storagePath, lines, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to write score records to " + storagePath, e);
        }
    }

    /**
     * @brief 确保父目录与文件存在，不存在就创建。
     * <p>
     * 父目录可能为 {@code null}（路径只有文件名），因此要先判空。
     * 每次读写前都调用，代价是一次 {@code exists} 检查，换来的是调用方不必关心
     * 文件是否已经建好。
     *
     * @throws IllegalStateException 创建失败
     */
    private void ensureStorageReady() {
        try {
            Path parent = storagePath.getParent();
            if (parent != null && !Files.exists(parent)) {
                Files.createDirectories(parent);
            }
            // 首次运行时自动创建对应难度的榜单文件。
            if (!Files.exists(storagePath)) {
                Files.createFile(storagePath);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Failed to initialize storage path " + storagePath, e);
        }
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
