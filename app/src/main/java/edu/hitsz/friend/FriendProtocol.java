package edu.hitsz.friend;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import edu.hitsz.net.Json;

/**
 * @brief 好友同步协议的编解码：一行一条 JSON。
 * <p>
 * 为什么是「一行一条」而不是长度前缀：报文内容是 JSON，换行天然可作分隔，
 * 不用自己处理半包；实验五的 {@code BattleClient} 已经用这套读循环，
 * 两条线共用同一种"怎么读"的心智，少一处可能出错的地方。
 * <p>
 * 容错约定：<b>未知字段忽略、缺字段取安全默认、解析失败返回 {@code null}</b>。
 * 报文来自网络，属于不可信输入，任何一处都不许把异常抛给界面。
 * <p>
 * 本类不 import 任何 Android 类型，可以进 JVM 单测。
 */
public final class FriendProtocol {

    /** @brief 协议版本。字段变化时递增，旧版本报文按缺字段容错处理。 */
    public static final int VERSION = 1;

    /** @brief 发起方握手：昵称 + 设备 ID + 校验码。 */
    public static final String T_HELLO = "hello";
    /** @brief 被连方回应：校验通过或拒绝。 */
    public static final String T_ACK = "ack";
    /** @brief 双向：三模式最高分快照。 */
    public static final String T_SYNC = "sync";
    /** @brief 双向：优雅关闭。 */
    public static final String T_BYE = "bye";

    /** @brief 校验码不匹配。 */
    public static final String E_BAD_CODE = "bad_code";
    /** @brief 同时在连的人太多。 */
    public static final String E_BUSY = "busy";

    /** @brief 三种模式，顺序即界面上的顺序。 */
    public static final List<String> MODES =
            Collections.unmodifiableList(Arrays.asList("easy", "normal", "hard"));

    private FriendProtocol() {
    }

    // ***********************
    // 构造
    // ***********************

    /**
     * @brief 构造握手报文。
     *
     * @param deviceId 本机设备标识
     * @param nickname 本机昵称
     * @param code     被连方屏幕上的四位校验码
     * @return 一行 JSON
     */
    public static String hello(String deviceId, String nickname, String code) {
        return "{\"t\":" + Json.quote(T_HELLO)
                + ",\"v\":" + VERSION
                + ",\"d\":" + Json.quote(deviceId)
                + ",\"n\":" + Json.quote(nickname)
                + ",\"c\":" + Json.quote(code) + "}";
    }

    /**
     * @brief 构造握手回应。
     *
     * @param deviceId 被连方设备标识
     * @param nickname 被连方昵称
     * @param ok       校验是否通过
     * @param error    失败原因，{@code ok} 为 {@code true} 时忽略
     * @return 一行 JSON
     */
    public static String ack(String deviceId, String nickname, boolean ok, String error) {
        StringBuilder out = new StringBuilder(96);
        out.append("{\"t\":").append(Json.quote(T_ACK))
                .append(",\"v\":").append(VERSION)
                .append(",\"d\":").append(Json.quote(deviceId))
                .append(",\"n\":").append(Json.quote(nickname))
                .append(",\"ok\":").append(ok);
        if (!ok && error != null && !error.isEmpty()) {
            out.append(",\"e\":").append(Json.quote(error));
        }
        return out.append('}').toString();
    }

    /**
     * @brief 构造最高分快照报文。
     *
     * @param deviceId  发送方设备标识
     * @param nickname  发送方昵称
     * @param timestamp 生成时刻（{@code yyyy-MM-dd HH:mm:ss}）
     * @param scores    三模式最高分，可以为 {@code null} 或空（表示还没有成绩）
     * @return 一行 JSON
     */
    public static String sync(String deviceId, String nickname, String timestamp,
                              List<FriendScore> scores) {
        StringBuilder out = new StringBuilder(256);
        out.append("{\"t\":").append(Json.quote(T_SYNC))
                .append(",\"v\":").append(VERSION)
                .append(",\"d\":").append(Json.quote(deviceId))
                .append(",\"n\":").append(Json.quote(nickname))
                .append(",\"ts\":").append(Json.quote(timestamp))
                .append(",\"s\":[");
        boolean first = true;
        if (scores != null) {
            for (FriendScore score : scores) {
                if (score == null) {
                    continue;
                }
                if (!first) {
                    out.append(',');
                }
                first = false;
                out.append("{\"m\":").append(Json.quote(score.difficulty()))
                        .append(",\"v\":").append(score.score())
                        .append(",\"at\":").append(Json.quote(score.achievedAt()))
                        .append('}');
            }
        }
        return out.append("]}").toString();
    }

