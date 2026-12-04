package edu.hitsz.basic;

/**
 * @brief 逻辑世界尺寸，所有游戏对象共用的一套坐标系。
 * <p>
 * 渲染层负责把这个世界等比映射到真实屏幕，游戏逻辑始终在这套坐标系内运行，
 * 因此所有位置、速度、碰撞与出界判定都按逻辑坐标书写，与具体设备分辨率无关。
 * <p>
 * <b>为什么只让高度自适应：</b>宽度决定横向视野，也就是玩家能左右机动、能提前看到
 * 多少敌机的范围。宽度一旦随屏幕变化，不同设备上的难度就不一致了；而高度只影响
 * “敌机从顶部落到玩家面前要飞多久”，属于难度旋钮，可以随屏幕伸缩。因此宽度固定
 * 512，高度按屏幕宽高比算出，画面正好填满屏幕（见 {@link #fitToScreen}）。
 */
public final class World {

    /**
     * @brief 逻辑世界宽度，固定值。
     * <p>
     * 所有 x 坐标与横向判定都以它为基准；横向边界反弹、子弹左右出界、
     * 触摸坐标换算都读这个常量。
     */
    public static final int WIDTH = 512;

    /**
     * @brief 背景图块的逻辑高度，与背景图的像素高度一致（512x768）。
     * <p>
     * 背景平铺与滚动周期都按这个值算，不能用 {@link #HEIGHT}，否则世界高度变化时
     * 背景循环会在接缝处跳变。
     */
    public static final int BACKGROUND_TILE_HEIGHT = 768;

    /**
     * @brief 逻辑世界高度，默认 768（2:3，与背景图同比例）。
     * <p>
     * 启动时由 {@link #fitToScreen} 按屏幕比例调整。<b>必须在创建 {@code Game}
     * 之前完成调整</b>，因为英雄机初始位置、敌机出界判定在构造时就会读这个值。
     */
    public static int HEIGHT = BACKGROUND_TILE_HEIGHT;

    /** @brief 工具类不允许实例化。 */
    private World() {
    }

    /**
     * @brief 按屏幕宽高比设定世界高度，使画面在竖直方向正好填满屏幕。
     * <p>
     * 计算方式是 {@code HEIGHT = WIDTH * 屏高 / 屏宽}，用 {@link Math#round(float)}
     * 取整。以 1220x2712 的手机为例，得到 512x1138，纵向视野比 2:3 屏幕扩大约 48%，
     * 敌机从顶部落到玩家面前的时间变长，游戏会相应变简单。
     * <p>
     * 结果不低于 {@link #BACKGROUND_TILE_HEIGHT}：屏幕比例比 2:3 更宽时（如平板），
     * 强行拉高世界会让视野变窄、难度上升，因此保底 768，多余的屏幕空间交给渲染层
     * 居中留边。
     *
     * @param screenWidth  屏幕像素宽，必须为正数，否则直接返回不改动 {@link #HEIGHT}。
     * @param screenHeight 屏幕像素高，必须为正数。
     */
    public static void fitToScreen(int screenWidth, int screenHeight) {
        if (screenWidth <= 0 || screenHeight <= 0) {
            return;
        }
        int fitted = Math.round((float) WIDTH * screenHeight / screenWidth);
        HEIGHT = Math.max(BACKGROUND_TILE_HEIGHT, fitted);
    }

    /**
     * @brief 恢复默认尺寸 768，仅供单元测试与布局预览使用。
     * <p>
     * 测试之间共享同一个静态 {@link #HEIGHT}，调用它可以把上一个用例改过的值抹掉。
     */
    static void resetToDefault() {
        HEIGHT = BACKGROUND_TILE_HEIGHT;
    }
}
