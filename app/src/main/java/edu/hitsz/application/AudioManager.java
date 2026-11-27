package edu.hitsz.application;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 音频门面，集中维护资源路径并把调用转发给当前安装的 {@link SoundPlayer}。
 * <p>
 * 上层（{@code Game}、{@code BombSupply}）只认这里的常量与门面方法，
 * 不直接接触 {@code SoundPool} / {@code MediaPlayer}，因此单元测试可以替换成静音实现。
 * <p>
 * 静音也在这里做，而不是在 {@code AndroidSoundPlayer} 里：那是平台实现，
 * 业务语义（"用户关掉了声音"）属于门面层，换平台时才不用重写一遍。
 * <p>
 * 门面另外记着哪些循环正在播（{@link #activeLoops}），这样静音期间被拦下的 BGM
 * 能在解除静音后原样接回来，而不是从头重播、也不会丢。
 */
public class AudioManager {

    public static final String BGM = "bgm";
    public static final String BOSS_BGM = "boss_bgm";
    public static final String BGM_PATH = "sounds/bgm.wav";
    public static final String BOSS_BGM_PATH = "sounds/bgm_boss.wav";
    public static final String BULLET_HIT_PATH = "sounds/bullet_hit.wav";
    public static final String BOMB_EXPLOSION_PATH = "sounds/bomb_explosion.wav";
    public static final String GET_SUPPLY_PATH = "sounds/get_supply.wav";
    public static final String GAME_OVER_PATH = "sounds/game_over.wav";

    private static final AudioManager INSTANCE = new AudioManager();

    /** 未安装实现前的空播放器，避免测试与预览因音频未就绪而崩溃。 */
    private static final SoundPlayer SILENT = new SoundPlayer() {
        @Override
        public void playEffect(String assetPath) {
        }

        @Override
        public void playLoop(String key, String assetPath) {
        }

        @Override
        public void stop(String key) {
        }

        @Override
        public void stopAllLoops() {
        }
    };

    private volatile SoundPlayer player = SILENT;

    /** 静音状态。写入来自主线程（HUD 点击），读取可能来自绘制线程。 */
    private volatile boolean muted;

    /** 当前应当处于播放中的循环（key → 逻辑路径）。静音时保留，解除后据此续播。 */
    private final Map<String, String> activeLoops = new ConcurrentHashMap<>();

    private AudioManager() {
    }

    public static AudioManager getInstance() {
        return INSTANCE;
    }

    /** 安装平台播放器。传入 null 表示恢复静音实现。 */
    public void install(SoundPlayer soundPlayer) {
        this.player = soundPlayer == null ? SILENT : soundPlayer;
    }

    public boolean isMuted() {
        return muted;
    }

    /**
     * 切换静音。静音时立刻停掉所有正在播的循环；解除时按记录续播。
     * 一次性音效不需要记录——它们本来就短，静音期间直接丢弃即可。
     */
    public void setMuted(boolean muted) {
        this.muted = muted;
        if (muted) {
            player.stopAllLoops();
            return;
        }
        for (Map.Entry<String, String> loop : activeLoops.entrySet()) {
            player.playLoop(loop.getKey(), loop.getValue());
        }
    }

    public void playEffect(String filePath) {
        if (muted) {
            return;
        }
        // 一次性音效互不覆盖，不需要纳入循环键管理。
        player.playEffect(filePath);
    }

    public void playLoop(String key, String filePath) {
        activeLoops.put(key, filePath);
        if (muted) {
            return;
        }
        player.playLoop(key, filePath);
    }

    public void stop(String key) {
        activeLoops.remove(key);
        player.stop(key);
    }

    public void stopAllLoops() {
        activeLoops.clear();
        player.stopAllLoops();
    }
}
