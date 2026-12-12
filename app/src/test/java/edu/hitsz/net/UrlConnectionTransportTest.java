package edu.hitsz.net;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 真实传输层的行为：跟随重定向、带令牌、错误流可读。
 * <p>
 * 这些点用反射直接验证 {@code HttpURLConnection} 的配置太脆（实现细节会变），
 * 因此改用「打一个本地 {@code HttpServer}」的方式做端到端验证：它能同时证明
 * 重定向跟随、二进制正文读取、错误码与正文都正确。
 */
class UrlConnectionTransportTest {

    /**
     * @brief 极简本地 HTTP 服务：用 {@link java.net.ServerSocket} 手写响应。
     * <p>
     * 不用 {@code com.sun.net.httpserver}：Android 单测的 bootclasspath 里没有它，
     * 编译期就会失败。这里只需要支持三个固定路径，手写足够且没有依赖。
     */
    private static final class MiniServer implements AutoCloseable {

        /** @brief 监听套接字。 */
        private final java.net.ServerSocket socket;
        /** @brief 服务线程。 */
        private final Thread thread;
        /** @brief 是否继续运行。 */
        private volatile boolean running = true;

        /**
         * @brief 启动。
         *
         * @throws IOException 绑定失败
         */
        MiniServer() throws IOException {
            socket = new java.net.ServerSocket(0, 16, java.net.InetAddress.getByName("127.0.0.1"));
            thread = new Thread(this::loop, "mini-http");
            thread.setDaemon(true);
            thread.start();
        }

        /**
         * @brief 端口。
         *
         * @return 监听端口
         */
        int port() {
            return socket.getLocalPort();
        }

        /**
         * @brief 接受连接并逐个处理。
         */
        private void loop() {
            while (running) {
                try (java.net.Socket client = socket.accept()) {
                    handle(client);
                } catch (IOException e) {
                    return;
                }
            }
        }

        /**
         * @brief 处理一次请求。
         *
         * @param client 连接
         * @throws IOException 读写失败
         */
        private void handle(java.net.Socket client) throws IOException {
            java.io.InputStream in = client.getInputStream();
            java.io.ByteArrayOutputStream head = new java.io.ByteArrayOutputStream();
            int previous = -1;
            int current;
            while ((current = in.read()) != -1) {
                head.write(current);
                if (previous == '\r' && current == '\n' && head.toString("UTF-8").endsWith("\r\n\r\n")) {
                    break;
                }
                previous = current;
            }
            String header = head.toString("UTF-8");
            String[] lines = header.split("\r\n");
            String requestLine = lines.length > 0 ? lines[0] : "";
            String[] parts = requestLine.split(" ");
            String method = parts.length > 0 ? parts[0] : "GET";
            String path = parts.length > 1 ? parts[1] : "/";
            int contentLength = 0;
            String auth = "";
            for (String line : lines) {
                String lower = line.toLowerCase();
                if (lower.startsWith("content-length:")) {
                    contentLength = Integer.parseInt(line.substring(15).trim());
                } else if (lower.startsWith("authorization:")) {
                    auth = line.substring(14).trim();
                }
            }
            byte[] bodyBytes = new byte[contentLength];
            int read = 0;
            while (read < contentLength) {
                int r = in.read(bodyBytes, read, contentLength - read);
                if (r < 0) {
                    break;
                }
                read += r;
            }
            java.io.OutputStream out = client.getOutputStream();
            if ("/redirect".equals(path)) {
                write(out, 302, "", "Location: /data\r\n");
            } else if ("/data".equals(path)) {
                write(out, 200, "{\"ok\":true}", "");
            } else if ("/missing".equals(path)) {
                write(out, 404, "not found", "");
            } else if ("/echo".equals(path)) {
                String reply = "{\"token\":\"" + auth + "\",\"method\":\"" + method
                        + "\",\"length\":" + contentLength + "}";
                write(out, 200, reply, "");
            } else {
                write(out, 404, "", "");
            }
            out.flush();
        }

        /**
         * @brief 写一个响应。
         *
         * @param out     输出流
         * @param status  状态码
         * @param body    正文
         * @param extra   额外响应头（可含多行）
         * @throws IOException 写失败
         */
        private static void write(java.io.OutputStream out, int status, String body, String extra)
                throws IOException {
            byte[] payload = body.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            String head = "HTTP/1.1 " + status + " X\r\n"
                    + "Content-Length: " + payload.length + "\r\n"
                    + "Content-Type: application/json\r\n"
                    + "Connection: close\r\n"
                    + extra
                    + "\r\n";
            out.write(head.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            out.write(payload);
        }

        @Override
        public void close() {
            running = false;
            try {
                socket.close();
            } catch (IOException ignored) {
                // 关闭失败不影响测试结论。
            }
        }
    }

    @Test
    void followsRedirect() throws Exception {
        MiniServer server = new MiniServer();
        try {
            String base = "http://127.0.0.1:" + server.port();
            HttpResult result = new UrlConnectionTransport()
                    .request("GET", base + "/redirect", null, null);
            assertEquals(200, result.code);
            assertTrue(result.body.contains("ok"));
        } finally {
            server.close();
        }
    }

    @Test
    void returnsErrorBodyForClientError() throws Exception {
        MiniServer server = new MiniServer();
        try {
            String base = "http://127.0.0.1:" + server.port();
            HttpResult result = new UrlConnectionTransport()
                    .request("GET", base + "/missing", null, null);
            assertEquals(404, result.code);
            assertEquals("not found", result.body);
        } finally {
            server.close();
        }
    }

    @Test
    void sendsTokenAndBody() throws Exception {
        MiniServer server = new MiniServer();
        try {
            String base = "http://127.0.0.1:" + server.port();
            HttpResult result = new UrlConnectionTransport()
                    .request("POST", base + "/echo", "{\"a\":1}", "tok-123");
            assertEquals(200, result.code);
            assertTrue(result.body.contains("token\":\"token tok-123"));
            assertTrue(result.body.contains("method\":\"POST"));
            assertTrue(result.body.contains("length\":7"));
        } finally {
            server.close();
        }
    }

    @Test
    void anonymousRequestSendsNoAuthorization() throws Exception {
        MiniServer server = new MiniServer();
        try {
            String base = "http://127.0.0.1:" + server.port();
            HttpResult result = new UrlConnectionTransport()
                    .request("GET", base + "/echo", null, null);
            assertTrue(result.body.contains("token\":\"\""));
        } finally {
            server.close();
        }
    }

    @Test
    void failureStatusIsNotSuccess() {
        assertFalse(new HttpResult(404, "").isSuccess());
        assertFalse(new HttpResult(500, "").isSuccess());
        assertTrue(new HttpResult(200, "").isSuccess());
        assertTrue(new HttpResult(201, "").isSuccess());
    }

    @Test
    void pathEncodingKeepsSlashesAndEncodesSpaces() {
        assertEquals("a/b%20c/d", LeaderboardService.encodePath("a/b c/d"));
        assertEquals("challenges/2026/2026-12-07.json",
                LeaderboardService.encodePath("challenges/2026/2026-12-07.json"));
        // 中文目录名必须转成 %XX，否则 raw 地址会 404。
        assertTrue(LeaderboardService.encodePath("成绩/x.json").startsWith("%"));
    }
}