    /**
     * @brief 构造关闭报文。
     *
     * @return 一行 JSON
     */
    public static String bye() {
        return "{\"t\":" + Json.quote(T_BYE) + ",\"v\":" + VERSION + "}";
    }

    // ***********************
    // 解析
    // ***********************

    /**
     * @brief 解析一行报文。
     * <p>
     * 解析失败一律返回 {@code null}，由调用方断开连接——坏报文没有"部分可用"的意义。
     *
     * @param line 一行 JSON
     * @return 解析结果；报文非法时返回 {@code null}
     */
    public static Msg parse(String line) {
        if (line == null || line.isEmpty()) {
            return null;
        }
        Map<String, Object> map;
        try {
            map = Json.parseObject(line);
        } catch (RuntimeException e) {
            // 网络来的正文不可信：坏 JSON 直接判无效，不向上抛。
            return null;
        }
        if (map == null) {
            return null;
        }
        String type = str(map, "t");
        if (type == null || type.isEmpty()) {
            return null;
        }
        return new Msg(type, str(map, "d"), str(map, "n"), str(map, "c"),
                bool(map.get("ok")), str(map, "e"), str(map, "ts"), scoresOf(map));
    }

    /**
     * @brief 从报文里取出分数数组，逐项容错。
     *
     * @param map 根对象
     * @return 分数列表，永不返回 {@code null}
     */
    private static List<FriendScore> scoresOf(Map<String, Object> map) {
        List<FriendScore> scores = new ArrayList<>();
        Object raw = map.get("s");
        if (!(raw instanceof List)) {
            return scores;
        }
        for (Object item : (List<?>) raw) {
            if (!(item instanceof Map)) {
                continue;
            }
            Map<?, ?> entry = (Map<?, ?>) item;
            String mode = asString(entry.get("m"));
            if (mode == null || mode.isEmpty()) {
                continue;
            }
            scores.add(new FriendScore(mode, asInt(entry.get("v")), asString(entry.get("at"))));
        }
        return scores;
    }

    private static String str(Map<String, Object> map, String key) {
        return asString(map.get(key));
    }

    private static String asString(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static int asInt(Object value) {
        if (value instanceof Number) {
            return ((Number) value).intValue();
        }
        if (value instanceof String) {
            try {
                return Integer.parseInt(((String) value).trim());
            } catch (NumberFormatException e) {
                return 0;
            }
        }
        return 0;
    }

    private static boolean bool(Object value) {
        if (value instanceof Boolean) {
            return (Boolean) value;
        }
        return value instanceof String && "true".equalsIgnoreCase(((String) value).trim());
    }

    /**
     * @brief 一行报文解析后的样子。
     * <p>
     * 字段做成不可变的公开读法，是因为它只被读、不被改：解析出来就是一份快照，
     * 界面和存储各自取需要的部分。缺字段的项是空串 / 0 / {@code false}，
     * 调用方不需要判 {@code null}。
     */
    public static final class Msg {

        private final String type;
        private final String deviceId;
        private final String nickname;
        private final String code;
        private final boolean ok;
        private final String error;
        private final String timestamp;
        private final List<FriendScore> scores;

        Msg(String type, String deviceId, String nickname, String code,
            boolean ok, String error, String timestamp, List<FriendScore> scores) {
            this.type = type;
            this.deviceId = deviceId;
            this.nickname = nickname;
            this.code = code;
            this.ok = ok;
            this.error = error;
            this.timestamp = timestamp;
            this.scores = Collections.unmodifiableList(
                    scores == null ? new ArrayList<FriendScore>() : scores);
        }

        public String type() {
            return type;
        }

        public String deviceId() {
            return deviceId;
        }

        public String nickname() {
            return nickname;
        }

        public String code() {
            return code;
        }

        public boolean ok() {
            return ok;
        }

        public String error() {
            return error;
        }

        public String timestamp() {
            return timestamp;
        }

        public List<FriendScore> scores() {
            return scores;
        }
    }
}
