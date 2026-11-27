package edu.hitsz.music;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.util.Log;

import java.io.IOException;

import edu.hitsz.R;

/**
 * 背景音乐播放器：普通 BGM 与 Boss BGM 互斥切换，同一时刻只有一个实例。
 * <p>
 * 为什么用 {@link MediaPlayer} 而不是 {@code SoundPool}：BGM 是长音频且要循环，
 * SoundPool 适合短音效、不适合整首歌。
 * <p>
 * 调用方是 View（{@code ui.BaseGame}）：Boss 出场 / 被击毁由 Model 发事件，
 * View 据此切歌，Model 不接触任何音频 API。
 * <p>
 * 三个状态位的作用：
 * <ul>
 *   <li>{@code currentResId}：当前“应该”播哪首。切后台或静音时保留，恢复时据此续播。</li>
 *   <li>{@code muted}：用户在 HUD 关掉了声音。</li>
 *   <li>{@code suspended}：Surface 被销毁（切后台、锁屏），先停掉，回来再续。</li>
 * </ul>
 */
public class MyMediaPlayer {

    private static final String TAG = "AircraftWarAudio";

    private final Context context;
    private MediaPlayer player;
    /** 当前应播的 raw 资源；0 表示“不该有音乐”。 */
    private int currentResId;
    private boolean muted;
    private boolean suspended;

    public MyMediaPlayer(Context context) {
        this.context = context.getApplicationContext();
    }

    /** 普通背景音乐。 */
    public synchronized void playBgm() {
        play(R.raw.bgm);
    }

    /** Boss 战背景音乐。 */
    public synchronized void playBossBgm() {
        play(R.raw.bgm_boss);
    }

    private void play(int resId) {
        currentResId = resId;
        if (muted || suspended) {
            // 记住意图，解除静音或回到前台时再真正播放。
            return;
        }
        if (player != null && player.isPlaying()) {
            releasePlayer();
        }
        try {
            MediaPlayer mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build());
            mp.setDataSource(context.getResources().openRawResourceFd(resId));
            mp.setLooping(true);
            mp.setOnErrorListener((player, what, extra) -> {
                Log.w(TAG, "MediaPlayer error " + what + "/" + extra);
                releasePlayer();
                return true;
            });
            mp.prepare();
            mp.start();
            player = mp;
        } catch (IOException | IllegalStateException e) {
            Log.w(TAG, "Failed to play loop audio", e);
            releasePlayer();
        }
    }

    /** 彻底停止，并清掉“应该播哪首”的记录。 */
    public synchronized void stop() {
        currentResId = 0;
        releasePlayer();
    }

    /** Surface 销毁：先停，但记住该播哪首。 */
    public synchronized void suspend() {
        suspended = true;
        releasePlayer();
    }

    /** Surface 重建：按记录续播。 */
    public synchronized void resume() {
        suspended = false;
        if (currentResId != 0) {
            play(currentResId);
        }
    }

    /** 静音：停掉当前 BGM；解除时按记录续播。 */
    public synchronized void setMuted(boolean muted) {
        this.muted = muted;
        if (muted) {
            releasePlayer();
            return;
        }
        if (!suspended && currentResId != 0) {
            play(currentResId);
        }
    }

    public synchronized boolean isMuted() {
        return muted;
    }

    /** 释放资源，Activity 销毁时调用。 */
    public synchronized void release() {
        currentResId = 0;
        releasePlayer();
    }

    private void releasePlayer() {
        if (player == null) {
            return;
        }
        try {
            if (player.isPlaying()) {
                player.stop();
            }
        } catch (IllegalStateException ignored) {
            // 已释放或未准备完成，直接进入 release。
        }
        player.release();
        player = null;
    }
}
