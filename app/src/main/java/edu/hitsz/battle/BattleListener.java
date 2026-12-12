package edu.hitsz.battle;

/**
 * @brief 网络层向界面层的回调。
 * <p>
 * <b>所有方法都在网络线程上被调用</b>，实现方必须自己切回主线程再改 View
 * （{@code Handler.post}）。这条约定写在这里而不是让网络层代劳，是因为
 * 网络层不持有任何 Android 对象，也就能进 JVM 单测。
 * <p>
 * 每个回调都对应服务端的一种报文，一一对应便于排障：
 * 出问题时先看是哪条报文没来，就知道该查服务端还是查客户端。
 */
public interface BattleListener {

    /**
     * @brief 与服务端建连成功。
     * <p>
     * 建连成功不等于能开局，还要建房 / 加入并双方准备。
     */
    void onConnected();

    /**
     * @brief 收到房间快照。
     * <p>
     * 服务端在<b>任何</b>状态变化时都全量广播一条，界面照着重绘即可，
     * 不需要自己维护增量状态。
     *
     * @param room 房间快照
     */
    void onRoom(RoomInfo room);

    /**
     * @brief 双方都准备好，开局。
     *
     * @param side       本方阵营，{@code "A"} 或 {@code "B"}
     * @param rival      对手名字
     * @param difficulty 本局难度，两人一致
     */
    void onStart(String side, String rival, String difficulty);

    /**
     * @brief 对手分数变化。
     * <p>
     * 服务端<b>只把分数转给对方</b>，所以收到这条报文时它一定是对手的分数，
     * 不需要再用阵营过滤。
     *
     * @param score 对手当前分数
     */
    void onRivalScore(int score);

    /**
     * @brief 对手英雄机位置更新。
     * <p>
     * 高频率（约 25Hz）回调，实现方不要在这里做重活——只把坐标交给
     * 绘制层的插值器（{@code RivalTracker}）即可，插值在渲染时做。
     *
     * @param position 对手英雄机位置
     */
    void onRivalPosition(RivalPosition position);

    /**
     * @brief 结算。
     *
     * @param result 胜负与双方分数
     */
    void onResult(BattleResult result);

    /**
     * @brief 房间被销毁（房主离开）。
     */
    void onClosed();

    /**
     * @brief 出错：连不上、房间号不存在、房间已满、连接断开等。
     *
     * @param code    机器可读的错误码，如 {@code CONNECT_FAILED}
     * @param message 给人看的说明
     */
    void onError(String code, String message);
}
