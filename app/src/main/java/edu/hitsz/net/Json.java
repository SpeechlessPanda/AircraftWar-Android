package edu.hitsz.net;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * @brief 极简 JSON 解析器：只服务于本项目的网络数据。
 * <p>
 * 为什么不直接用 {@code org.json}：Android 平台自带的那份在普通 JVM 单测里
 * 是抛异常的桩（{@code Stub!}），要么给单测加 Robolectric，要么自己解析。
 * 本项目的数据格式很小且固定，一个 200 行的递归下降解析器就够，还能让
 * 「格式错误时怎样降级」完全可控。
 * <p>
 * 支持：对象、数组、字符串（含 {@code \\uXXXX} 与常见转义）、数字、布尔、null。
 * 不支持：注释、尾逗号、NaN/Infinity。数字统一转成 {@link Double}，整数
 * 场景由调用方取 {@code intValue()}。
 * <p>
 * 解析结果的类型：对象 → {@link Map}，数组 → {@link List}，字符串 → {@link String}，
 * 数字 → {@link Double}，布尔 → {@link Boolean}，null → {@code null}。
 */
public final class Json {

    /** @brief 原文。 */
    private final String text;
    /** @brief 当前读取位置。 */
    private int pos;

    /**
     * @brief 私有构造，只允许通过 {@link #parse(String)} 使用。
     *
     * @param text 原文
     */
    private Json(String text) {
        this.text = text;
    }

    /**
     * @brief 解析一个 JSON 文档。
     *
     * @param text 原文
     * @return 解析结果
     * @throws JsonException 格式错误时抛出
     */
    public static Object parse(String text) {
        if (text == null) {
            throw new JsonException("null input");
        }
        Json parser = new Json(text);
        parser.skipWhitespace();
        Object value = parser.readValue();
        parser.skipWhitespace();
        if (parser.pos < text.length()) {
            throw new JsonException("trailing content at " + parser.pos);
        }
        return value;
    }

