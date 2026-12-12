package edu.hitsz.net;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * @brief 玩家名到分片键、分片下标的映射。
 * <p>
 * 规则必须与 {@code scripts/netlib.py} 的 {@code player_key} / {@code shard_of}
 * 完全一致：取 {@code sha256(名字 UTF-8)} 的前 16 个十六进制字符作为键，
 * 键的无符号值对分片数取模得到下标。两边只要有一处不同，成绩就会写到
 * 不同的分片里，榜单合并时看不到彼此。
 * <p>
 * 用名字而不是设备 ID 做键，是因为玩家换设备后应当继续累积同一份成绩。
 */
public final class PlayerKey {

    /** @brief 键长度（十六进制字符数）。 */
    public static final int KEY_LENGTH = 16;

    /** @brief 工具类不允许实例化。 */
    private PlayerKey() {
    }

    /**
     * @brief 计算分片键。
     *
     * @param playerName 已清洗的玩家名，不能为 {@code null}
     * @return 16 位十六进制字符串
     */
    public static String of(String playerName) {
        return sha256Hex(playerName).substring(0, KEY_LENGTH);
    }

    /**
     * @brief 计算玩家落在哪个分片。
     *
     * @param playerName 玩家名
     * @param shardCount 分片数
     * @return 分片下标，{@code [0, shardCount)}
     */
    public static int shardOf(String playerName, int shardCount) {
        BigInteger value = new BigInteger(of(playerName), 16);
        return value.mod(BigInteger.valueOf(shardCount)).intValue();
    }

    /**
     * @brief 计算 UTF-8 字符串的 SHA-256 十六进制摘要。
     *
     * @param text 原文
     * @return 64 位小写十六进制
     */
    public static String sha256Hex(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                out.append(Character.forDigit((b >> 4) & 0xF, 16));
                out.append(Character.forDigit(b & 0xF, 16));
            }
            return out.toString();
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 是 Java 平台强制实现的算法，走不到这里。
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
