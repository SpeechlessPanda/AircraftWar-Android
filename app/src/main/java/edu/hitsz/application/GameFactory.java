package edu.hitsz.application;

/**
 * @brief 按难度创建对应的 {@link Game} 子类，并把玩家名与开发者模式注入进去。
 * <p>
 * 难度字符串不区分大小写，未知值回落到 normal。三个重载逐层加参数，
 * 最终都汇到四个参数的版本，调用方可以只传自己关心的部分。
 * <p>
 * 这个类同时承担了“把平台数据翻译成领域参数”的职责：玩家名和开发者开关
 * 都由界面层从 SharedPreferences 读出后传进来，{@link Game} 本身不 import
 * Android，因此能在 JVM 里跑单测。
 */
public final class GameFactory {

    /** @brief 工具类不允许实例化。 */
    private GameFactory() {
    }

    /**
     * @brief 只按难度创建对局，没有结束回调。
     *
     * @param difficulty 难度字符串，可为 {@code null}
     * @return 对应对局
     */
    public static Game create(String difficulty) {
        return create(difficulty, null);
    }

    /**
     * @brief 按难度创建对局并接上结束回调。
     *
     * @param difficulty 难度字符串
     * @param listener   结束回调，可为 {@code null}
     * @return 对应对局
     */
    public static Game create(String difficulty, Game.GameOverListener listener) {
        return create(difficulty, null, listener);
    }

    /**
     * @brief 带上玩家名创建对局。
     *
     * @param difficulty 难度字符串
     * @param playerName 玩家名，{@code null} 或空白时由 {@code Game} 回落到默认名
     * @param listener   结束回调，可为 {@code null}
     * @return 对应对局
     */
    public static Game create(String difficulty, String playerName, Game.GameOverListener listener) {
        return create(difficulty, playerName, listener, false);
    }

    /**
     * @brief 完整版本：额外接收开发者模式开关。
     * <p>
     * 先按难度分支创建具体子类，再统一注入玩家名，最后按开关启用开发者模式。
     * 注入放在创建之后，是因为 {@code setPlayerName} 与 {@code enableDeveloperMode}
     * 都是实例方法，且必须在 {@code start()} 之前调用才能影响第一帧。
     *
     * @param difficulty    难度字符串，{@code null} 按 normal 处理
     * @param playerName    玩家名
     * @param listener      结束回调，可为 {@code null}
     * @param developerMode 是否启用开发者模式
     * @return 对应对局
     */
    public static Game create(String difficulty, String playerName, Game.GameOverListener listener,
            boolean developerMode) {
        Game game;
        if (difficulty == null) {
            game = new NormalGame(listener);
        } else {
            // trim + toLowerCase 让 " Easy " 这类输入也能落到正确分支。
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
