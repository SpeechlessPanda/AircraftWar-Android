package edu.hitsz.net;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * @brief 一次 HTTP 调用的返回值：状态码加正文。
 * <p>
 * 只保留这两样，是因为调用方（榜单读写）只需要区分“成功 / 冲突 / 其他错误”，
 * 正文用于日志与冲突重试判断，不解析状态码以外的元数据。
 */
public final class HttpResult {

    /** @brief HTTP 状态码。 */
    public final int code;
    /** @brief 响应正文，可能为空串。 */
    public final String body;

    /**
     * @brief 创建返回值。
     *
     * @param code 状态码
     * @param body 正文
     */
    public HttpResult(int code, String body) {
        this.code = code;
        this.body = body == null ? "" : body;
    }

    /**
     * @brief 是否为成功状态（2xx）。
     * @return 状态码在 200–299 之间时返回 {@code true}
     */
    public boolean isSuccess() {
        return code >= 200 && code < 300;
    }
}
