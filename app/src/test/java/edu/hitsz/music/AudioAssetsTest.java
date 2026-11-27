package edu.hitsz.music;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 音频资源必须真实存在，否则运行期只会得到一条日志、听不到声音。
 * <p>
 * 本测试只读文件系统，不加载 Android 类，因此能在 JVM 里跑。
 */
class AudioAssetsTest {

    private static final Path RAW_DIR = Paths.get("src/main/res/raw");

    @Test
    void effectAssetsExist() {
        assertExists("bullet_hit.wav", "bomb_explosion.wav", "get_supply.wav", "game_over.wav");
    }

    @Test
    void musicAssetsExist() {
        assertExists("bgm.wav", "bgm_boss.wav");
    }

    private static void assertExists(String... fileNames) {
        for (String fileName : fileNames) {
            assertTrue(Files.exists(RAW_DIR.resolve(fileName)),
                    "missing raw audio resource: " + fileName);
        }
    }
}
