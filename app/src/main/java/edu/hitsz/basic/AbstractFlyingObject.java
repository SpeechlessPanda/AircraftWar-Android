package edu.hitsz.basic;

import edu.hitsz.aircraft.AbstractAircraft;
import edu.hitsz.application.ImageManager;
import edu.hitsz.render.Sprite;

/**
 * @brief 所有可飞行物体的公共基类：位置、速度、图片、尺寸、存活标记。
 * <p>
 * 子类分三支：飞机（{@code AbstractAircraft}）、子弹（{@code BaseBullet}）、
 * 道具（{@code AbstractProp}）。三者都靠 {@link #forward()} 移动、靠
 * {@link #vanish()} 标记消失，但出界规则各不相同，因此这里只做纯位移，
 * 边界判断留给子类覆盖。
 *
 * @author hitsz
 */
public abstract class AbstractFlyingObject {

    /** @brief 图片中心点的 x 坐标（逻辑世界坐标）。 */
    protected int locationX;
    /** @brief 图片中心点的 y 坐标（逻辑世界坐标）。 */
    protected int locationY;

    /** @brief 每帧 x 方向位移，正数向右。 */
    protected int speedX;
    /** @brief 每帧 y 方向位移，正数向下。 */
    protected int speedY;

    /** @brief 对象对应的图片，{@code null} 表示尚未从 {@code ImageManager} 取过。 */
    protected Sprite image = null;

    /** @brief 图片像素宽度，-1 表示尚未查询。 */
    protected int width = -1;

    /** @brief 图片像素高度，-1 表示尚未查询。 */
    protected int height = -1;

    /**
     * @brief 存活标记。
     * <p>
     * 置为 {@code false} 后，对象不会立刻从列表里删除，而是等游戏引擎在本帧末尾的
     * 后处理里统一清理。这样遍历碰撞时不会因为中途删元素抛
     * {@code ConcurrentModificationException}。
     */
    protected boolean isValid = true;

    /** @brief 供反序列化或子类构造使用的空构造。 */
    public AbstractFlyingObject() {
    }

    /**
     * @brief 创建对象并写入初始位置与速度。
     *
     * @param locationX 中心点 x 坐标
     * @param locationY 中心点 y 坐标
     * @param speedX    每帧横向位移
     * @param speedY    每帧纵向位移
     */
    public AbstractFlyingObject(int locationX, int locationY, int speedX, int speedY) {
        this.locationX = locationX;
        this.locationY = locationY;
        this.speedX = speedX;
        this.speedY = speedY;
    }

    /**
     * @brief 按速度移动一步，只做位移，不判断边界。
     * <p>
     * 横向反弹只在飞机层做（{@code AbstractAircraft.forward()}）：子弹需要
     * “出界即消失”，道具本来就没有横向速度，放在基类会让这两类对象被错误反弹。
     */
    public void forward() {
        // 两个速度分量直接叠加到中心坐标上，位移量就是像素数。
        locationX += speedX;
        locationY += speedY;
    }

    /**
     * @brief 轴对齐包围盒碰撞检测，对方与我有交叠即算撞上。
     * <p>
     * 非飞机对象的纵向范围是 {@code [y - height/2, y + height/2]}；飞机对象的纵向
     * 范围被压成 {@code [y - height/4, y + height/4]}，因为机头机尾大片透明像素，
     * 按整张图判定会让“擦边”也变成撞击。
     * <p>
     * 代码没有先算区间再比较，而是把两个半宽（半高）相加后除以 2 得到
     * “中心距阈值”，再判断中心距是否小于阈值。{@code factor} 取 2 表示本方是
     * 飞机，{@code fFactor} 取 2 表示对方是飞机；两个因子分别作用在各自的半高上，
     * 所以一架飞机撞子弹时只有飞机一侧被压缩。
     *
     * @param flyingObject 对方对象，不能为 {@code null}
     * @return {@code true} 表示我方被对方覆盖，发生了撞击
     */
    public boolean crash(AbstractFlyingObject flyingObject) {
        // factor=2：本方是飞机时纵向半高只取 1/4；否则取 1/2。
        int factor = this instanceof AbstractAircraft ? 2 : 1; // 我方
        int fFactor = flyingObject instanceof AbstractAircraft ? 2 : 1; // 对方

        int x = flyingObject.getLocationX();
        int y = flyingObject.getLocationY();
        int fWidth = flyingObject.getWidth();
        int fHeight = flyingObject.getHeight();

        // 横向：中心距小于两个半宽之和即重叠。
        return x + (fWidth + this.getWidth()) / 2 > locationX
                && x - (fWidth + this.getWidth()) / 2 < locationX
                // 纵向：把两个对象的“有效半高”相加，再比较中心距。
                && y + (fHeight / fFactor + this.getHeight() / factor) / 2 > locationY
                && y - (fHeight / fFactor + this.getHeight() / factor) / 2 < locationY;
    }

