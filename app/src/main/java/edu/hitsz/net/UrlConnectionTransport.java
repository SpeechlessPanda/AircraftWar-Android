package edu.hitsz.net;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * @brief 基于 {@link HttpURLConnection} 的传输实现。
 * <p>
 * 不引入 OkHttp 等第三方库：项目全局零 androidx、零第三方运行时依赖，
 * 一次排行榜请求的数据量只有几 KB，平台自带实现足够。
 * <p>
 * 三处必要设置：
 * <ul>
 *   <li>{@code setInstanceFollowRedirects(true)}：Gitee 的 raw 地址会 302
 *       跳到实际文件地址，不跟随就会拿到空正文。</li>
 *   <li>连接与读取都设超时：榜单页是主界面之外的独立页面，网络卡住时
 *       必须能及时失败并给出提示，不能让界面一直转圈。</li>
 *   <li>错误流也要读：Gitee 的 4xx 响应正文里有具体原因，日志里有用。</li>
 * </ul>
 */
public final class UrlConnectionTransport implements HttpTransport {

    /** @brief 连接超时（毫秒）。 */
    private static final int CONNECT_TIMEOUT_MILLIS = 6000;
    /** @brief 读取超时（毫秒）。 */
    private static final int READ_TIMEOUT_MILLIS = 10000;

    @Override
    public HttpResult request(String method, String url, String body, String token) throws IOException {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setRequestMethod(method);
            connection.setConnectTimeout(CONNECT_TIMEOUT_MILLIS);
            connection.setReadTimeout(READ_TIMEOUT_MILLIS);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", "AircraftWar-Android/1.0");
            connection.setRequestProperty("Accept", "application/json");
            if (token != null && !token.isEmpty()) {
                connection.setRequestProperty("Authorization", "token " + token);
            }
            if (body != null) {
                byte[] payload = body.getBytes(StandardCharsets.UTF_8);
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json;charset=UTF-8");
                connection.setFixedLengthStreamingMode(payload.length);
                try (OutputStream out = connection.getOutputStream()) {
                    out.write(payload);
                }
            }
            int code = connection.getResponseCode();
            InputStream stream = code >= 400 ? connection.getErrorStream() : connection.getInputStream();
            return new HttpResult(code, readAll(stream));
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /**
     * @brief 读完一个流并按 UTF-8 解码。
     *
     * @param stream 输入流，可以为 {@code null}
     * @return 正文，流为空时返回空串
     * @throws IOException 读取失败
     */
    private static String readAll(InputStream stream) throws IOException {
        if (stream == null) {
            return "";
        }
        try (InputStream in = stream) {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            int read;
            while ((read = in.read(chunk)) != -1) {
                buffer.write(chunk, 0, read);
            }
            return buffer.toString("UTF-8");
        }
    }
}
