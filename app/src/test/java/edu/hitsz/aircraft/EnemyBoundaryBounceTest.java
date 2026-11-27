package edu.hitsz.aircraft;

import edu.hitsz.basic.World;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 横向边界反弹的契约：贴边时先夹回边界、再翻速度，不能越界后再弹回。
 * <p>
 * 回归背景：旧实现只翻速度、不夹位置，敌机在边缘会先冲出几像素再回来，
 * 视觉上表现为“贴着边缘抖动”。
 */
class EnemyBoundaryBounceTest {

    @Test
    void leftEdgeSnapsBackAndLeavesWithoutSticking() {
        MobEnemy enemy = new MobEnemy(1, 100, -3, 0, 30);

        enemy.forward();
        assertEquals(0, enemy.getLocationX(), "越界后应夹回 0");
        assertEquals(3, enemy.getSpeedX(), "方向应翻正");

        enemy.forward();
        assertEquals(3, enemy.getLocationX(), "下一帧应正常向右移动，而不是在 0 附近来回");
    }

    @Test
    void rightEdgeSnapsBackAndLeavesWithoutSticking() {
        MobEnemy enemy = new MobEnemy(World.WIDTH - 1, 100, 3, 0, 30);

        enemy.forward();
        assertEquals(World.WIDTH, enemy.getLocationX(), "越界后应夹回右边界");
        assertEquals(-3, enemy.getSpeedX(), "方向应翻负");

        enemy.forward();
        assertEquals(World.WIDTH - 3, enemy.getLocationX(), "下一帧应正常向左移动");
    }
}
