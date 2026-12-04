package edu.hitsz.application;

import edu.hitsz.aircraft.BossEnemy;
import edu.hitsz.aircraft.EliteEnemy;
import edu.hitsz.aircraft.ElitePlusEnemy;
import edu.hitsz.aircraft.EliteProEnemy;
import edu.hitsz.aircraft.HeroAircraft;
import edu.hitsz.aircraft.MobEnemy;
import edu.hitsz.bullet.EnemyBullet;
import edu.hitsz.bullet.HeroBullet;
import edu.hitsz.prop.BloodSupply;
import edu.hitsz.prop.BombSupply;
import edu.hitsz.prop.FirePlusSupply;
import edu.hitsz.prop.FireSupply;
import edu.hitsz.prop.FreezeSupply;
import edu.hitsz.render.Sprite;
import edu.hitsz.render.SpriteLoader;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.Map;

/**
 * @brief 图片资源的注册表：启动时解码一次，之后按类名或逻辑名查询。
 * <p>
 * 解码方式由调用方注入的 {@link SpriteLoader} 决定（应用里是
 * {@code platform.DrawableSpriteLoader}，单元测试里是直接读文件头取尺寸的实现），
 * 因此本类不依赖 {@code android.graphics}，也能在 JVM 单测里初始化。
 * <p>
 * 飞行对象通过 {@code AbstractFlyingObject.getImage()} 懒加载，最终落到
 * {@link #get(Object)}：按运行期类名查表。反过来，界面层拿背景图时走
 * {@link #getBackgroundImageForDifficulty(String)}，因为背景不属于任何对象。
 *
 * @author hitsz
 */
public final class ImageManager {

    /** @brief 简单难度背景的逻辑名。 */
    public static final String KEY_BACKGROUND = "bg";
    /** @brief 普通难度背景的逻辑名。 */
    public static final String KEY_BACKGROUND_2 = "bg2";
    /** @brief 困难难度背景的逻辑名。 */
    public static final String KEY_BACKGROUND_3 = "bg3";
    /** @brief 英雄机的逻辑名。 */
    public static final String KEY_HERO = "hero";
    /** @brief 普通敌机的逻辑名。 */
    public static final String KEY_MOB_ENEMY = "mob";
    /** @brief 基础精英的逻辑名。 */
    public static final String KEY_ELITE_ENEMY = "elite";
    /** @brief 强化精英的逻辑名。 */
    public static final String KEY_ELITE_PLUS_ENEMY = "elite_plus";
    /** @brief 王牌精英的逻辑名。 */
    public static final String KEY_ELITE_PRO_ENEMY = "elite_pro";
    /** @brief Boss 的逻辑名。 */
    public static final String KEY_BOSS_ENEMY = "boss";
    /** @brief 英雄机子弹的逻辑名。 */
    public static final String KEY_HERO_BULLET = "bullet_hero";
    /** @brief 敌机子弹的逻辑名。 */
    public static final String KEY_ENEMY_BULLET = "bullet_enemy";
    /** @brief 回血补给的逻辑名。 */
    public static final String KEY_BLOOD_SUPPLY = "prop_blood";
    /** @brief 基础火力补给的逻辑名。 */
    public static final String KEY_FIRE_SUPPLY = "prop_bullet";
    /** @brief 强化火力补给的逻辑名。 */
    public static final String KEY_FIRE_PLUS_SUPPLY = "prop_bullet_plus";
    /** @brief 炸弹补给的逻辑名。 */
    public static final String KEY_BOMB_SUPPLY = "prop_bomb";
    /** @brief 冰冻补给的逻辑名。 */
    public static final String KEY_FREEZE_SUPPLY = "prop_freeze";

    /**
     * @brief 类名到图片的映射。
     * <p>
     * 键是完整类名，所以每个具体敌机、子弹、补给都要单独注册；查询时用
     * {@code getClass().getName()} 取运行期类型，子类不会误用父类的图片。
     */
    private static final Map<String, Sprite> CLASSNAME_IMAGE_MAP = new HashMap<>();

