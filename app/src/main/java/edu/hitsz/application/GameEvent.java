package edu.hitsz.application;

/**
 * 一帧内发生的、需要“出声”的事件。
 * <p>
 * MVC 边界：Model 只描述<b>发生了什么</b>，不关心怎么发声。音频是输出，
 * 由 View（{@code ui.BaseGame}）在 {@code drainEvents()} 后交给 {@code music} 包播放。
 * <p>
 * 这样 {@code Game} 仍然不 import 任何 Android 或音频类，JVM 单测可以直接验证事件。
 */
public enum GameEvent {

    /** 子弹命中：敌机子弹打中英雄机，或英雄子弹打中敌机，都是这一条。 */
    BULLET_HIT,

    /** 英雄机吃到炸弹道具。 */
    BOMB_EXPLOSION,

    /** 英雄机吃到非炸弹道具。 */
    GET_SUPPLY,

    /** Boss 出场，BGM 应切到 Boss 曲。 */
    BOSS_APPEARED,

    /** Boss 被击毁，BGM 应切回普通曲。 */
    BOSS_DEFEATED,

    /** 英雄机阵亡，整局结束。 */
    GAME_OVER
}
