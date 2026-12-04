package edu.hitsz.render;

/**
 * @brief 位图资源的最小抽象，只有尺寸和一张平台位图。
 * <p>
 * 领域层（飞机、子弹、道具、游戏引擎）用 {@link #getWidth()} 和
 * {@link #getHeight()} 做碰撞与摆位，不关心像素格式，也不依赖
 * {@code android.graphics}。真正的绘制由 {@code ui.BaseGame} 通过
 * {@link #nativeImage()} 取到平台位图后完成。
 * <p>
 * 这条边界让 {@code application/Game} 能在 JVM 单测里直接跑：测试实现可以只解析
 * PNG/JPEG 文件头拿到宽高，返回 {@code null} 作为原生位图。
 */
public interface Sprite {

    /**
     * @brief 图片宽度，单位为逻辑世界像素。
     * @return 位图宽度。
     */
    int getWidth();

    /**
     * @brief 图片高度，单位为逻辑世界像素。
     * @return 位图高度。
     */
    int getHeight();

    /**
     * @brief 平台原生位图对象。
     * <p>
     * Android 上返回 {@code android.graphics.Bitmap}，测试里可以返回 {@code null}。
     * 调用方必须先判断类型再强转，不能假设它一定是位图。
     *
     * @return 原生位图；没有对应实现时返回 {@code null}。
     */
    Object nativeImage();
}
