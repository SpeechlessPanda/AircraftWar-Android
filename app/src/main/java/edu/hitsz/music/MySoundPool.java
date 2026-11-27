package edu.hitsz.music;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.SoundPool;

import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import edu.hitsz.R;

/**
 * 音效播放器（PPT 4.3.2 要求的位置与类名）。
 * <p>
 * 用 {@link SoundPool} 而不是 {@code MediaPlayer}：音效短、要求低延迟，且允许多路叠加。
 * 背景音乐不归本类管，见 {@link MyMediaPlayer}。
 * <p>
 * 调用方是 View（{@code ui.BaseGame}）：碰撞检测在 Model 里完成，Model 只发
 * {@code GameEvent}，由 View 在这里翻译成声音——这样 MVC 的“View 不反向调业务”仍然成立。
 */
public class MySoundPool {

    private static final int MAX_STREAMS = 8;

    private final SoundPool soundPool;
    private final int bulletHit;
    private final int bombExplosion;
    private final int getSupply;
    private final int gameOver;

    /** 已解码完成的 sampleId。SoundPool.load 是异步的，不能假设立刻可播。 */
    private final Set<Integer> loaded = Collections.newSetFromMap(new ConcurrentHashMap<>());
    /** 解码完成前请求播放的音效，完成后补播一次，避免“第一次中弹没声”。 */
    private final Set<Integer> queued = Collections.newSetFromMap(new ConcurrentHashMap<>());

    private volatile boolean muted;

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

    /** 子弹命中：敌机子弹打中英雄机，或英雄子弹打中敌机。 */
    public void playBulletHit() {
        play(bulletHit);
    }

    /** 英雄机吃到炸弹道具。 */
    public void playBombExplosion() {
        play(bombExplosion);
    }

    /** 英雄机吃到非炸弹道具。 */
    public void playGetSupply() {
        play(getSupply);
    }

    /** 英雄机阵亡。 */
    public void playGameOver() {
        play(gameOver);
    }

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

    /** 静音时直接丢弃音效（它们很短，不需要补播）。 */
    public void setMuted(boolean muted) {
        this.muted = muted;
        if (muted) {
            queued.clear();
        }
    }

    public boolean isMuted() {
        return muted;
    }

    /** 释放原生资源，Activity 销毁时调用。 */
    public void release() {
        queued.clear();
        loaded.clear();
        soundPool.release();
    }
}