    /** @brief 简单难度背景。 */
    public static Sprite BACKGROUND_IMAGE;
    /** @brief 普通难度背景。 */
    public static Sprite BACKGROUND_IMAGE_2;
    /** @brief 困难难度背景。 */
    public static Sprite BACKGROUND_IMAGE_3;
    /** @brief 英雄机图片。 */
    public static Sprite HERO_IMAGE;
    /** @brief 英雄机子弹图片。 */
    public static Sprite HERO_BULLET_IMAGE;
    /** @brief 敌机子弹图片。 */
    public static Sprite ENEMY_BULLET_IMAGE;
    /** @brief 普通敌机图片。 */
    public static Sprite MOB_ENEMY_IMAGE;
    /** @brief 基础精英图片。 */
    public static Sprite ELITE_ENEMY_IMAGE;
    /** @brief 强化精英图片。 */
    public static Sprite ELITE_PLUS_ENEMY_IMAGE;
    /** @brief 王牌精英图片。 */
    public static Sprite ELITE_PRO_ENEMY_IMAGE;
    /** @brief Boss 图片。 */
    public static Sprite BOSS_ENEMY_IMAGE;
    /** @brief 回血补给图片。 */
    public static Sprite BLOOD_SUPPLY_IMAGE;
    /** @brief 基础火力补给图片。 */
    public static Sprite FIRE_SUPPLY_IMAGE;
    /** @brief 强化火力补给图片。 */
    public static Sprite FIRE_PLUS_SUPPLY_IMAGE;
    /** @brief 炸弹补给图片。 */
    public static Sprite BOMB_SUPPLY_IMAGE;
    /** @brief 冰冻补给图片。 */
    public static Sprite FREEZE_SUPPLY_IMAGE;

    /** @brief 资源表是否已经建好，{@code volatile} 让其它线程能看到变化。 */
    private static volatile boolean initialized;

    /** @brief 工具类不允许实例化。 */
    private ImageManager() {
    }

