package edu.hitsz.net;

import edu.hitsz.BuildConfig;

/**
 * @brief 构建期注入的上传令牌。
 * <p>
 * 令牌来自 {@code app/build.gradle} 的 {@code buildConfigField}：优先读环境变量
 * {@code GITEE_TOKEN}，其次读本机 {@code local.properties} 的 {@code gitee.token}。
 * 仓库里没有令牌，构建产物（APK）里才有，且仅对本仓库有写权限。
 * <p>
 * 未配置时返回空串，{@code LeaderboardService} 会把写操作降级为
 * 「只能查看榜单」，不是崩溃。
 */
public final class UploadToken {

    /** @brief 工具类不允许实例化。 */
    private UploadToken() {
    }

    /**
     * @brief 返回令牌。
     *
     * @return 令牌，未配置时为空串
     */
    public static String value() {
        String token = BuildConfig.GITEE_TOKEN;
        return token == null ? "" : token.trim();
    }
}
