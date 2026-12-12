package edu.hitsz.net;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 分片文件的解析与序列化契约。
 * <p>
 * 远端数据可能被手工改坏、被旧版本写成缺字段、或多出未知模式；解析必须
 * 退回安全默认值，绝不能把界面拖崩。
 */
class ShardTest {

    /** 固定模式列表。 */
    private static final List<String> MODES = NetConfig.MODES;

    @Test
    void parseRoundTripsThroughToJson() {
        Shard shard = new Shard(MODES);
        PlayerRecord record = new PlayerRecord(PlayerKey.of("小明"), "小明");
        record.submit("easy", 320, "2026-12-07 10:11:12");
        shard.players().put(record.key(), record);
        shard.recomputeTop();

        Shard parsed = Shard.parse(shard.toJson(), MODES);

        PlayerRecord restored = parsed.players().get(record.key());
        assertEquals("小明", restored.name());
        assertEquals(320, restored.best("easy").score());
        assertEquals("2026-12-07 10:11:12", restored.best("easy").time());
        assertEquals(1, parsed.top("easy").size());
    }

    @Test
    void parseSurvivesGarbage() {
        assertTrue(Shard.parse("not json", MODES).players().isEmpty());
        assertTrue(Shard.parse("", MODES).players().isEmpty());
        assertTrue(Shard.parse("[]", MODES).players().isEmpty());
        assertTrue(Shard.parse("{\"players\": []}", MODES).players().isEmpty());
        assertTrue(Shard.parse("{\"players\": {\"k\": 3}}", MODES).players().isEmpty());
    }

    @Test
    void parseIgnoresRecordsWithoutUsableName() {
        String text = "{\"players\": {"
                + "\"a\": {\"name\": \"\", \"best\": {\"easy\": {\"s\": 1, \"t\": \"t\"}}},"
                + "\"b\": {\"best\": {\"easy\": {\"s\": 2, \"t\": \"t\"}}},"
                + "\"c\": {\"name\": \"ok\", \"best\": {\"easy\": {\"s\": 3, \"t\": \"t\"}}}"
                + "}}";

        Shard shard = Shard.parse(text, MODES);

        assertEquals(1, shard.players().size());
        assertEquals("ok", shard.players().values().iterator().next().name());
    }

    @Test
    void parseDropsScoresOfUnknownModes() {
        String text = "{\"modes\": [\"easy\"], \"players\": {\"a\": {\"name\": \"a\", "
                + "\"best\": {\"easy\": {\"s\": 5, \"t\": \"t\"}, \"hard\": {\"s\": 9, \"t\": \"t\"}}}}}";

        Shard shard = Shard.parse(text, MODES);

        PlayerRecord record = shard.players().get("a");
        assertEquals(5, record.best("easy").score());
        assertNull(record.best("hard"));
    }

    @Test
    void parseDropsTopEntriesForUnknownPlayers() {
        String text = "{\"modes\": [\"easy\"], \"players\": {\"a\": {\"name\": \"a\", "
                + "\"best\": {\"easy\": {\"s\": 5, \"t\": \"t\"}}}}, "
                + "\"top\": {\"easy\": [\"a\", \"ghost\"]}}";

        Shard shard = Shard.parse(text, MODES);

        assertEquals(Collections.singletonList("a"), shard.top("easy"));
    }

    @Test
    void submitOnlyReplacesWithHigherScore() {
        PlayerRecord record = new PlayerRecord("k", "k");

        assertTrue(record.submit("easy", 100, "2026-12-01 10:00:00"));
        assertFalse(record.submit("easy", 100, "2026-12-02 10:00:00"));
        assertFalse(record.submit("easy", 99, "2026-12-03 10:00:00"));
        assertEquals(100, record.best("easy").score());
        assertEquals("2026-12-01 10:00:00", record.best("easy").time());
        assertTrue(record.submit("easy", 101, "2026-12-04 10:00:00"));
    }

    @Test
    void attemptsAreSerializedOnlyWhenPresent() {
        PlayerRecord without = new PlayerRecord("k", "k");
        assertFalse(without.toJson().contains("attempts"));

        PlayerRecord with = new PlayerRecord("k", "k");
        with.setAttempts(2);
        assertTrue(with.toJson().contains("\"attempts\": 2"));

        with.setAttempts(-5);
        assertTrue(with.toJson().contains("\"attempts\": 0"));
    }

    @Test
    void attemptsSurviveRoundTrip() {
        Shard shard = new Shard(Collections.singletonList("challenge"));
        PlayerRecord record = new PlayerRecord(PlayerKey.of("me"), "me");
        record.submit("challenge", 900, "2026-12-07 12:00:00");
        record.setAttempts(2);
        shard.players().put(record.key(), record);
        shard.recomputeTop();

        Shard parsed = Shard.parse(shard.toJson(), Collections.singletonList("challenge"));

        assertEquals(Integer.valueOf(2), parsed.players().get(record.key()).attempts());
    }

    @Test
    void jsonEscapesQuotesAndControlChars() {
        String quoted = Json.quote("a\"b\\c\nd\t");
        assertEquals("\"a\\\"b\\\\c\\nd\\t\"", quoted);
        assertEquals("a\"b\\c\nd\t", Json.parse(quoted));
    }

    @Test
    void jsonParsesUnicodeEscape() {
        assertEquals("夜", Json.parse("\"\\u591c\""));
    }

    @Test
    void jsonRejectsTrailingContent() {
        boolean threw = false;
        try {
            Json.parse("{} {}");
        } catch (Json.JsonException expected) {
            threw = true;
        }
        assertTrue(threw);
    }

    @Test
    void jsonHandlesNestedStructures() {
        Object parsed = Json.parse("{\"a\":[1,2,{\"b\":\"c\"}],\"d\":true,\"e\":null}");
        assertTrue(parsed instanceof java.util.Map);
        java.util.Map<?, ?> map = (java.util.Map<?, ?>) parsed;
        assertEquals(Arrays.asList(1.0, 2.0), map.get("a") instanceof List
                ? ((List<?>) map.get("a")).subList(0, 2) : null);
        assertEquals(Boolean.TRUE, map.get("d"));
        assertNull(map.get("e"));
    }
}
