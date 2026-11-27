package edu.hitsz.application;

/**
 * 按难度创建对应的 {@link Game} 子类。难度字符串不区分大小写，未知值回落到 normal。
 */
public final class GameFactory {

    private GameFactory() {
    }

    public static Game create(String difficulty) {
        return create(difficulty, null);
    }

    public static Game create(String difficulty, Game.GameOverListener listener) {
        return create(difficulty, null, listener);
    }

    /**
     * 带上玩家名创建对局。
     * <p>
     * 名字由界面层从偏好里读出后传进来——{@link Game} 不 import Android，
     * 不能自己去读 SharedPreferences。
     */
    public static Game create(String difficulty, String playerName, Game.GameOverListener listener) {
        return create(difficulty, playerName, listener, false);
    }

    /**
     * 完整版本：额外接收开发者模式开关。
     * <p>
     * 开关由界面层从偏好读出后传进来——{@link Game} 不 import Android，
     * 不能自己读 SharedPreferences。
     */
    public static Game create(String difficulty, String playerName, Game.GameOverListener listener,
            boolean developerMode) {
        Game game;
        if (difficulty == null) {
            game = new NormalGame(listener);
        } else {
            switch (difficulty.trim().toLowerCase()) {
                case "easy":
                    game = new EasyGame(listener);
                    break;
                case "hard":
                    game = new HardGame(listener);
                    break;
                case "normal":
                default:
                    game = new NormalGame(listener);
                    break;
            }
        }
        game.setPlayerName(playerName);
        if (developerMode) {
            game.enableDeveloperMode();
        }
        return game;
    }
}
