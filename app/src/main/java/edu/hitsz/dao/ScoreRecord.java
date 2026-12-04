package edu.hitsz.dao;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Objects;

/**
 * @brief 排行榜分数记录：玩家名、分数、记录时间三要素。
 * <p>
 * 不变对象，构造后不可修改。文件实现与 SQLite 实现共用这个类，
 * 时间统一按 {@code yyyy-MM-dd HH:mm:ss} 存文本，两种介质之间可以互相迁移。
 * <p>
 * 文件格式是 {@code 名字,分数,时间}，用英文逗号分隔三段。玩家名里的英文逗号
 * 必须提前换成中文逗号，这件事由 {@code PlayerNameRules.sanitize} 完成，
 * 否则一条记录会被切成四段而解析失败。
 */
public class ScoreRecord {

    /** @brief 时间格式，秒级精度，不存毫秒与时区。 */
    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** @brief 玩家名，非空。 */
    private final String playerName;
    /** @brief 得分。 */
    private final int score;
    /** @brief 记录产生的时间。 */
    private final LocalDateTime recordTime;

    /**
     * @brief 创建一条记录。
     * <p>
     * 两个引用字段都用 {@link Objects#requireNonNull} 检查，失败时抛出带字段名的
     * {@link NullPointerException}，比之后在解析或展示时才空指针更容易定位。
     *
     * @param playerName 玩家名，不能为 {@code null}
     * @param score      得分
     * @param recordTime 记录时间，不能为 {@code null}
     */
    public ScoreRecord(String playerName, int score, LocalDateTime recordTime) {
        this.playerName = Objects.requireNonNull(playerName, "playerName cannot be null");
        this.score = score;
        this.recordTime = Objects.requireNonNull(recordTime, "recordTime cannot be null");
    }

    /**
     * @brief 用当前时间创建一条记录。
     *
     * @param playerName 玩家名
     * @param score      得分
     * @return 新记录
     */
    public static ScoreRecord ofNow(String playerName, int score) {
        return new ScoreRecord(playerName, score, LocalDateTime.now());
    }

    /**
     * @brief 返回玩家名。
     * @return 玩家名
     */
    public String getPlayerName() {
        return playerName;
    }

    /**
     * @brief 返回得分。
     * @return 分数
     */
    public int getScore() {
        return score;
    }

    /**
     * @brief 返回记录时间。
     * @return 未格式化的时间对象
     */
    public LocalDateTime getRecordTime() {
        return recordTime;
    }

    /**
     * @brief 返回格式化后的时间文本。
     * @return {@code yyyy-MM-dd HH:mm:ss} 形式的字符串
     */
    public String getFormattedTime() {
        return recordTime.format(FORMATTER);
    }

    /**
     * @brief 序列化成文件存储的一行。
     *
     * @return {@code 名字,分数,时间} 形式的文本
     */
    public String toStorageLine() {
        return playerName + "," + score + "," + getFormattedTime();
    }

    /**
     * @brief 从 SQLite 的 name / score / time 三列还原记录。
     * <p>
     * 时间列按 {@code yyyy-MM-dd HH:mm:ss} 存文本，与文件格式一致，
     * 这样两种实现共用同一个时间解析规则，导出的数据也能互相迁移。
     *
     * @param playerName    名字列
     * @param score         分数列
     * @param formattedTime 时间列文本
     * @return 还原的记录
     */
    public static ScoreRecord fromStored(String playerName, int score, String formattedTime) {
        return new ScoreRecord(playerName, score, LocalDateTime.parse(formattedTime, FORMATTER));
    }

    /**
     * @brief 从文件中的一行还原记录。
     * <p>
     * {@code split(",", 3)} 的第二个参数限制最多切三段：即使名字里混进了英文逗号，
     * 也只会让名字段变长，不会把分数与时间挤成更多段。空行与段数不对的行返回
     * {@code null}，由调用方决定跳过。
     *
     * @param line 文件中的一行
     * @return 还原的记录；空行或格式错误时返回 {@code null}
     * @throws NumberFormatException 分数段不是整数
     * @throws java.time.format.DateTimeParseException 时间段格式错误
     */
    public static ScoreRecord fromStorageLine(String line) {
        // 存储格式固定为 玩家名,分数,时间，异常行由 DAO 调用方兜底跳过。
        if (line == null || line.trim().isEmpty()) {
            return null;
        }
        String[] parts = line.split(",", 3);
        if (parts.length != 3) {
            return null;
        }
        String playerName = parts[0].trim();
        int score = Integer.parseInt(parts[1].trim());
        LocalDateTime time = LocalDateTime.parse(parts[2].trim(), FORMATTER);
        return new ScoreRecord(playerName, score, time);
    }
}
