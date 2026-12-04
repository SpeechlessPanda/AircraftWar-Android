package edu.hitsz.render;

import java.io.IOException;

/**
 * @brief 按逻辑名把图片解码成 {@link Sprite} 的接缝。
 * <p>
 * Android 侧由 {@code platform.DrawableSpriteLoader} 用
 * {@code BitmapFactory.decodeResource(context.getResources(), R.drawable.xxx)}
 * 实现；领域层只传 {@code "hero"}、{@code "bg"} 这类逻辑名，不接触 {@code R}。
 * 单元测试换一个只读文件头的实现，就能在没有 Android 运行时的环境里拿到尺寸。
 */
public interface SpriteLoader {

    /**
     * @brief 加载一张图片。
     *
     * @param key 逻辑资源名，取值见 {@code ImageManager} 的 {@code KEY_*} 常量。
     * @return 解码完成的精灵，宽高与原始文件一致。
     * @throws IOException 资源名不存在或解码失败时抛出，由调用方决定是否终止。
     */
    Sprite load(String key) throws IOException;
}
