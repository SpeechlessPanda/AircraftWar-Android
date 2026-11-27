package edu.hitsz.prop;

import edu.hitsz.aircraft.HeroAircraft;

/**
 * 炸弹补给。音效不在这里播放：由 {@code Game} 在碰撞时发 {@code BOMB_EXPLOSION}
 * 事件，View 统一出声，避免 Model 直接依赖音频。
 */
public class BombSupply extends AbstractProp {

    private static final int DEFAULT_SPEED_X = 0;
    private static final int DEFAULT_SPEED_Y = 5;

    public static BombSupply createDefault(int locationX, int locationY) {
        return new BombSupply(locationX, locationY, DEFAULT_SPEED_X, DEFAULT_SPEED_Y);
    }

    public BombSupply(int locationX, int locationY, int speedX, int speedY) {
        super(locationX, locationY, speedX, speedY);
    }

    @Override
    public void active(HeroAircraft heroAircraft) {
        System.out.println("BombSupply active!");
    }
}
