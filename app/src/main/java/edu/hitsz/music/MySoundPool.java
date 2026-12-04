package edu.hitsz.music;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.SoundPool;

import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import edu.hitsz.R;

/**
 * @brief 音效播放器（PPT 4.3.2 要求的位置与类名）。
 * <p>
 * 用 {@link SoundPool} 而不是 {@code MediaPlayer}：音效短、要求低延迟，
 * 且允许多路叠加。背景音乐不归本类管，见 {@link MyMediaPlayer}。
 * <p>
 * 调用方是 View（{@code ui.BaseGame}）：碰撞检测在 Model 里完成，Model 只发
 * {@code GameEvent}，由 View 在这里翻译成声音——这样 MVC 的“View 不反向调业务”
 * 仍然成立。
 * <p>
 * 一个容易踩的坑：{@code SoundPool.load} 是异步的，构造完立刻 {@code play}
 * 很可能还没解码完，声音会被丢掉。这里用两个集合记录“已解码”和“等待补播”，
 * 在 {@code OnLoadCompleteListener} 里补一次，保证第一次中弹也有声。
 */
public class MySoundPool {

    /** @brief 同时可播放的流数量上限。 */
    private static final int MAX_STREAMS = 8;

    /** @brief 底层播放器。 */
    private final SoundPool soundPool;
    /** @brief 四个音效的 sampleId，{@code load} 的返回值。 */
    private final int bulletHit;
    private final int bombExplosion;
    private final int getSupply;
    private final int gameOver;

    /** @brief 已解码完成的 sampleId。SoundPool.load 是异步的，不能假设立刻可播。 */
    private final Set<Integer> loaded = Collections.newSetFromMap(new ConcurrentHashMap<>());
    /** @brief 解码完成前请求播放的音效，完成后补播一次，避免“第一次中弹没声”。 */
    private final Set<Integer> queued = Collections.newSetFromMap(new ConcurrentHashMap<>());

    /** @brief 是否静音，{@code volatile} 让解码线程也能看到变化。 */
    private volatile boolean muted;

    /**
     * @brief 创建播放器并开始异步加载四个音效。
     * <p>
     * 用 {@code SoundPool.Builder} 而不是已废弃的构造方法：它可以链式设置
     * 最大流数与音频属性。{@code USAGE_GAME} 让系统按游戏音量通道处理，
     * {@code CONTENT_TYPE_SONIFICATION} 表明这是短提示音。
     * <p>
     * 加载完成的回调里先判断 {@code status != 0}，非零表示解码失败，
     * 直接忽略。成功则加入 {@code loaded}，并按需补播 {@code queued} 中的请求。
     *
     * @param context 任意 Context，内部转成 ApplicationContext
     */
    public MySoundPool(Context context) {
        Context appContext = context.getApplicationContext();
        soundPool = new SoundPool.Builder()
                .setMaxStreams(MAX_STREAMS)
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build())
                .build();
        soundPool.setOnLoadCompleteListener((pool, sampleId, status) -> {
            if (status != 0) {
                return;
            }
            loaded.add(sampleId);
            if (queued.remove(sampleId)) {
                pool.play(sampleId, 1f, 1f, 1, 0, 1f);
            }
        });

        bulletHit = soundPool.load(appContext, R.raw.bullet_hit, 1);
        bombExplosion = soundPool.load(appContext, R.raw.bomb_explosion, 1);
        getSupply = soundPool.load(appContext, R.raw.get_supply, 1);
        gameOver = soundPool.load(appContext, R.raw.game_over, 1);
    }

    /**
     * @brief 播放子弹命中音效。
     */
    public void playBulletHit() {
        play(bulletHit);
    }

    /**
     * @brief 播放炸弹爆炸音效。
     */
    public void playBombExplosion() {
        play(bombExplosion);
    }

    /**
     * @brief 播放拾取补给音效。
     */
    public void playGetSupply() {
        play(getSupply);
    }

    /**
     * @brief 播放游戏结束音效。
     */
    public void playGameOver() {
        play(gameOver);
    }

    /**
     * @brief 按 sampleId 播放。
     * <p>
     * 静音或 sampleId 为 0（加载失败）时直接返回。已经解码完成就立刻播放，
     * 否则记进 {@code queued}，等加载回调补播。
     * <p>
     * {@code play} 的参数依次是左右声道音量、优先级、循环次数与播放速率；
     * 循环传 0 表示只播一次，音效不应该循环。
     *
     * @param soundId 音效的 sampleId
     */
    private void play(int soundId) {
        if (muted || soundId == 0) {
            return;
        }
        if (loaded.contains(soundId)) {
            soundPool.play(soundId, 1f, 1f, 1, 0, 1f);
            return;
        }
        // 还没解码完：记下来，OnLoadComplete 时补播一次。
        queued.add(soundId);
    }

    /**
     * @brief 设置静音。
     * <p>
     * 静音时清空待播队列：音效很短，等解除静音再补播已经失去意义，
     * 反而会突然冒出一串延迟的声音。
     *
     * @param muted 是否静音
     */
    public void setMuted(boolean muted) {
        this.muted = muted;
        if (muted) {
            queued.clear();
        }
    }

    /**
     * @brief 是否静音。
     * @return {@code true} 表示用户关闭了声音
     */
    public boolean isMuted() {
        return muted;
    }

    /**
     * @brief 释放原生资源，Activity 销毁时调用。
     * <p>
     * 先清空集合再释放播放器：加载回调可能在释放过程中仍被触发，
     * 集合已经清空就不会再往里写。
     */
    public void release() {
        queued.clear();
        loaded.clear();
        soundPool.release();
    }
}
