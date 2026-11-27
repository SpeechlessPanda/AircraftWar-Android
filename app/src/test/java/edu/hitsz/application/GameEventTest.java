package edu.hitsz.application;

import edu.hitsz.aircraft.HeroAircraft;
import edu.hitsz.aircraft.MobEnemy;
import edu.hitsz.bullet.HeroBullet;
import edu.hitsz.dao.ScoreStorage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 事件契约：Model 只描述"发生了什么"，声音由 View 播放。
 * <p>
 * 这里守住两件事：命中会发 {@link GameEvent#BULLET_HIT}；阵亡只发一次
 * {@link GameEvent#GAME_OVER}，且取走后队列清空。
 */
class GameEventTest {

    @TempDir
    Path tempDir;

    @BeforeEach
    void redirectStorage() {
        ScoreStorage.setBaseDir(tempDir);
        HeroAircraft.getInstance().resetForNewGame();
    }

    @AfterEach
    void restoreHero() {
        HeroAircraft.getInstance().resetForNewGame();
    }

    @Test
    void heroBulletHittingEnemyEmitsBulletHit() {
        NormalGame game = new NormalGame(null);
        game.start();

        game.enemyAircraftsForTest().add(new MobEnemy(200, 200, 0, 0, 30));
        game.heroBulletsForTest().add(new HeroBullet(200, 200, 0, 0, 1));

        game.crashCheckForTest();

        assertEquals(List.of(GameEvent.BULLET_HIT), game.drainEvents());
    }

    @Test
    void gameOverEmitsOnceAndDrainClearsQueue() {
        NormalGame game = new NormalGame(null);
        game.start();

        game.getHeroAircraft().decreaseHp(Integer.MAX_VALUE);
        game.tick();

        assertTrue(game.drainEvents().contains(GameEvent.GAME_OVER));

        // 第二次 tick 已被 gameOverNotified 挡住，不应再产生事件。
        game.tick();
        assertTrue(game.drainEvents().isEmpty());
    }
}
