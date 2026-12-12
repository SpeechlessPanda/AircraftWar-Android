package edu.hitsz.battle;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * @brief 联机对战的报文编解码。
 * <p>
 * 协议形态：<b>一行一条 JSON</b>，{@code println} 发、{@code readLine} 收。
 * TCP 只提供字节流，不给「一条消息」的概念，<b>换行就是消息边界</b>——
 * 少写一个换行，对端就会一直等下去，这是本项目最容易踩的坑。
 * <p>
 * 为什么不引 Gson：整个协议只有「一层对象 + 字符串/数字/布尔 + 一个二维数字数组」，
 * 本项目零第三方依赖，为这点需求破例不值得。手写解析约 80 行，且能进 JVM 单测。
 * <p>
 * 解析器对格式错误<b>宽容</b>：认不出的片段直接跳过，绝不抛异常。一条坏报文
 * 不该让整条连接断掉。
 */
public final class BattleProtocol {

    /** @brief 报文类型：房间快照。 */
    public static final String TYPE_ROOM = "ROOM";
    /** @brief 报文类型：开局。 */
    public static final String TYPE_START = "START";
    /** @brief 报文类型：对手分数。 */
    public static final String TYPE_SCORE = "SCORE";
    /** @brief 报文类型：对手位置快照。 */
    public static final String TYPE_STATE = "STATE";
    /** @brief 报文类型：结算。 */
    public static final String TYPE_RESULT = "RESULT";
    /** @brief 报文类型：房间已被房主销毁。 */
    public static final String TYPE_CLOSED = "CLOSED";
    /** @brief 报文类型：错误。 */
    public static final String TYPE_ERROR = "ERROR";

    private BattleProtocol() {
    }

    // ***********************
    // 编码：客户端 → 服务端
    // ***********************

    /**
     * @brief 建房报文。
     *
     * @param name       房主名字
     * @param difficulty 难度
     * @return 一行 JSON
     */
    public static String create(String name, String difficulty) {
        return "{\"type\":\"CREATE\",\"name\":\"" + escape(name)
                + "\",\"diff\":\"" + escape(difficulty) + "\"}";
    }

    /**
     * @brief 加入房间报文。
     *
     * @param name 加入方名字
     * @param code 四位房间号
     * @return 一行 JSON
     */
    public static String join(String name, String code) {
        return "{\"type\":\"JOIN\",\"name\":\"" + escape(name)
                + "\",\"code\":\"" + escape(code) + "\"}";
    }

    /**
     * @brief 准备 / 取消准备报文。
     *
     * @param value {@code true} 表示准备
     * @return 一行 JSON
     */
    public static String ready(boolean value) {
        return "{\"type\":\"READY\",\"ready\":" + value + "}";
    }

    /**
     * @brief 分数上报报文。
     * <p>
     * 只在分数<b>变化</b>时发，不按帧发：分数是事件，位置是连续数据。
     *
     * @param score 当前分数
     * @return 一行 JSON
     */
    public static String score(int score) {
        return "{\"type\":\"SCORE\",\"score\":" + score + "}";
    }

    /**
     * @brief 位置上报报文。
     * <p>
     * 只带对手英雄机的两个坐标。敌机不共享——各自世界里的敌机是本地的，
     * 画到对方屏幕上只会和自己的敌机混淆。
     * <p>
     * 报文只有三十来个字节，所以按帧发（25Hz）也无所谓；真正的平滑靠接收端
     * 的 {@link RivalTracker} 做插值，而不是靠提高频率硬顶。
     *
     * @param position 本方英雄机位置
     * @return 一行 JSON
     */
    public static String state(RivalPosition position) {
        return "{\"type\":\"STATE\",\"hx\":" + position.x()
                + ",\"hy\":" + position.y() + "}";
    }

    /**
     * @brief 阵亡报文。
     *
     * @param score 最终分数
     * @return 一行 JSON
     */
    public static String dead(int score) {
        return "{\"type\":\"DEAD\",\"score\":" + score + "}";
    }

    /**
     * @brief 主动退出房间报文。
     *
     * @return 一行 JSON
     */
    public static String leave() {
        return "{\"type\":\"LEAVE\"}";
    }

    // ***********************
    // 解码：服务端 → 客户端
    // ***********************

