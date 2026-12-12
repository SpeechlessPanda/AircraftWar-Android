package edu.hitsz.battle;

/**
 * @brief 房间快照，服务端每次状态变化都全量广播一条。
 * <p>
 * 房主建房时选难度，加入方<b>只读</b>——两人必须同一档，否则分数不可比。
 * {@code mySide} 是「收件人视角」：同一份房间状态发给房主是 {@code "A"}，
 * 发给加入方是 {@code "B"}，客户端据此判断「哪个槽是我」。
 *
 * @param code       四位房间号
 * @param difficulty 难度，取值 easy / normal / hard
 * @param host       房主名字
 * @param hostReady  房主是否已准备
 * @param guest      加入方名字，未加入时为空串
 * @param guestReady 加入方是否已准备
 * @param mySide     本方阵营，{@code "A"} 或 {@code "B"}
 */
public record RoomInfo(String code, String difficulty, String host, boolean hostReady,
        String guest, boolean guestReady, String mySide) {

    /**
     * @brief 本方是否是房主。
     *
     * @return {@code true} 表示我是 A（房主）
     */
    public boolean iAmHost() {
        return "A".equals(mySide);
    }

    /**
     * @brief 本方是否已准备。
     *
     * @return 本方槽位的准备状态
     */
    public boolean myReady() {
        return iAmHost() ? hostReady : guestReady;
    }

    /**
     * @brief 对手是否已准备。
     *
     * @return 对端槽位的准备状态
     */
    public boolean rivalReady() {
        return iAmHost() ? guestReady : hostReady;
    }

    /**
     * @brief 本方名字。
     *
     * @return 我是 A 时返回房主名，否则返回加入方名
     */
    public String myName() {
        return iAmHost() ? host : guest;
    }

    /**
     * @brief 对手名字。
     *
     * @return 对方槽位的名字，对方还没进来时为空串
     */
    public String rivalName() {
        return iAmHost() ? guest : host;
    }

    /**
     * @brief 房间是否已坐满两人。
     *
     * @return {@code true} 表示两人都在房间里
     */
    public boolean full() {
        return guest != null && !guest.isEmpty();
    }
}
