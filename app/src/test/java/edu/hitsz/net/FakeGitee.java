package edu.hitsz.net;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * @brief 内存版 HTTP，供单元测试模拟 Gitee。
 * <p>
 * 行为刻意贴近真实接口的三处怪癖：
 * <ul>
 *   <li>{@code contents} 读不存在的文件返回 <b>200 + 空数组</b>，而不是 404；</li>
 *   <li>新建文件用 {@code POST}，更新必须带 {@code sha} 用 {@code PUT}；</li>
 *   <li>sha 不匹配时返回 400 且正文含 {@code sha}，客户端据此重试。</li>
 * </ul>
 * 另外可以注入「下一次写入返回 409」来测冲突重试，或把 {@link #offline} 置位
 * 模拟断网。
 */
public final class FakeGitee implements HttpTransport {

    /** @brief 路径 → 正文。 */
    private final Map<String, String> files = new LinkedHashMap<>();
    /** @brief 路径 → 版本号，自增模拟 sha。 */
    private final Map<String, Integer> versions = new LinkedHashMap<>();
    /** @brief 是否模拟断网。 */
    public boolean offline;
    /** @brief 剩余需要注入冲突的次数。 */
    public int conflictsToInject;
    /** @brief 记录每次请求：方法 + 路径。 */
    public final List<String> calls = new ArrayList<>();
    /** @brief 强制 GET 返回的状态码，0 表示正常。 */
    public int forcedGetStatus;

    /**
     * @brief 直接放入一个文件。
     *
     * @param path 路径
     * @param text 正文
     */
    public void put(String path, String text) {
        files.put(path, text);
        versions.put(path, versions.getOrDefault(path, 0) + 1);
    }

    /**
     * @brief 读取文件正文。
     *
     * @param path 路径
     * @return 正文，不存在时返回 {@code null}
     */
    public String text(String path) {
        return files.get(path);
    }

    /**
     * @brief 构建当前版本卡片的 sha 文本。
     *
     * @param path 路径
     * @return sha 文本
     */
    private String shaOf(String path) {
        return "sha-" + path + "-" + versions.getOrDefault(path, 0);
    }

    @Override
    public HttpResult request(String method, String url, String body, String token) throws IOException {
        String path = extractPath(url);
        calls.add(method + " " + path);
        if (offline) {
            throw new IOException("simulated offline");
        }
        String cleanPath = path.split("\\?")[0];
        if ("GET".equals(method)) {
            if (forcedGetStatus != 0) {
                return new HttpResult(forcedGetStatus, "{\"message\":\"forced\"}");
            }
            if (isApi(url)) {
                String existing = files.get(cleanPath);
                if (existing == null) {
                    // 真实接口对不存在的文件返回 200 + []。
                    return new HttpResult(200, "[]");
                }
                String encoded = java.util.Base64.getEncoder()
                        .encodeToString(existing.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                return new HttpResult(200, "{\"content\": \"" + encoded
                        + "\", \"sha\": \"" + shaOf(cleanPath) + "\"}");
            }
            String existing = files.get(cleanPath);
            return existing == null ? new HttpResult(404, "") : new HttpResult(200, existing);
        }
        if (conflictsToInject > 0) {
            conflictsToInject--;
            return new HttpResult(409, "{\"message\":\"conflict\"}");
        }
        Map<String, Object> payload;
        try {
            payload = Json.parseObject(body);
        } catch (RuntimeException e) {
            return new HttpResult(400, "{\"message\":\"bad json\"}");
        }
        String content = decode((String) payload.get("content"));
        Object sha = payload.get("sha");
        if ("POST".equals(method)) {
            files.put(cleanPath, content);
            versions.put(cleanPath, versions.getOrDefault(cleanPath, 0) + 1);
            return new HttpResult(201, "{\"content\":{\"sha\":\"" + shaOf(cleanPath) + "\"}}");
        }
        if (sha == null || !sha.equals(shaOf(cleanPath))) {
            return new HttpResult(400, "{\"messages\":[\"sha is missing\",\"sha is empty\"]}");
        }
        files.put(cleanPath, content);
        versions.put(cleanPath, versions.getOrDefault(cleanPath, 0) + 1);
        return new HttpResult(200, "{\"content\":{\"sha\":\"" + shaOf(cleanPath) + "\"}}");
    }

    /**
     * @brief 判断是否走了 API（写接口）。
     *
     * @param url 地址
     * @return 含 {@code /api/v5/repos/} 时返回 {@code true}
     */
    private static boolean isApi(String url) {
        return url.contains("/api/v5/repos/");
    }

    /**
     * @brief 从地址里截出仓库内相对路径。
     * <p>
     * raw 地址形如 {@code https://gitee.com/o/r/raw/master/<path>}，
     * API 地址形如 {@code https://gitee.com/api/v5/repos/o/r/contents/<path>}。
     *
     * @param url 完整地址
     * @return 相对路径（含可能的查询串）
     */
    static String extractPath(String url) {
        int apiIndex = url.indexOf("/contents/");
        if (apiIndex >= 0) {
            return url.substring(apiIndex + "/contents/".length());
        }
        int rawIndex = url.indexOf("/raw/");
        if (rawIndex >= 0) {
            String rest = url.substring(rawIndex + "/raw/".length());
            int slash = rest.indexOf('/');
            return slash < 0 ? "" : decodeUrl(rest.substring(slash + 1));
        }
        return url;
    }

    /**
     * @brief URL 解码，够用即可。
     *
     * @param text 编码文本
     * @return 原文
     */
    private static String decodeUrl(String text) {
        try {
            return java.net.URLDecoder.decode(text, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            return text;
        }
    }

    /**
     * @brief Base64 解码。
     *
     * @param text 编码文本
     * @return 原文
     */
    private static String decode(String text) {
        if (text == null) {
            return "";
        }
        return new String(java.util.Base64.getDecoder().decode(text),
                java.nio.charset.StandardCharsets.UTF_8);
    }
}
