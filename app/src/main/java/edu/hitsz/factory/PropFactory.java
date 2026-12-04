package edu.hitsz.factory;

import edu.hitsz.prop.AbstractProp;
import edu.hitsz.prop.BloodSupply;
import edu.hitsz.prop.BombSupply;
import edu.hitsz.prop.FirePlusSupply;
import edu.hitsz.prop.FireSupply;
import edu.hitsz.prop.FreezeSupply;

import java.util.concurrent.ThreadLocalRandom;

/**
 * @brief 补给生成器：把“掉落池”与“具体补给类”分开。
 * <p>
 * 三种敌机的掉落池不同：基础精英没有强化火力，强化精英与王牌精英的池内容
 * 相同，实际掉落概率由 {@code Game} 的 {@code supplyDropProbability()} 控制。
 * 池用 {@code PropType[]} 表示，先随机取下标再交给 {@link #createProp}，
 * 调整池内容不需要改随机逻辑。
 * <p>
 * 池保持数组而不是集合，是为了让同一类型可以重复出现：
 * 数组长度就是权重总和，重复一次等于把该类型的概率翻倍。
 */
public class PropFactory {

    /** @brief 可掉落的补给种类。 */
    public enum PropType {
        /** 回血。 */
        BLOOD,
        /** 基础火力，扇形。 */
        FIRE,
        /** 强化火力，环形。 */
        FIRE_PLUS,
        /** 炸弹，清屏并加分。 */
        BOMB,
        /** 冰冻，控场。 */
        FREEZE
    }

    /** @brief 基础精英的掉落池：没有强化火力。 */
    private static final PropType[] BASIC_ELITE_DROP_TYPES = {
            PropType.BLOOD,
            PropType.FIRE,
            PropType.BOMB,
            PropType.FREEZE
    };

    /** @brief 强化精英的掉落池：包含全部五种。 */
    private static final PropType[] ELITE_DROP_TYPES = {
            PropType.BLOOD,
            PropType.FIRE,
            PropType.FIRE_PLUS,
            PropType.BOMB,
            PropType.FREEZE
    };

    /** @brief 王牌精英与 Boss 的掉落池，与强化精英相同。 */
    private static final PropType[] ACE_DROP_TYPES = {
            PropType.BLOOD,
            PropType.FIRE,
            PropType.FIRE_PLUS,
            PropType.BOMB,
            PropType.FREEZE
    };

    /** @brief 工具类不允许实例化。 */
    private PropFactory() {
    }

    /**
     * @brief 按类型创建补给。
     * <p>
     * 用 {@code switch} 把枚举映射到具体类，新增补给时编译期会提醒这里的
     * 分支没有覆盖完整。
     *
     * @param propType  补给类型，不能为 {@code null}
     * @param locationX 生成点 x 坐标
     * @param locationY 生成点 y 坐标
     * @return 新建的补给对象
     * @throws IllegalArgumentException 类型不在枚举范围内时抛出
     */
    public static AbstractProp createProp(PropType propType, int locationX, int locationY) {
        switch (propType) {
            case BLOOD:
                return BloodSupply.createDefault(locationX, locationY);
            case FIRE:
                return FireSupply.createDefault(locationX, locationY);
            case FIRE_PLUS:
                return FirePlusSupply.createDefault(locationX, locationY);
            case BOMB:
                return BombSupply.createDefault(locationX, locationY);
            case FREEZE:
                return FreezeSupply.createDefault(locationX, locationY);
            default:
                throw new IllegalArgumentException("Unknown prop type: " + propType);
        }
    }

    /**
     * @brief 基础精英掉落：从四种补给里等概率取一个。
     *
     * @param locationX 掉落点 x 坐标
     * @param locationY 掉落点 y 坐标
     * @return 新建的补给
     */
    public static AbstractProp createRandomForBasicElite(int locationX, int locationY) {
        int index = ThreadLocalRandom.current().nextInt(BASIC_ELITE_DROP_TYPES.length);
        return createProp(BASIC_ELITE_DROP_TYPES[index], locationX, locationY);
    }

    /**
     * @brief 强化精英掉落：从五种补给里等概率取一个。
     *
     * @param locationX 掉落点 x 坐标
     * @param locationY 掉落点 y 坐标
     * @return 新建的补给
     */
    public static AbstractProp createRandomForElite(int locationX, int locationY) {
        int index = ThreadLocalRandom.current().nextInt(ELITE_DROP_TYPES.length);
        return createProp(ELITE_DROP_TYPES[index], locationX, locationY);
    }

    /**
     * @brief 王牌精英与 Boss 掉落：从完整掉落池里等概率取一个。
     *
     * @param locationX 掉落点 x 坐标
     * @param locationY 掉落点 y 坐标
     * @return 新建的补给
     */
    public static AbstractProp createRandomForAce(int locationX, int locationY) {
        // 王牌敌机和 Boss 使用更完整的掉落池。
        int index = ThreadLocalRandom.current().nextInt(ACE_DROP_TYPES.length);
        return createProp(ACE_DROP_TYPES[index], locationX, locationY);
    }

    /**
     * @brief 统计某个掉落池里指定类型的数量，供单元测试验证池内容。
     *
     * @param propType       要统计的类型
     * @param basicElitePool 为 {@code true} 时查看基础精英池
     * @param acePool        为 {@code true} 时查看王牌池，否则查看强化精英池
     * @return 该类型在池中出现的次数
     */
    static long countDropTypeForTest(PropType propType, boolean basicElitePool, boolean acePool) {
        PropType[] pool = dropPoolForTest(basicElitePool, acePool);
        long count = 0;
        for (PropType type : pool) {
            if (type == propType) {
                count++;
            }
        }
        return count;
    }

    /**
     * @brief 按测试参数选择掉落池。
     *
     * @param basicElitePool 优先选择基础精英池
     * @param acePool        否则在王牌池与强化精英池之间选择
     * @return 对应的掉落池数组
     */
    private static PropType[] dropPoolForTest(boolean basicElitePool, boolean acePool) {
        if (basicElitePool) {
            return BASIC_ELITE_DROP_TYPES;
        }
        return acePool ? ACE_DROP_TYPES : ELITE_DROP_TYPES;
    }

    /**
     * @brief 返回基础精英掉落池长度，供测试校验概率分母。
     * @return 数组长度
     */
    static int getBasicEliteDropPoolSizeForTest() {
        return BASIC_ELITE_DROP_TYPES.length;
    }

    /**
     * @brief 返回强化精英掉落池长度。
     * @return 数组长度
     */
    static int getEliteDropPoolSizeForTest() {
        return ELITE_DROP_TYPES.length;
    }

    /**
     * @brief 返回王牌掉落池长度。
     * @return 数组长度
     */
    static int getAceDropPoolSizeForTest() {
        return ACE_DROP_TYPES.length;
    }
}
