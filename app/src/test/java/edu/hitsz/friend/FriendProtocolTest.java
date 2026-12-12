package edu.hitsz.friend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * @brief 协议编解码：构造出来的报文必须能被自己解析回来，坏输入不许抛。
 */
class FriendProtocolTest {

    private static final String DEVICE = "a1b2c3d4e5f60001";

    @Test
    @DisplayName("hello 带齐设备 ID、昵称、校验码")
    void helloFields() {
        FriendProtocol.Msg msg = FriendProtocol.parse(
                FriendProtocol.hello(DEVICE, "小明", "3847"));

        assertNotNull(msg);
        assertEquals(FriendProtocol.T_HELLO, msg.type());
        assertEquals(DEVICE, msg.deviceId());
        assertEquals("小明", msg.nickname());
        assertEquals("3847", msg.code());
    }

    @Test
    @DisplayName("ack 通过时不带错误码，拒绝时带原因")
    void ackOkAndRejected() {
        FriendProtocol.Msg ok = FriendProtocol.parse(
                FriendProtocol.ack(DEVICE, "小红", true, FriendProtocol.E_BAD_CODE));
        assertTrue(ok.ok());
        assertEquals("", ok.error());

        FriendProtocol.Msg rejected = FriendProtocol.parse(
                FriendProtocol.ack(DEVICE, "小红", false, FriendProtocol.E_BAD_CODE));
        assertFalse(rejected.ok());
        assertEquals(FriendProtocol.E_BAD_CODE, rejected.error());
    }

    @Test
    @DisplayName("sync 往返：三种模式与达成时间都还原")
    void syncRoundTrip() {
        List<FriendScore> scores = Arrays.asList(
                new FriendScore("easy", 1200, "2026-12-01 10:00:00"),
                new FriendScore("normal", 3400, "2026-12-05 21:10:00"),
                new FriendScore("hard", 800, "2026-11-30 19:00:00"));

        FriendProtocol.Msg msg = FriendProtocol.parse(
                FriendProtocol.sync(DEVICE, "小红", "2026-12-12 22:30:00", scores));

        assertNotNull(msg);
        assertEquals(FriendProtocol.T_SYNC, msg.type());
        assertEquals("2026-12-12 22:30:00", msg.timestamp());
        assertEquals(3, msg.scores().size());
        assertEquals("easy", msg.scores().get(0).difficulty());
        assertEquals(1200, msg.scores().get(0).score());
        assertEquals("2026-12-01 10:00:00", msg.scores().get(0).achievedAt());
        assertEquals(3400, msg.scores().get(1).score());
    }

    @Test
    @DisplayName("同步一个还没有成绩的人：分数数组为空而不是解析失败")
    void syncWithoutScores() {
        FriendProtocol.Msg msg = FriendProtocol.parse(
                FriendProtocol.sync(DEVICE, "新人", "2026-12-12 22:30:00", null));
        assertNotNull(msg);
        assertEquals(0, msg.scores().size());
    }

    @Test
    @DisplayName("坏报文一律返回 null，不把异常抛给界面")
    void garbageReturnsNull() {
        assertNull(FriendProtocol.parse(null));
        assertNull(FriendProtocol.parse(""));
        assertNull(FriendProtocol.parse("不是 json"));
        assertNull(FriendProtocol.parse("{\"t\":}"));
        assertNull(FriendProtocol.parse("[1,2,3]"));
        assertNull(FriendProtocol.parse("{\"v\":1}"));
    }

    @Test
    @DisplayName("未知字段忽略，不影响已有字段解析")
    void unknownFieldsIgnored() {
        FriendProtocol.Msg msg = FriendProtocol.parse(
                "{\"t\":\"hello\",\"d\":\"" + DEVICE + "\",\"n\":\"小明\",\"c\":\"1234\","
                        + "\"future\":{\"a\":[1,2]},\"x\":null}");
        assertNotNull(msg);
        assertEquals(FriendProtocol.T_HELLO, msg.type());
        assertEquals("1234", msg.code());
    }

    @Test
    @DisplayName("分数项缺字段时逐项容错，不整条丢弃")
    void toleratesIncompleteScoreEntries() {
        FriendProtocol.Msg msg = FriendProtocol.parse(
                "{\"t\":\"sync\",\"s\":[{\"m\":\"easy\",\"v\":100},{\"v\":200},"
                        + "{\"m\":\"hard\"}]}");
        assertNotNull(msg);
        assertEquals(2, msg.scores().size());
        assertEquals(100, msg.scores().get(0).score());
        assertEquals("", msg.scores().get(0).achievedAt());
        assertEquals(0, msg.scores().get(1).score());
    }

    @Test
    @DisplayName("bye 只有类型字段")
    void byeMinimal() {
        FriendProtocol.Msg msg = FriendProtocol.parse(FriendProtocol.bye());
        assertNotNull(msg);
        assertEquals(FriendProtocol.T_BYE, msg.type());
    }
}
