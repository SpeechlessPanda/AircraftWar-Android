package edu.hitsz.music;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.util.Log;

import java.io.IOException;

import edu.hitsz.R;

/**
 * @brief 背景音乐播放器：普通 BGM 与 Boss BGM 互斥切换，同一时刻只有一个实例。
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
 * 三者是独立维度，{@code play} 只在两个布尔都为 {@code false} 时才真正出声。
 * 因此“静音时切到 Boss 曲”不会失败，只是把 {@code currentResId} 记下来，
 * 解除静音后自然播到正确的那一首。
 * <p>
 * 所有公开方法都加 {@code synchronized}：切歌来自绘制线程，静音与生命周期
 * 来自主线程，内部又持有需要成对创建与释放的 {@link MediaPlayer}。
 */
public class MyMediaPlayer {

    /** @brief 日志标签，与界面层共用。 */
    private static final String TAG = "AircraftWarAudio";

    /** @brief 应用级 Context，用来打开 raw 资源。 */
    private final Context context;
    /** @brief 当前播放器，{@code null} 表示没有在播。 */
    private MediaPlayer player;
    /** @brief 当前应播的 raw 资源；0 表示“不该有音乐”。 */
    private int currentResId;
    /** @brief 用户是否关闭了声音。 */
    private boolean muted;
    /** @brief 页面是否已挂起（Surface 销毁）。 */
    private boolean suspended;

    /**
     * @brief 创建播放器。
     * <p>
     * 只保留 {@code getApplicationContext()}：播放器可能比某个 Activity 活得久，
     * 持有 Activity 会阻止它被回收。
     *
     * @param context 任意 Context
     */
    public MyMediaPlayer(Context context) {
        this.context = context.getApplicationContext();
    }

    /**
     * @brief 播放普通背景音乐。
     */
    public synchronized void playBgm() {
        play(R.raw.bgm);
    }

    /**
     * @brief 播放 Boss 战背景音乐。
     */
    public synchronized void playBossBgm() {
        play(R.raw.bgm_boss);
    }

    /**
     * @brief 切换并播放指定资源。
     * <p>
     * 无论是否真的出声，都先记下 {@code currentResId}，它就是“播放意图”。
     * 静音或挂起时直接返回，等解除后再回来播。
     * <p>
     * 真正播放分五步：新建播放器、设置音频属性为游戏音乐、从 raw 资源取
     * 文件描述符、设为循环、同步 {@code prepare()} 后 {@code start()}。
     * 用 {@code prepare()} 而不是 {@code prepareAsync()}：本地小文件、
     * 十几毫秒就完成，异步反而要多写一个回调。
     * <p>
     * {@code setOnErrorListener} 返回 {@code true} 表示错误已被处理：
     * 播放器出错时释放自己，不把异常抛给调用方。音频不可用不应该让游戏崩溃。
     *
     * @param resId raw 资源 ID
     */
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

    /**
     * @brief 彻底停止，并清掉“应该播哪首”的记录。
     * <p>
     * 用于离开游戏页：下次进来应该从普通 BGM 开始，而不是接着上次的
     * Boss 曲。与 {@link #suspend()} 的区别就在是否保留播放意图。
     */
    public synchronized void stop() {
        currentResId = 0;
        releasePlayer();
    }

    /**
     * @brief Surface 销毁：先停，但记住该播哪首。
     */
    public synchronized void suspend() {
        suspended = true;
        releasePlayer();
    }

    /**
     * @brief Surface 重建：按记录续播。
     */
    public synchronized void resume() {
        suspended = false;
        if (currentResId != 0) {
            play(currentResId);
        }
    }

    /**
     * @brief 设置静音。
     * <p>
     * 静音时停掉当前 BGM；解除时只有在页面没有挂起、且有播放意图时才续播。
     * 两个条件都要判断，否则切后台解除静音会立刻出声。
     *
     * @param muted 是否静音
     */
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

    /**
     * @brief 是否静音。
     * @return {@code true} 表示用户关闭了声音
     */
    public synchronized boolean isMuted() {
        return muted;
    }

    /**
     * @brief 释放资源，Activity 销毁时调用。
     */
    public synchronized void release() {
        currentResId = 0;
        releasePlayer();
    }

    /**
     * @brief 释放底层播放器。
     * <p>
     * 先 {@code stop()} 再 {@code release()} 是标准顺序。{@code stop()} 可能因为
     * 播放器还没 prepare 完成而抛 {@link IllegalStateException}，这里吞掉异常
     * 继续 {@code release()}——无论处于哪个状态，释放都必须完成。
     * <p>
     * 释放后把字段置 {@code null}，防止重复释放。
     */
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
