package edu.hitsz.battle;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 联机对局本地状态的契约。
 * <p>
 * 这里不测胜负判定——那是服务端的事。只测「界面依赖的字段有没有被正确维护」，
 * 尤其是重开一局时的清空：残留状态会让第二局一开局就显示上一局的对手分。
 */
class BattleSessionTest {

    @Test
    void freshSessionIsNotStarted() {
        BattleSession session = new BattleSession();
        assertFalse(session.started());
        assertEquals("", session.mySide());
        assertEquals("", session.rivalName());
        assertEquals(0, session.myScore());
        assertEquals(0, session.rivalScore());
        assertFalse(session.myDead());
        assertEquals("normal", session.difficulty());
    }

    @Test
    void applyRoomKeepsMySide() {
        BattleSession session = new BattleSession();
        session.applyRoom(new RoomInfo("4821", "hard", "甲", true, "乙", false, "B"));

        assertEquals("B", session.mySide());
        assertEquals("4821", session.room().code());
        assertEquals("hard", session.room().difficulty());
        assertFalse(session.started(), "收到房间快照还不算开局");
    }

    @Test
    void startRecordsRivalAndDifficulty() {
        BattleSession session = new BattleSession();
        session.markStarted("A", "李烨萍", "easy");

        assertTrue(session.started());
        assertEquals("A", session.mySide());
        assertEquals("李烨萍", session.rivalName());
        assertEquals("easy", session.difficulty());
    }

    @Test
    void missingDifficultyFallsBackToNormal() {
        BattleSession session = new BattleSession();
        session.markStarted("A", "对手", "");
        assertEquals("normal", session.difficulty());
    }

    @Test
    void deadIsReportedOnlyOnce() {
        BattleSession session = new BattleSession();
        assertTrue(session.markDeadOnce(), "第一次阵亡应当允许上报");
        assertFalse(session.markDeadOnce(), "重复上报会让服务端收到两条 DEAD");
        assertTrue(session.myDead());
    }

    @Test
    void resetClearsScoresAndFlags() {
        BattleSession session = new BattleSession();
        session.applyRoom(new RoomInfo("4821", "hard", "甲", true, "乙", true, "A"));
        session.markStarted("A", "乙", "hard");
        session.noteMyScore(980);
        session.noteRivalScore(850);
        session.markDeadOnce();

        session.reset();

        assertFalse(session.started());
        assertFalse(session.myDead());
        assertEquals(0, session.myScore());
        assertEquals(0, session.rivalScore());
        assertEquals("", session.mySide());
        assertEquals(null, session.room());
    }

    @Test
    void roomFullOnlyWhenGuestArrives() {
        RoomInfo waiting = new RoomInfo("1000", "normal", "甲", false, "", false, "A");
        RoomInfo ready = new RoomInfo("1000", "normal", "甲", false, "乙", false, "A");

        assertFalse(waiting.full());
        assertTrue(ready.full());
        assertEquals("乙", ready.rivalName());
        assertEquals("甲", ready.myName());
    }
}
