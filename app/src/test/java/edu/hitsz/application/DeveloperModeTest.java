package edu.hitsz.application;

import edu.hitsz.aircraft.HeroAircraft;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 开发者模式的契约：血量 100000、射击周期 2.5 帧（0.1 秒），
 * 且难度成长不能把射速改回去；关闭时行为与普通模式一致。
 */
class DeveloperModeTest {

    @AfterEach
    void restoreHeroState() {
        HeroAircraft.getInstance().resetForNewGame();
    }

    @Test
    void developerModeRaisesHeroHpToConfiguredValue() {
        Game game = GameFactory.create("normal", null, null, true);

        assertEquals(Game.DEVELOPER_HERO_HP, game.getHeroAircraft().getMaxHp(), "上限应被抬高");
        assertEquals(Game.DEVELOPER_HERO_HP, game.getHeroAircraft().getHp(), "当前血量应拉满");
        assertTrue(game.isDeveloperMode());
    }

    @Test
    void developerModeShortensShootCycleToTwoAndAHalfFrames() {
        Game game = GameFactory.create("normal", null, null, true);

        assertEquals(Game.DEVELOPER_HERO_SHOOT_CYCLE, game.getHeroShootCycleForTest(), 1e-6,
                "0.1 秒 ÷ 40ms 应为 2.5 帧");
    }

    @Test
    void difficultyProgressionCannotRaiseShootCycleInDeveloperMode() {
        Game game = GameFactory.create("hard", null, null, true);
        game.start();
        // HardGame 每 250 帧提升一次难度，并会下调 heroShootCycle；跑过一轮看有没有被改掉。
        for (int i = 0; i < 260; i++) {
            game.tick();
        }

        assertEquals(Game.DEVELOPER_HERO_SHOOT_CYCLE, game.getHeroShootCycleForTest(), 1e-6,
                "难度成长后射速仍应保持 0.1 秒");
        assertTrue(game.getHeroAircraft().getHp() > 0, "开发者模式下撞机不应秒杀，260 帧后英雄机仍应存活");
    }

    @Test
    void normalModeKeepsDefaultHpAndShootCycle() {
        Game game = GameFactory.create("normal", null, null, false);

        assertEquals(100, game.getHeroAircraft().getHp(), "普通模式仍是 100 血");
        assertEquals(12.0, game.getHeroShootCycleForTest(), 1e-6, "普通模式仍是 NormalGame 的 12 帧");
        assertFalse(game.isDeveloperMode());
    }
}
