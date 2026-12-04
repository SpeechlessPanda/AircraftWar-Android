package edu.hitsz.application;

/**
 * @brief 一帧内发生、需要“出声”的事件。
 * <p>
 * MVC 边界：Model 只描述<b>发生了什么</b>，不关心怎么发声。音频是输出，
 * 由 View（{@code ui.BaseGame}）在 {@link Game#drainEvents()} 后交给
 * {@code music} 包播放。
 * <p>
 * 这样 {@code Game} 仍然不 import 任何 Android 或音频类，JVM 单测可以直接
 * 断言“这一帧发出了哪些事件”，而不必去监听声音。
 */
public enum GameEvent {

    /** @brief 子弹命中：敌弹打中英雄机，或英雄子弹打中敌机，都是这一条。 */
    BULLET_HIT,

    /** @brief 英雄机吃到炸弹道具。 */
    BOMB_EXPLOSION,

    /** @brief 英雄机吃到非炸弹道具。 */
    GET_SUPPLY,

    /** @brief Boss 出场，BGM 应切到 Boss 曲。 */
    BOSS_APPEARED,

    /** @brief Boss 被击毁，BGM 应切回普通曲。 */
    BOSS_DEFEATED,

    /** @brief 英雄机阵亡，整局结束。 */
    GAME_OVER
}