    /**
     * @brief 解析并断言根节点是对象。
     *
     * @param text 原文
     * @return 根对象
     * @throws JsonException 根节点不是对象时抛出
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> parseObject(String text) {
        Object value = parse(text);
        if (!(value instanceof Map)) {
            throw new JsonException("root is not an object");
        }
        return (Map<String, Object>) value;
    }

    /**
     * @brief 把字符串编码成 JSON 字面量（含首尾引号）。
     * <p>
     * 只转义 JSON 必需的字符，中文原样输出：Gitee 的接口按 UTF-8 处理正文，
     * 保留中文能让仓库里的 diff 可读。
     *
     * @param value 原文，可以为 {@code null}
     * @return JSON 字符串字面量
     */
    public static String quote(String value) {
        if (value == null) {
            return "null";
        }
        StringBuilder out = new StringBuilder(value.length() + 2);
        out.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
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
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                    break;
            }
        }
        out.append('"');
        return out.toString();
    }

    // ------------------------------------------------------------------ //
    // 递归下降
    // ------------------------------------------------------------------ //

    /**
     * @brief 读一个值，按首字符分派。
     *
     * @return 解析结果
     */
    private Object readValue() {
        if (pos >= text.length()) {
            throw new JsonException("unexpected end");
        }
        char c = text.charAt(pos);
        switch (c) {
            case '{':
                return readObject();
            case '[':
                return readArray();
            case '"':
                return readString();
            case 't':
                expect("true");
                return Boolean.TRUE;
            case 'f':
                expect("false");
                return Boolean.FALSE;
            case 'n':
                expect("null");
                return null;
            default:
                return readNumber();
        }
    }

    /**
     * @brief 读对象。
     *
     * @return 有序映射
     */
    private Map<String, Object> readObject() {
        Map<String, Object> map = new LinkedHashMap<>();
        pos++; // '{'
        skipWhitespace();
        if (peek() == '}') {
            pos++;
            return map;
        }
        while (true) {
            skipWhitespace();
            if (peek() != '"') {
                throw new JsonException("expected key at " + pos);
            }
            String key = readString();
            skipWhitespace();
            if (peek() != ':') {
                throw new JsonException("expected ':' at " + pos);
            }
            pos++;
            skipWhitespace();
            map.put(key, readValue());
            skipWhitespace();
            char next = peek();
            if (next == ',') {
                pos++;
                continue;
            }
            if (next == '}') {
                pos++;
                return map;
            }
            throw new JsonException("expected ',' or '}' at " + pos);
        }
    }

    /**
     * @brief 读数组。
     *
     * @return 列表
     */
    private List<Object> readArray() {
        List<Object> list = new ArrayList<>();
        pos++; // '['
        skipWhitespace();
        if (peek() == ']') {
            pos++;
            return list;
        }
        while (true) {
            skipWhitespace();
            list.add(readValue());
            skipWhitespace();
            char next = peek();
            if (next == ',') {
                pos++;
                continue;
            }
            if (next == ']') {
                pos++;
                return list;
            }
            throw new JsonException("expected ',' or ']' at " + pos);
        }
    }

    /**
     * @brief 读字符串，处理转义。
     *
     * @return 解码后的字符串
     */
    private String readString() {
        pos++; // '"'
        StringBuilder out = new StringBuilder();
        while (pos < text.length()) {
            char c = text.charAt(pos++);
            if (c == '"') {
                return out.toString();
            }
            if (c != '\\') {
                out.append(c);
                continue;
            }
            if (pos >= text.length()) {
                break;
            }
            char esc = text.charAt(pos++);
            switch (esc) {
                case '"':
                    out.append('"');
                    break;
                case '\\':
                    out.append('\\');
                    break;
                case '/':
                    out.append('/');
                    break;
                case 'b':
                    out.append('\b');
                    break;
                case 'f':
                    out.append('\f');
                    break;
                case 'n':
                    out.append('\n');
                    break;
                case 'r':
                    out.append('\r');
                    break;
                case 't':
                    out.append('\t');
                    break;
                case 'u':
                    if (pos + 4 > text.length()) {
                        throw new JsonException("bad unicode escape");
                    }
                    out.append((char) Integer.parseInt(text.substring(pos, pos + 4), 16));
                    pos += 4;
                    break;
                default:
                    throw new JsonException("bad escape \\" + esc);
            }
        }
        throw new JsonException("unterminated string");
    }

    /**
     * @brief 读数字。
     *
     * @return {@link Double} 形式的数值
     */
    private Object readNumber() {
        int start = pos;
        while (pos < text.length()) {
            char c = text.charAt(pos);
            if ((c >= '0' && c <= '9') || c == '-' || c == '+' || c == '.'
                    || c == 'e' || c == 'E') {
                pos++;
            } else {
                break;
            }
        }
        if (start == pos) {
            throw new JsonException("unexpected character at " + pos);
        }
        String slice = text.substring(start, pos);
        try {
            return Double.valueOf(slice);
        } catch (NumberFormatException e) {
            throw new JsonException("bad number: " + slice);
        }
    }

    /**
     * @brief 跳空白。
     */
    private void skipWhitespace() {
        while (pos < text.length()) {
            char c = text.charAt(pos);
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                pos++;
            } else {
                return;
            }
        }
    }

    /**
     * @brief 当前字符；越界时返回 {@code '\0'}。
     *
     * @return 当前字符
     */
    private char peek() {
        return pos < text.length() ? text.charAt(pos) : '\0';
    }

    /**
     * @brief 断言接下来是给定字面量并跳过。
     *
     * @param literal 期望的字面量
     */
    private void expect(String literal) {
        if (!text.startsWith(literal, pos)) {
            throw new JsonException("expected " + literal + " at " + pos);
        }
        pos += literal.length();
    }

    /**
     * @brief JSON 格式错误。
     */
    public static final class JsonException extends RuntimeException {
        /**
         * @brief 创建异常。
         *
         * @param message 描述
         */
        public JsonException(String message) {
            super(message);
        }
    }
}
