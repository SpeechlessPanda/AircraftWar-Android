package edu.hitsz.server;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/**
 * @brief 房间号注册表。
 * <p>
 * 房间号是 <b>4 位数字</b>（1000–9999），共 9000 个。同一时刻不会有这么多房间，
 * 但生成时仍然查重——号码冲突会让两个房间互相串台。
 * <p>
 * 房间销毁时由 {@link Room} 的回调把号码摘掉，实现回收。
 */
public final class RoomRegistry {

    private static final int MIN_CODE = 1000;
    private static final int MAX_CODE = 9999;

    private final Map<String, Room> rooms = new HashMap<>();
    private final Random random = new Random();

    /**
     * @brief 建房并分配一个未被占用的房间号。
     *
     * @param host       房主连接
     * @param difficulty 房主选择的难度
     * @return 新建的房间
     */
    public synchronized Room create(ClientSession host, String difficulty) {
        String code = nextCode();
        Room room = new Room(code, difficulty, host, () -> remove(code));
        rooms.put(code, room);
        return room;
    }

    /**
     * @brief 按房间号查房。
     *
     * @param code 房间号
     * @return 房间；不存在时返回 {@code null}
     */
    public synchronized Room find(String code) {
        return rooms.get(code);
    }

    /**
     * @brief 摘除一个房间号。
     *
     * @param code 房间号
     */
    public synchronized void remove(String code) {
        rooms.remove(code);
    }

    /**
     * @brief 当前房间数量，用于日志与排障。
     *
     * @return 房间数
     */
    public synchronized int size() {
        return rooms.size();
    }

    private String nextCode() {
        for (int attempt = 0; attempt < 10000; attempt++) {
            String code = String.valueOf(MIN_CODE + random.nextInt(MAX_CODE - MIN_CODE + 1));
            if (!rooms.containsKey(code)) {
                return code;
            }
        }
        // 理论上不可达：9000 个号码被占满说明进程该重启了。
        throw new IllegalStateException("房间号已用尽");
    }
}
