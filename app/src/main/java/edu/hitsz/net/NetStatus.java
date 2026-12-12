package edu.hitsz.net;

/**
 * @brief 一次网络操作的结果，供界面决定提示文案。
 * <p>
 * 用枚举而不是布尔值：界面要区分「没网」「服务器拒绝」「格式不认」三种情况，
 * 对应完全不同的用户动作（稍后重试 / 联系作者 / 更新客户端）。
 */
public enum NetStatus {

    /** @brief 成功。 */
    OK,
    /** @brief 没有网络或连接失败，可重试。 */
    OFFLINE,
    /** @brief 服务端返回非预期状态，可重试。 */
    SERVER_ERROR,
    /** @brief 数据格式不认识（例如远端升级了 schema），只读降级。 */
    UNSUPPORTED,
    /** @brief 需要令牌但未配置。 */
    NO_TOKEN,
    /** @brief 写入冲突重试后仍失败。 */
    CONFLICT
}