    /**
     * @brief 返回中心点 x 坐标。
     * @return 逻辑世界中的 x 坐标。
     */
    public int getLocationX() {
        return locationX;
    }

    /**
     * @brief 返回中心点 y 坐标。
     * @return 逻辑世界中的 y 坐标。
     */
    public int getLocationY() {
        return locationY;
    }

    /**
     * @brief 直接设置中心位置。
     * <p>
     * 参数用 {@code double} 是为了让触摸换算结果可以不经调用方手动取整；
     * 这里统一转成 {@code int}，避免坐标出现半像素。
     *
     * @param locationX 目标 x 坐标
     * @param locationY 目标 y 坐标
     */
    public void setLocation(double locationX, double locationY) {
        this.locationX = (int) locationX;
        this.locationY = (int) locationY;
    }

    /**
     * @brief 返回纵向速度。
     * @return 每帧 y 方向位移。
     */
    public int getSpeedY() {
        return speedY;
    }

    /**
     * @brief 返回横向速度。
     * @return 每帧 x 方向位移。
     */
    public int getSpeedX() {
        return speedX;
    }

    /**
     * @brief 同时改写两个方向的速度。
     * @param speedX 新的横向速度
     * @param speedY 新的纵向速度
     */
    public void setSpeed(int speedX, int speedY) {
        this.speedX = speedX;
        this.speedY = speedY;
    }

    /**
     * @brief 速度是否正被临时效果锁住。
     * <p>
     * 基类没有这种状态，返回 {@code false}；子弹被冰冻后覆盖成 {@code true}，
     * 冰冻效果据此跳过重复减速。
     *
     * @return {@code true} 表示当前速度由效果托管，不应再叠加新的减速
     */
    public boolean isTemporarySpeedLocked() {
        return false;
    }

    /**
     * @brief 返回对象图片，首次访问时从 {@code ImageManager} 懒加载。
     * <p>
     * 懒加载避免在构造对象时集中查一次资源表：敌机是逐帧生成的，创建高峰在
     * 游戏循环里，而不是启动阶段。
     *
     * @return 对应图片；资源表里没有这个类时返回 {@code null}
     */
    public Sprite getImage() {
        if (image == null) {
            // 图片采用懒加载，避免在对象创建时重复查询资源表。
            image = ImageManager.get(this);
        }
        return image;
    }

    /**
     * @brief 返回图片宽度，首次访问时按图片尺寸缓存。
     * @return 像素宽度
     * @throws IllegalStateException 图片资源未注册时抛出，说明 {@code ImageManager.init} 没跑
     */
    public int getWidth() {
        if (width == -1) {
            // 若未设置，则查询图片宽度并设置。
            width = requireSprite().getWidth();
        }
        return width;
    }

    /**
     * @brief 返回图片高度，首次访问时按图片尺寸缓存。
     * @return 像素高度
     * @throws IllegalStateException 图片资源未注册时抛出
     */
    public int getHeight() {
        if (height == -1) {
            // 若未设置，则查询图片高度并设置。
            height = requireSprite().getHeight();
        }
        return height;
    }

    /**
     * @brief 取出图片，缺失时给出可定位的异常。
     *
     * @return 非空的图片对象
     * @throws IllegalStateException 资源表里查不到当前类
     */
    private Sprite requireSprite() {
        Sprite sprite = getImage();
        if (sprite == null) {
            throw new IllegalStateException(
                    "No sprite registered for " + getClass().getName() + "; ImageManager.init() must run first");
        }
        return sprite;
    }

    /**
     * @brief 标记对象消失，等游戏引擎在本帧末尾统一清理。
     * <p>
     * 只改标记不删列表元素，遍历过程中调用它是安全的。
     */
    public void vanish() {
        isValid = false;
    }

    /**
     * @brief 对象是否已失效。
     * @return {@code true} 表示已被击毁、出界或拾取，等待清理
     */
    public boolean notValid() {
        return !this.isValid;
    }

}
