package edu.hitsz.basic;

/**
 * 逻辑世界尺寸。渲染层负责把它等比映射到真实屏幕，游戏逻辑始终在这套坐标系内
 * 运行，因此所有位置、速度、碰撞与出界判定都按逻辑坐标书写，与具体设备分辨率无关。
 * <p>
 * <b>为什么只让高度自适应：</b>宽度决定横向视野，也就是玩家能左右机动、能提前看到
 * 多少敌机的范围。宽度一旦随屏幕变化，不同设备上的难度就不一致了；而高度只影响
 * "敌机从顶部落到玩家面前要飞多久"，属于难度旋钮，可以随屏幕伸缩。因此宽度固定
 * 512，高度按屏幕宽高比算出，画面正好填满屏幕（见 {@link #fitToScreen}）。
 */
public final class World {

    /** 逻辑世界宽度，固定值。所有 x 坐标与横向判定都以它为基准。 */
    public static final int WIDTH = 512;

    /**
     * 背景图块的逻辑高度，必须与 {@code res/drawable-nodpi} 下背景图的像素高度一致
     * （512x768）。背景平铺与滚动周期都按这个值算，不能用 {@link #HEIGHT}，否则
     * 世界高度变化时背景循环会在接缝处跳变。
     */
    public static final int BACKGROUND_TILE_HEIGHT = 768;

    /**
     * 逻辑世界高度。默认 768（即 2:3，与背景图同比例），启动时由
     * {@link #fitToScreen} 按屏幕比例调整。<b>必须在创建 Game 之前完成调整</b>，
     * 因为英雄机初始位置、敌机出界判定都在 Game 构造时就用到这个值。
     */
    public static int HEIGHT = BACKGROUND_TILE_HEIGHT;

    private World() {
    }

    /**
     * 按屏幕宽高比设定世界高度，使画面在竖直方向上正好填满屏幕，不留黑边。
     * <p>
     * 计算方式：{@code HEIGHT = WIDTH * 屏高 / 屏宽}。以 1220x2712 的手机为例，
     * 得到 512x1138，纵向视野比原来扩大约 48%（敌机下落时间变长，游戏会变简单）。
     * <p>
     * 高度不会低于 {@link #BACKGROUND_TILE_HEIGHT}：屏幕比例比 2:3 更宽时（如平板），
     * 强行拉高世界会让视野变窄、难度上升，因此保底 768，多余的屏幕空间由渲染层
     * 居中留边处理。
     *
     * @param screenWidth  屏幕像素宽
     * @param screenHeight 屏幕像素高
     */
    public static void fitToScreen(int screenWidth, int screenHeight) {
        if (screenWidth <= 0 || screenHeight <= 0) {
            return;
        }
        int fitted = Math.round((float) WIDTH * screenHeight / screenWidth);
        HEIGHT = Math.max(BACKGROUND_TILE_HEIGHT, fitted);
    }

    /** 恢复默认尺寸。仅供单元测试与预览使用，避免测试之间互相污染。 */
    static void resetToDefault() {
        HEIGHT = BACKGROUND_TILE_HEIGHT;
    }
}
