package edu.hitsz.friend;

/**
 * @brief 一个好友：设备标识 + 显示名 + 两个时间。
 * <p>
 * 唯一键是<b>设备 ID</b>而不是昵称：两个同学都叫「小明」很正常，昵称只负责显示。
 * 改名不动 ID，因此不会变成两个好友。
 * <p>
 * 不可变：从库里读出来就是一份快照，要改只能重新构造。
 */
public final class Friend {

    private final String deviceId;
    private final String nickname;
    /** @brief 成为好友的时刻。 */
    private final String addedAt;
    /** @brief 最后一次收到他快照的时刻；用于判断这份数据有多新。 */
    private final String lastSync;

    /**
     * @brief 构造一个好友。
     *
     * @param deviceId 设备标识，不能为空
     * @param nickname 昵称，{@code null} 视为空串
     * @param addedAt  成为好友的时刻
     * @param lastSync 最后一次同步的时刻
     */
    public Friend(String deviceId, String nickname, String addedAt, String lastSync) {
        this.deviceId = deviceId == null ? "" : deviceId;
        this.nickname = nickname == null ? "" : nickname;
        this.addedAt = addedAt == null ? "" : addedAt;
        this.lastSync = lastSync == null ? "" : lastSync;
    }

    public String deviceId() {
        return deviceId;
    }

    public String nickname() {
        return nickname;
    }

    public String addedAt() {
        return addedAt;
    }

    public String lastSync() {
        return lastSync;
    }
}