    /**
     * @brief 注册全部图片，必须在使用任何飞行对象之前调用一次。
     * <p>
     * 用 {@code synchronized} 加 {@code initialized} 双重保护：Activity 重建
     * 会再次调用，单测里每个测试类也可能各调一次，重复执行必须是空操作，
     * 否则会重复解码 16 张图。
     * <p>
     * 16 张图按固定顺序解码，全部成功后才建立类名映射并置 {@code initialized}。
     * 中间任何一张失败都会抛异常，不会留下一张“看起来初始化过”的半成品表。
     *
     * @param loader 解码实现，Android 用 {@code DrawableSpriteLoader}
     * @throws IllegalArgumentException {@code loader} 为 {@code null}
     * @throws UncheckedIOException 任一图片解码失败，属于部署错误，直接中断
     */
    public static synchronized void init(SpriteLoader loader) {
        if (initialized) {
            return;
        }
        if (loader == null) {
            throw new IllegalArgumentException("loader cannot be null");
        }
        try {
            BACKGROUND_IMAGE = loader.load(KEY_BACKGROUND);
            BACKGROUND_IMAGE_2 = loader.load(KEY_BACKGROUND_2);
            BACKGROUND_IMAGE_3 = loader.load(KEY_BACKGROUND_3);

            HERO_IMAGE = loader.load(KEY_HERO);
            MOB_ENEMY_IMAGE = loader.load(KEY_MOB_ENEMY);
            ELITE_ENEMY_IMAGE = loader.load(KEY_ELITE_ENEMY);
            ELITE_PLUS_ENEMY_IMAGE = loader.load(KEY_ELITE_PLUS_ENEMY);
            ELITE_PRO_ENEMY_IMAGE = loader.load(KEY_ELITE_PRO_ENEMY);
            BOSS_ENEMY_IMAGE = loader.load(KEY_BOSS_ENEMY);
            HERO_BULLET_IMAGE = loader.load(KEY_HERO_BULLET);
            ENEMY_BULLET_IMAGE = loader.load(KEY_ENEMY_BULLET);
            BLOOD_SUPPLY_IMAGE = loader.load(KEY_BLOOD_SUPPLY);
            FIRE_SUPPLY_IMAGE = loader.load(KEY_FIRE_SUPPLY);
            FIRE_PLUS_SUPPLY_IMAGE = loader.load(KEY_FIRE_PLUS_SUPPLY);
            BOMB_SUPPLY_IMAGE = loader.load(KEY_BOMB_SUPPLY);
            FREEZE_SUPPLY_IMAGE = loader.load(KEY_FREEZE_SUPPLY);
        } catch (IOException e) {
            // 资源缺失属于部署错误，必须立刻暴露，不能带着半张资源表继续跑。
            throw new UncheckedIOException("Failed to load image resources", e);
        }

        CLASSNAME_IMAGE_MAP.put(HeroAircraft.class.getName(), HERO_IMAGE);
        CLASSNAME_IMAGE_MAP.put(MobEnemy.class.getName(), MOB_ENEMY_IMAGE);
        CLASSNAME_IMAGE_MAP.put(EliteEnemy.class.getName(), ELITE_ENEMY_IMAGE);
        CLASSNAME_IMAGE_MAP.put(ElitePlusEnemy.class.getName(), ELITE_PLUS_ENEMY_IMAGE);
        CLASSNAME_IMAGE_MAP.put(EliteProEnemy.class.getName(), ELITE_PRO_ENEMY_IMAGE);
        CLASSNAME_IMAGE_MAP.put(BossEnemy.class.getName(), BOSS_ENEMY_IMAGE);
        CLASSNAME_IMAGE_MAP.put(HeroBullet.class.getName(), HERO_BULLET_IMAGE);
        CLASSNAME_IMAGE_MAP.put(EnemyBullet.class.getName(), ENEMY_BULLET_IMAGE);
        CLASSNAME_IMAGE_MAP.put(BloodSupply.class.getName(), BLOOD_SUPPLY_IMAGE);
        CLASSNAME_IMAGE_MAP.put(FireSupply.class.getName(), FIRE_SUPPLY_IMAGE);
        CLASSNAME_IMAGE_MAP.put(FirePlusSupply.class.getName(), FIRE_PLUS_SUPPLY_IMAGE);
        CLASSNAME_IMAGE_MAP.put(BombSupply.class.getName(), BOMB_SUPPLY_IMAGE);
        CLASSNAME_IMAGE_MAP.put(FreezeSupply.class.getName(), FREEZE_SUPPLY_IMAGE);

        initialized = true;
    }

    /**
     * @brief 资源表是否已经初始化。
     * @return {@code true} 表示可以安全创建飞行对象
     */
    public static boolean isInitialized() {
        return initialized;
    }

    /**
     * @brief 按类名查图片。
     * <p>
     * 键是 {@code getClass().getName()} 的完整包名，因此子类必须自己注册，
     * 不会自动继承父类的图片。
     *
     * @param className 完整类名
     * @return 对应图片；未注册时返回 {@code null}
     */
    public static Sprite get(String className) {
        return CLASSNAME_IMAGE_MAP.get(className);
    }

    /**
     * @brief 按对象查图片，使用运行期类型。
     *
     * @param obj 任意飞行对象，可以为 {@code null}
     * @return 对应图片；{@code null} 对象或未注册类型返回 {@code null}
     */
    public static Sprite get(Object obj) {
        if (obj == null) {
            return null;
        }
        return get(obj.getClass().getName());
    }

    /**
     * @brief 按难度取背景图。
     * <p>
     * 三档难度各用一张背景：easy 用 bg，normal 用 bg2，hard 用 bg3。
     * 未知或空难度回落到 normal 的 bg2，与 {@code Game} 的默认难度保持一致。
     *
     * @param difficulty 难度字符串，可以为 {@code null}
     * @return 背景图
     */
    public static Sprite getBackgroundImageForDifficulty(String difficulty) {
        if (difficulty == null) {
            return BACKGROUND_IMAGE_2;
        }
        // 难度与背景图保持一一对应，便于界面层只传入难度字符串。
        switch (difficulty.trim().toLowerCase()) {
            case "easy":
                return BACKGROUND_IMAGE;
            case "hard":
                return BACKGROUND_IMAGE_3;
            case "normal":
            default:
                return BACKGROUND_IMAGE_2;
        }
    }

}