    /**
     * @brief 把一行 JSON 解析成键值对。
     *
     * @param line 一行报文，可以为 {@code null}
     * @return 解析结果；失败时返回空表而不是抛异常
     */
    public static Map<String, String> parse(String line) {
        Map<String, String> map = new LinkedHashMap<>();
        if (line == null) {
            return map;
        }
        int i = line.indexOf('{');
        if (i < 0) {
            return map;
        }
        i++;
        int n = line.length();
        while (i < n) {
            while (i < n && (Character.isWhitespace(line.charAt(i)) || line.charAt(i) == ',')) {
                i++;
            }
            if (i >= n || line.charAt(i) == '}') {
                break;
            }
            if (line.charAt(i) != '"') {
                i++;
                continue;
            }
            i++;
            StringBuilder key = new StringBuilder();
            while (i < n && line.charAt(i) != '"') {
                char c = line.charAt(i);
                if (c == '\\' && i + 1 < n) {
                    i++;
                    c = unescape(line.charAt(i));
                }
                key.append(c);
                i++;
            }
            i++;
            while (i < n && (Character.isWhitespace(line.charAt(i)) || line.charAt(i) == ':')) {
                i++;
            }
            StringBuilder value = new StringBuilder();
            if (i < n && line.charAt(i) == '"') {
                i++;
                while (i < n && line.charAt(i) != '"') {
                    char c = line.charAt(i);
                    if (c == '\\' && i + 1 < n) {
                        i++;
                        c = unescape(line.charAt(i));
                    }
                    value.append(c);
                    i++;
                }
                i++;
            } else {
                // 非字符串值：数组按括号深度跳过内部逗号，保证 STATE 的敌机列表不被打断。
                int depth = 0;
                while (i < n) {
                    char c = line.charAt(i);
                    if (c == '[' || c == '{') {
                        depth++;
                    } else if (c == ']' || c == '}') {
                        if (depth == 0) {
                            break;
                        }
                        depth--;
                    } else if (c == ',' && depth == 0) {
                        break;
                    }
                    value.append(c);
                    i++;
                }
            }
            map.put(key.toString().trim(), value.toString().trim());
        }
        return map;
    }

    /**
     * @brief 取报文类型。
     *
     * @param msg 已解析的报文
     * @return {@code type} 字段，缺失时为空串
     */
    public static String type(Map<String, String> msg) {
        return msg.getOrDefault("type", "");
    }

    /**
     * @brief 取字符串字段。
     *
     * @param msg 已解析的报文
     * @param key 字段名
     * @return 字段值，缺失时为空串
     */
    public static String str(Map<String, String> msg, String key) {
        return msg.getOrDefault(key, "");
    }

    /**
     * @brief 取整数字段。
     *
     * @param msg 已解析的报文
     * @param key 字段名
     * @param def 缺失或非数字时的默认值
     * @return 解析到的整数
     */
    public static int num(Map<String, String> msg, String key, int def) {
        String raw = msg.get(key);
        if (raw == null) {
            return def;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    /**
     * @brief 取布尔字段。
     *
     * @param msg 已解析的报文
     * @param key 字段名
     * @param def 缺失时的默认值
     * @return 解析到的布尔值
     */
    public static boolean bool(Map<String, String> msg, String key, boolean def) {
        String raw = msg.get(key);
        if (raw == null) {
            return def;
        }
        String value = raw.trim();
        if ("true".equalsIgnoreCase(value)) {
            return true;
        }
        if ("false".equalsIgnoreCase(value)) {
            return false;
        }
        return def;
    }

    /**
     * @brief 把 {@code ROOM} 报文解成 {@link RoomInfo}。
     *
     * @param msg 已解析的报文
     * @return 房间快照
     */
    public static RoomInfo room(Map<String, String> msg) {
        return new RoomInfo(
                str(msg, "code"),
                str(msg, "diff"),
                str(msg, "host"),
                bool(msg, "hostReady", false),
                str(msg, "guest"),
                bool(msg, "guestReady", false),
                str(msg, "side"));
    }

    /**
     * @brief 把 {@code RESULT} 报文解成 {@link BattleResult}。
     *
     * @param msg 已解析的报文
     * @return 结算结果
     */
    public static BattleResult result(Map<String, String> msg) {
        return new BattleResult(
                bool(msg, "win", false),
                num(msg, "my", 0),
                num(msg, "rival", 0),
                str(msg, "reason"));
    }

    /**
     * @brief 把 {@code STATE} 报文解成 {@link RivalPosition}。
     *
     * @param msg 已解析的报文
     * @return 对手英雄机位置
     */
    public static RivalPosition position(Map<String, String> msg) {
        return new RivalPosition(num(msg, "hx", 256), num(msg, "hy", 0));
    }

    /**
     * @brief 转义字符串，保证拼出的 JSON 合法。
     *
     * @param raw 原始字符串，可以为 {@code null}
     * @return 转义后的字符串，{@code null} 转为空串
     */
    public static String escape(String raw) {
        if (raw == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(raw.length() + 8);
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            switch (c) {
                case '"':
                    out.append("\\\"");
                    break;
                case '\\':
                    out.append("\\\\");
                    break;
                case '\n':
                    out.append("\\n");
                    break;
                case '\r':
                    out.append("\\r");
                    break;
                case '\t':
                    out.append("\\t");
                    break;
                default:
                    out.append(c);
            }
        }
        return out.toString();
    }

    private static char unescape(char c) {
        switch (c) {
            case 'n':
                return '\n';
            case 't':
                return '\t';
            case 'r':
                return '\r';
            default:
                return c;
        }
    }
}
