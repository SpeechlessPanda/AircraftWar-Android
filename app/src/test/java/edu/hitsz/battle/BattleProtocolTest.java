package edu.hitsz.battle;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 报文编解码契约。
 * <p>
 * 服务端与客户端是两份独立的实现（各自约 80 行手写解析），协议一旦错位，
 * 表现是「连上了但没反应」——最难排的一类问题。所以这里把每一类报文的
 * 拼装与解析都固定下来。
 */
class BattleProtocolTest {

    @Test
    void createCarriesNameAndDifficulty() {
        Map<String, String> msg = BattleProtocol.parse(BattleProtocol.create("胡欢欢", "hard"));
        assertEquals("CREATE", BattleProtocol.type(msg));
        assertEquals("胡欢欢", BattleProtocol.str(msg, "name"));
        assertEquals("hard", BattleProtocol.str(msg, "diff"));
    }

    @Test
    void joinCarriesFourDigitCode() {
        Map<String, String> msg = BattleProtocol.parse(BattleProtocol.join("李烨萍", "4821"));
        assertEquals("JOIN", BattleProtocol.type(msg));
        assertEquals("4821", BattleProtocol.str(msg, "code"));
    }

    @Test
    void readyEncodesBooleanNotString() {
        // 服务端用 bool() 读，值必须是裸 true/false 而不是 "true"。
        assertTrue(BattleProtocol.ready(true).contains("\"ready\":true"));
        assertTrue(BattleProtocol.ready(false).contains("\"ready\":false"));
    }

    @Test
    void scoreIsPlainNumber() {
        Map<String, String> msg = BattleProtocol.parse(BattleProtocol.score(350));
        assertEquals("SCORE", BattleProtocol.type(msg));
        assertEquals(350, BattleProtocol.num(msg, "score", -1));
    }

    @Test
    void deadCarriesFinalScore() {
        Map<String, String> msg = BattleProtocol.parse(BattleProtocol.dead(980));
        assertEquals("DEAD", BattleProtocol.type(msg));
        assertEquals(980, BattleProtocol.num(msg, "score", -1));
    }

    @Test
    void stateRoundTripsHeroPosition() {
        Map<String, String> msg = BattleProtocol.parse(
                BattleProtocol.state(new RivalPosition(256, 900)));
        assertEquals("STATE", BattleProtocol.type(msg));

        RivalPosition decoded = BattleProtocol.position(msg);
        assertEquals(256, decoded.x());
        assertEquals(900, decoded.y());
    }

    @Test
    void stateDoesNotCarryEnemyList() {
        // 敌机不同步：报文里只有两个坐标，这样做是为了让虚影不和自己场上的敌机混淆，
        // 也把每帧的报文压到三十来字节。
        String line = BattleProtocol.state(new RivalPosition(10, 20));
        assertFalse(line.contains("\"e\""), "STATE 不应再携带敌机数组：" + line);
        // type + hx + hy 三个字段，多一个就说明又塞了东西进来。
        assertEquals(3, countColons(line), "STATE 应只有 type/hx/hy 三个字段：" + line);
    }

    private static int countColons(String line) {
        int count = 0;
        for (int i = 0; i < line.length(); i++) {
            if (line.charAt(i) == ':') {
                count++;
            }
        }
        return count;
    }

    @Test
    void roomSnapshotParsesAllSevenFields() {
        String line = "{\"type\":\"ROOM\",\"code\":\"4821\",\"diff\":\"normal\","
                + "\"host\":\"甲\",\"hostReady\":true,\"guest\":\"乙\",\"guestReady\":false,"
                + "\"side\":\"B\"}";
        RoomInfo room = BattleProtocol.room(BattleProtocol.parse(line));

        assertEquals("4821", room.code());
        assertEquals("normal", room.difficulty());
        assertEquals("甲", room.host());
        assertTrue(room.hostReady());
        assertEquals("乙", room.guest());
        assertFalse(room.guestReady());
        assertEquals("B", room.mySide());

        // 收件人是 B（加入方），因此「我」是乙、「对手」是甲。
        assertFalse(room.iAmHost());
        assertEquals("乙", room.myName());
        assertEquals("甲", room.rivalName());
        assertTrue(room.full());
    }

    @Test
    void roomWithoutGuestIsNotFull() {
        String line = "{\"type\":\"ROOM\",\"code\":\"1000\",\"diff\":\"easy\","
                + "\"host\":\"甲\",\"hostReady\":false,\"guest\":\"\",\"guestReady\":false,"
                + "\"side\":\"A\"}";
        RoomInfo room = BattleProtocol.room(BattleProtocol.parse(line));
        assertTrue(room.iAmHost());
        assertFalse(room.full());
        assertEquals("", room.rivalName());
    }

    @Test
    void resultParsesWinAndScores() {
        String line = "{\"type\":\"RESULT\",\"win\":true,\"my\":980,\"rival\":850,"
                + "\"reason\":\"both_dead\"}";
        BattleResult result = BattleProtocol.result(BattleProtocol.parse(line));

        assertTrue(result.win());
        assertEquals(980, result.my());
        assertEquals(850, result.rival());
        assertEquals(BattleResult.REASON_BOTH_DEAD, result.reason());
        assertEquals("胜利", result.title());
        assertFalse(result.draw());
    }

    @Test
    void drawResultIsNeitherWinNorLoss() {
        BattleResult result = BattleProtocol.result(BattleProtocol.parse(
                "{\"type\":\"RESULT\",\"win\":false,\"my\":500,\"rival\":500,\"reason\":\"draw\"}"));
        assertTrue(result.draw());
        assertEquals("平局", result.title());
    }

    @Test
    void rivalLeftResultExplainsWhy() {
        BattleResult result = BattleProtocol.result(BattleProtocol.parse(
                "{\"type\":\"RESULT\",\"win\":true,\"my\":0,\"rival\":640,\"reason\":\"rival_left\"}"));
        assertTrue(result.win());
        assertEquals(BattleResult.REASON_RIVAL_LEFT, result.reason());
        assertEquals(640, result.rival());
    }

    @Test
    void parseIsTolerantOfGarbage() {
        // 一条坏报文只能变成空表，绝不能抛异常——否则读线程会死掉。
        assertEquals(0, BattleProtocol.parse(null).size());
        assertEquals(0, BattleProtocol.parse("").size());
        assertEquals(0, BattleProtocol.parse("not json at all").size());
        assertEquals(0, BattleProtocol.parse("{}").size());
        assertEquals("", BattleProtocol.type(BattleProtocol.parse("{}")));
    }

    @Test
    void escapeKeepsJsonValid() {
        String line = BattleProtocol.create("他说\"你好\"\n换行", "normal");
        Map<String, String> msg = BattleProtocol.parse(line);
        assertEquals("他说\"你好\"\n换行", BattleProtocol.str(msg, "name"));
        // 换行必须被转义：报文本身不允许跨行，否则 readLine 会把一条 JSON 拆成两条。
        assertFalse(line.contains("\n"));
    }
}
