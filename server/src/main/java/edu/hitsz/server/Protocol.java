package edu.hitsz.server;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * @brief 极简扁平 JSON 编解码。
 * <p>
 * 本协议只用到「一层对象 + 字符串/数字/布尔字面量」，因此不引第三方 JSON 库。
 * 解析器对格式错误是<b>宽容</b>的：认不出的片段直接跳过，绝不抛异常——
 * 一条坏报文不该让整条连接断掉。
 * <p>
 * 注意 {@code STATE} 报文里带嵌套数组（敌机列表），本解析器只保证把
 * {@code type} 正确取出来；服务端对 {@code STATE} 是<b>原样透传</b>，不需要理解它。
 */
public final class Protocol {

    private Protocol() {
    }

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
                // 非字符串值：数组/对象按括号深度跳过内部逗号，保证 STATE 的敌机列表不被打断。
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

    /**
     * @brief 取条文类型。
     *
     * @param msg 已解析的报文
     * @return {@code type} 字段，缺失时返回空串
     */
    public static String type(Map<String, String> msg) {
        return msg.getOrDefault("type", "");
    }

    /**
     * @brief 取字符串字段。
     *
     * @param msg 已解析的报文
     * @param key 字段名
     * @return 字段值，缺失时返回空串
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
        String v = raw.trim();
        if ("true".equalsIgnoreCase(v)) {
            return true;
        }
        if ("false".equalsIgnoreCase(v)) {
            return false;
        }
        return def;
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

    /**
     * @brief 构造房间快照报文。
     * <p>
     * {@code side} 是「收件人视角」：同一份房间状态发给房主时是 A，发给加入方时是 B。
     *
     * @param code       房间号
     * @param diff       难度
     * @param host       房主名字
     * @param hostReady  房主是否已准备
     * @param guest      加入方名字，未加入时为空串
     * @param guestReady 加入方是否已准备
     * @param side       收件人阵营
     * @return 一行 JSON
     */
    public static String room(String code, String diff, String host, boolean hostReady,
            String guest, boolean guestReady, String side) {
        return "{\"type\":\"ROOM\",\"code\":\"" + escape(code)
                + "\",\"diff\":\"" + escape(diff)
                + "\",\"host\":\"" + escape(host)
                + "\",\"hostReady\":" + hostReady
                + ",\"guest\":\"" + escape(guest)
                + "\",\"guestReady\":" + guestReady
                + ",\"side\":\"" + escape(side) + "\"}";
    }

    /**
     * @brief 构造开局报文。
     *
     * @param side  收件人阵营
     * @param rival 对手名字
     * @param diff  难度
     * @return 一行 JSON
     */
    public static String start(String side, String rival, String diff) {
        return "{\"type\":\"START\",\"side\":\"" + escape(side)
                + "\",\"rival\":\"" + escape(rival)
                + "\",\"diff\":\"" + escape(diff) + "\"}";
    }

    /**
     * @brief 构造结算报文。
     *
     * @param win    收件人是否获胜
     * @param my     收件人分数
     * @param rival  对手分数
     * @param reason 结算原因：both_dead / rival_left / draw
     * @return 一行 JSON
     */
    public static String result(boolean win, int my, int rival, String reason) {
        return "{\"type\":\"RESULT\",\"win\":" + win
                + ",\"my\":" + my
                + ",\"rival\":" + rival
                + ",\"reason\":\"" + escape(reason) + "\"}";
    }

    /**
     * @brief 通知对端房间已销毁（房主离开）。
     *
     * @return 一行 JSON
     */
    public static String closed() {
        return "{\"type\":\"CLOSED\"}";
    }

    /**
     * @brief 构造错误报文。
     *
     * @param code 机器可读的错误码
     * @param desc 给人看的说明
     * @return 一行 JSON
     */
    public static String error(String code, String desc) {
        return "{\"type\":\"ERROR\",\"code\":\"" + escape(code)
                + "\",\"msg\":\"" + escape(desc) + "\"}";
    }
}
