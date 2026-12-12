package edu.hitsz.net;

import java.util.ArrayList;
import java.util.List;

/**
 * @brief 一次读写的结果：状态 + 数据 + 可展示的消息。
 * <p>
 * 不用异常传递失败：网络失败是正常路径（地铁里、飞行模式），界面每次都要
 * 处理，用返回值比 try/catch 更容易写完整。
 *
 * @param <T> 数据类型
 */
public final class NetResult<T> {

    /** @brief 状态。 */
    public final NetStatus status;
    /** @brief 数据，失败时为 {@code null}。 */
    public final T value;
    /** @brief 给用户看的简短说明，成功时可能为空串。 */
    public final String message;

    /**
     * @brief 创建结果。
     *
     * @param status  状态
     * @param value   数据
     * @param message 说明
     */
    private NetResult(NetStatus status, T value, String message) {
        this.status = status;
        this.value = value;
        this.message = message == null ? "" : message;
    }

    /**
     * @brief 成功结果。
     *
     * @param value 数据
     * @param <T>   类型
     * @return 结果
     */
    public static <T> NetResult<T> ok(T value) {
        return new NetResult<>(NetStatus.OK, value, "");
    }

    /**
     * @brief 成功结果并带说明（例如「已上传，但远端已有更高分」）。
     *
     * @param value   数据
     * @param message 说明
     * @param <T>     类型
     * @return 结果
     */
    public static <T> NetResult<T> ok(T value, String message) {
        return new NetResult<>(NetStatus.OK, value, message);
    }

    /**
     * @brief 失败结果。
     *
     * @param status  状态
     * @param message 说明
     * @param <T>     类型
     * @return 结果
     */
    public static <T> NetResult<T> fail(NetStatus status, String message) {
        return new NetResult<>(status, null, message);
    }

    /**
     * @brief 是否成功。
     * @return {@link NetStatus#OK} 时返回 {@code true}
     */
    public boolean isOk() {
        return status == NetStatus.OK;
    }
}
