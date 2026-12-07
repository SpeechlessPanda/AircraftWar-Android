package edu.hitsz.net;

import java.io.IOException;

/**
 * @brief 网络传输的接缝。
 * <p>
 * 榜单逻辑只依赖这个接口，因此单元测试可以用一个内存实现（假网络）跑完整流程：
 * 拉取失败、409 冲突、分片缺文件这些路径都不需要真实网络。
 * <p>
 * 唯一的生产实现是 {@link UrlConnectionTransport}。
 */
public interface HttpTransport {

    /**
     * @brief 发起一次 HTTP 请求。
     *
     * @param method 方法名，{@code GET} / {@code POST} / {@code PUT}
     * @param url    完整地址
     * @param body   请求正文，{@code null} 表示没有正文
     * @param token  访问令牌，{@code null} 表示匿名
     * @return 状态码与正文
     * @throws IOException 连接失败、超时或读写错误
     */
    HttpResult request(String method, String url, String body, String token) throws IOException;
}
