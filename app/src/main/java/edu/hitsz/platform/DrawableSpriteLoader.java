package edu.hitsz.platform;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Log;

import edu.hitsz.R;
import edu.hitsz.application.ImageManager;
import edu.hitsz.render.Sprite;
import edu.hitsz.render.SpriteLoader;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/**
 * @brief 用 {@link BitmapFactory#decodeResource} 把 {@code res/drawable} 下的图片
 * 解码成精灵，是 {@link SpriteLoader} 的 Android 实现。
 * <p>
 * 逻辑名到资源 ID 的映射集中在这里，领域层因此不需要 import {@code R}。
 * <p>
 * <b>素材必须固定在 {@code res/drawable-nodpi}，并且这里设 {@code inScaled=false}：</b>
 * 这些图是按 512x768 逻辑世界设计的像素素材，只有在 nodpi 下解码才能得到与
 * 原始文件一致的位图尺寸（hero 100x83）。放进带密度的目录会被按屏幕密度放大到
 * 263x218，逻辑坐标写死的碰撞与摆位会整体错位。
 * <p>
 * 解码结果按逻辑名缓存：{@code ImageManager.init} 每个键只查一次，但缓存让
 * 重复初始化或额外查询不会重复解码。
 */
public class DrawableSpriteLoader implements SpriteLoader {

    /** @brief 日志标签。 */
    private static final String TAG = "AircraftWar";

    /** @brief 应用级 Context，用于取资源。 */
    private final Context context;
    /** @brief 逻辑名到资源 ID 的映射。 */
    private final Map<String, Integer> resourceIds = new HashMap<>();
    /** @brief 已解码精灵的缓存。 */
    private final Map<String, Sprite> cache = new HashMap<>();

    /**
     * @brief 创建加载器并登记全部资源 ID。
     * <p>
     * 只持有 application context，避免静态资源表把 Activity 钉在内存里。
     * 登记动作放在构造里而不是每次 {@code load} 里，查询时只需一次哈希查找。
     *
     * @param context 任意 Context
     */
    public DrawableSpriteLoader(Context context) {
        // 只持有 application context，避免静态资源表把 Activity 钉在内存里。
        this.context = context.getApplicationContext();
        resourceIds.put(ImageManager.KEY_BACKGROUND, R.drawable.bg);
        resourceIds.put(ImageManager.KEY_BACKGROUND_2, R.drawable.bg2);
        resourceIds.put(ImageManager.KEY_BACKGROUND_3, R.drawable.bg3);
        resourceIds.put(ImageManager.KEY_HERO, R.drawable.hero);
        resourceIds.put(ImageManager.KEY_MOB_ENEMY, R.drawable.mob);
        resourceIds.put(ImageManager.KEY_ELITE_ENEMY, R.drawable.elite);
        resourceIds.put(ImageManager.KEY_ELITE_PLUS_ENEMY, R.drawable.elite_plus);
        resourceIds.put(ImageManager.KEY_ELITE_PRO_ENEMY, R.drawable.elite_pro);
        resourceIds.put(ImageManager.KEY_BOSS_ENEMY, R.drawable.boss);
        resourceIds.put(ImageManager.KEY_HERO_BULLET, R.drawable.bullet_hero);
        resourceIds.put(ImageManager.KEY_ENEMY_BULLET, R.drawable.bullet_enemy);
        resourceIds.put(ImageManager.KEY_BLOOD_SUPPLY, R.drawable.prop_blood);
        resourceIds.put(ImageManager.KEY_FIRE_SUPPLY, R.drawable.prop_bullet);
        resourceIds.put(ImageManager.KEY_FIRE_PLUS_SUPPLY, R.drawable.prop_bullet_plus);
        resourceIds.put(ImageManager.KEY_BOMB_SUPPLY, R.drawable.prop_bomb);
        resourceIds.put(ImageManager.KEY_FREEZE_SUPPLY, R.drawable.prop_freeze);
    }

    /**
     * @brief 按逻辑名解码一张图。
     * <p>
     * 先查缓存，再查资源 ID。{@code BitmapFactory.Options} 里两个参数都有明确
     * 目的：{@code inScaled = false} 关闭按密度缩放，{@code ARGB_8888}
     * 保证带透明通道的素材不会丢透明度。
     * <p>
     * 解码返回 {@code null} 说明资源 ID 存在但文件有问题，这属于打包错误，
     * 转成 {@link IOException} 让 {@code ImageManager} 统一处理。
     *
     * @param key 逻辑资源名
     * @return 解码完成的精灵
     * @throws IOException 逻辑名未知或解码失败
     */
    @Override
    public Sprite load(String key) throws IOException {
        Sprite cached = cache.get(key);
        if (cached != null) {
            return cached;
        }
        Integer resourceId = resourceIds.get(key);
        if (resourceId == null) {
            throw new IOException("Unknown drawable key: " + key);
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        // inScaled=false 等价于"按像素 1:1 解码"，即使资源被误放到 density 目录也不会被缩放。
        options.inScaled = false;
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap bitmap = BitmapFactory.decodeResource(context.getResources(), resourceId, options);
        if (bitmap == null) {
            throw new IOException("Failed to decode drawable: " + key);
        }
        Log.d(TAG, "decoded " + key + " " + bitmap.getWidth() + "x" + bitmap.getHeight());
        Sprite sprite = new BitmapSprite(bitmap);
        cache.put(key, sprite);
        return sprite;
    }

    /**
     * @brief {@link Bitmap} 支撑的精灵实现。
     * <p>
     * 它是 {@code Sprite} 接口在 Android 侧的唯一实现，把位图包起来以满足
     * “领域层只认宽高与原生对象”的契约。
     */
    public static final class BitmapSprite implements Sprite {

        /** @brief 被包装的位图。 */
        private final Bitmap bitmap;

        /**
         * @brief 包装一张位图。
         *
         * @param bitmap 已解码的位图
         */
        BitmapSprite(Bitmap bitmap) {
            this.bitmap = bitmap;
        }

        /**
         * @brief 返回位图宽度。
         * @return 像素宽度
         */
        @Override
        public int getWidth() {
            return bitmap.getWidth();
        }

        /**
         * @brief 返回位图高度。
         * @return 像素高度
         */
        @Override
        public int getHeight() {
            return bitmap.getHeight();
        }

        /**
         * @brief 返回原生位图，绘制层会强转成 {@link Bitmap}。
         * @return 被包装的位图
         */
        @Override
        public Object nativeImage() {
            return bitmap;
        }
    }
}
