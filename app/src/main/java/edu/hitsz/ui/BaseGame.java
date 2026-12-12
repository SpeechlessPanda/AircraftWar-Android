package edu.hitsz.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.util.Log;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

import edu.hitsz.aircraft.AbstractAircraft;
import edu.hitsz.aircraft.BossEnemy;
import edu.hitsz.application.Game;
import edu.hitsz.application.GameEvent;
import edu.hitsz.application.ImageManager;
import edu.hitsz.basic.AbstractFlyingObject;
import edu.hitsz.basic.World;
import edu.hitsz.battle.RivalPosition;
import edu.hitsz.battle.RivalTracker;
import edu.hitsz.music.MyMediaPlayer;
import edu.hitsz.music.MySoundPool;
import edu.hitsz.render.Sprite;

import java.util.List;

/**
 * @brief 游戏画面容器：{@link SurfaceView} + 独立绘制线程。
 * <p>
 * 为什么不用普通 View：普通 View 的绘制发生在主线程，一帧画得慢就会阻塞触摸
 * 与生命周期回调；SurfaceView 有独立的 Surface 和双缓冲，可以在子线程 lockCanvas
 * 绘制后再 unlockCanvasAndPost 提交，主线程只负责生命周期与页面切换。
 * <p>
 * 线程边界（指导书“子线程不能碰 UI”）：本类只在绘制线程里画 Canvas，
 * 不改任何控件；游戏结束等需要跳页的事件通过主线程 Handler 转发给 Activity。
 * <p>
 * MVC 角色（知识点5）：本类是 <b>View</b>。它<b>不直接推进 Model</b>——每帧只通过
 * {@link Host#onFrame()} 告诉 Controller“该走一帧了”，触摸也只把世界坐标交给
 * {@link Host#onTouchDown(int, int)} / {@link Host#onTouchMove(int, int)}。
 * 这样 View 与 Model 之间不存在直接调用，对应 PPT 四步流程的第①步
 * （接受用户操作）与第②步（交给 Controller）。
 * <p>
 * 它同时实现了三个接口，各自负责一段线程生命周期：
 * {@link SurfaceHolder.Callback} 接住 Surface 的创建、尺寸变化与销毁；
 * {@link Runnable} 是绘制循环本体；{@link View.OnTouchListener} 的等价物是
 * 重写的 {@link #onTouchEvent(MotionEvent)}。
 */
public class BaseGame extends SurfaceView implements SurfaceHolder.Callback, Runnable {

    /**
     * @brief View 与 Controller 之间的接缝。
     * <p>
     * 为什么需要它：PPT 明确指出 Android MVC 的缺点就是“View 与 Model 直接交互”。
     * 让 View 只认这个接口、不认 {@code Game}，两条直连（tick / moveHeroTo）
     * 就被剪断了。测试里换一个假的 Host 就能验证触摸换算，不必真的跑一局。
     */
    public interface Host {

        /** @brief 一帧的节拍到了。Controller 应在此调用 Model 的 tick()。 */
        void onFrame();

        /**
         * @brief 手指按下。
         * <p>
         * Controller 只应记录“手指与飞机的偏移”，<b>不要</b>直接移动飞机，
         * 否则轻点屏幕会让飞机瞬移过去。
         *
         * @param x 按下点的世界 x 坐标
         * @param y 按下点的世界 y 坐标
         */
        void onTouchDown(int x, int y);

        /**
         * @brief 手指拖动。
         *
         * @param x 拖动点的世界 x 坐标
         * @param y 拖动点的世界 y 坐标
         */
        void onTouchMove(int x, int y);

        /** @brief 手指抬起或事件被取消。 */
        void onTouchUp();
    }

    /** @brief 日志标签。 */
    private static final String TAG = "AircraftWar";

    /** @brief 一帧的目标间隔，取自引擎的固定步长。 */
    private static final long FRAME_INTERVAL_MILLIS = Game.FRAME_INTERVAL_MILLIS;

    /** @brief 血条宽度占机身宽度的比例。 */
    private static final float HEALTH_BAR_WIDTH_RATIO = 0.9f;
    /** @brief 普通血条高度（世界像素）。 */
    private static final float HEALTH_BAR_HEIGHT = 5f;
    /** @brief 血条与机身上缘的间距（世界像素）。 */
    private static final float HEALTH_BAR_GAP = 6f;
    /** @brief 贴顶时的最小 y：出生点在最上方，不设下限会被 clipRect 裁掉。 */
    private static final float HEALTH_BAR_MIN_TOP = 2f;
    /** @brief Boss 通栏条高度（世界像素）：比普通血条厚 5 倍，远看也能读出剩余血量。 */
    private static final float BOSS_BAR_HEIGHT = 30f;
    /** @brief 血条填充色：红。 */
    private static final int HEALTH_BAR_FILL_COLOR = 0xFFE24B4A;
    /** @brief 血条底盘色：40% 黑，保证亮背景上也看得清。 */
    private static final int HEALTH_BAR_BACK_COLOR = 0x66000000;

    /** @brief 对手英雄机虚影的透明度（0–255）：0.35，看得见但不会误认成自己。 */
    private static final int GHOST_HERO_ALPHA = 89;

    /** @brief Surface 持有者，用来锁画布与注册回调。 */
    private final SurfaceHolder holder;
    /** @brief 画位图用的画笔，开启双线性过滤让缩放后的图片不发糊。 */
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    /** @brief 画文字用的画笔。 */
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** @brief 位图绘制的源矩形，复用以避免每帧分配。 */
    private final Rect sourceRect = new Rect();
    /** @brief 位图绘制的目标矩形，复用以避免每帧分配。 */
    private final Rect targetRect = new Rect();
    /** @brief 血条绘制复用：每帧不分配新对象。 */
    private final RectF healthBarRect = new RectF();
    /** @brief 血条底盘画笔。 */
    private final Paint healthBarBackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** @brief 血条填充画笔。 */
    private final Paint healthBarFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** @brief 虚影画笔：单独一个，因为它需要逐次改 alpha，不能污染主画笔。 */
    private final Paint ghostPaint = new Paint(Paint.FILTER_BITMAP_FLAG);

    /**
     * @brief 对手英雄机的位置插值器。
     * <p>
     * 主线程写入最新坐标、绘制线程按当前时刻取插值结果，内部自带同步。
     */
    private final RivalTracker rivalTracker = new RivalTracker();

    /** @brief 绘制线程，{@code null} 表示没有在跑。 */
    private Thread drawThread;
    /** @brief 绘制标志位：surfaceDestroyed 置 false，run() 循环据此退出。 */
    private volatile boolean drawing;
    /** @brief 当前对局，由 Controller 通过 {@link #setGame} 注入。 */
    private volatile Game game;
    /** @brief Controller 接缝；为空时本页既不推进逻辑也不响应触摸（如页面已销毁）。 */
    private volatile Host host;

    /**
     * @brief 音效输出。
     * <p>
     * PPT 4.3.2 要求“在 BaseGame 中调用 MySoundPool 控制音效”，因此这两个对象
     * 由 View 持有；Model 只发 {@link GameEvent}，不碰音频 API。
     */
    private final MySoundPool soundPool;
    /** @brief 背景音乐输出，同上。 */
    private final MyMediaPlayer mediaPlayer;

    /** @brief 逻辑世界到屏幕的等比变换：缩放系数。 */
    private float scale = 1f;
    /** @brief 横向留边。 */
    private float offsetX;
    /** @brief 纵向留边。 */
    private float offsetY;

    /**
     * @brief 创建画面容器。
     * <p>
     * 构造里完成三件事：拿 SurfaceHolder 并注册生命周期回调、配置画笔、
     * 创建音频对象。音频在这里创建而不是每次开局创建，是因为一局可能反复暂停，
     * 频繁 new 会重复加载 BGM。
     *
     * @param context 宿主 Context
     */
    public BaseGame(Context context) {
        super(context);
        holder = getHolder();
        holder.addCallback(this);
        setFocusable(true);
        textPaint.setTypeface(Typeface.DEFAULT_BOLD);
        textPaint.setTextSize(22f);
        healthBarBackPaint.setColor(HEALTH_BAR_BACK_COLOR);
        healthBarFillPaint.setColor(HEALTH_BAR_FILL_COLOR);
        soundPool = new MySoundPool(context);
        mediaPlayer = new MyMediaPlayer(context);
    }

    /**
     * @brief 绑定或解绑当前对局。
     * <p>
     * 传入 {@code null} 表示页面要离开，停掉 BGM 避免音乐残留；传入对局则
     * 从普通 BGM 开始。Boss 曲的切换由 {@link #playEvents} 根据事件完成。
     *
     * @param game 当前对局，可以为 {@code null}
     */
    public void setGame(Game game) {
        this.game = game;
        // 开局播普通 BGM；页面退出（setGame(null)）时停掉，避免音乐残留。
        if (game == null) {
            mediaPlayer.stop();
        } else {
            mediaPlayer.playBgm();
        }
    }

    /**
     * @brief 设置静音，BGM 与音效同时生效。
     *
     * @param muted 是否静音
     */
    public void setMuted(boolean muted) {
        soundPool.setMuted(muted);
        mediaPlayer.setMuted(muted);
    }

    /**
     * @brief 释放音频原生资源，页面销毁时调用。
     */
    public void release() {
        soundPool.release();
        mediaPlayer.release();
    }

    /**
     * @brief 返回当前对局。
     * @return 当前对局，可能为 {@code null}
     */
    public Game getGame() {
        return game;
    }

    /**
     * @brief 绑定 Controller。
     * <p>
     * 必须在绘制线程启动前调用，否则前几帧不会推进逻辑。
     *
     * @param host Controller 实现，可以为 {@code null}
     */
    public void setHost(Host host) {
        this.host = host;
    }

    /**
     * @brief 更新对手英雄机位置（联机对战用）。
     * <p>
     * 只在联机模式下被调用，单机模式从不调用，因此单机绘制路径完全不变。
     * 传 {@code null} 表示清空虚影（退出对局、对手断线）。
     * <p>
     * 这里<b>不直接绘制</b>，只把坐标交给插值器：真正画的时候按当前时刻取样，
     * 连续两个包之间就能平滑过渡，而不是「跳一下停一下」。
     *
     * @param position 对手英雄机位置，可以为 {@code null}
     */
    public void setRivalPosition(RivalPosition position) {
        if (position == null) {
            rivalTracker.clear();
            return;
        }
        rivalTracker.update(position.x(), position.y(), SystemClock.uptimeMillis());
    }

    // ***********************
    // SurfaceHolder.Callback
    // ***********************

    /**
     * @brief Surface 创建完成，启动绘制线程。
     * <p>
     * 三种情况都会走到这里：首次进入、从后台返回、页面重建。因此不能假设
     * {@code drawThread} 一定是空的，旧线程由 {@link #stopDrawingThread()} 负责
     * 收尾，这里只负责新建并启动。
     * <p>
     * 先 {@code mediaPlayer.resume()} 再起线程：BGM 恢复与绘制顺序无关，
     * 但放在前面可以让第一帧出现时音乐已经在响。
     *
     * @param surfaceHolder Surface 持有者
     */
    @Override
    public void surfaceCreated(SurfaceHolder surfaceHolder) {
        Log.d(TAG, "surfaceCreated");
        // 从后台回来：按记录续播 BGM（静音时内部会拒绝）。
        mediaPlayer.resume();
        drawing = true;
        drawThread = new Thread(this, "aircraft-war-draw");
        drawThread.start();
    }

    /**
     * @brief Surface 尺寸变化，重新计算逻辑世界到屏幕的变换。
     * <p>
     * 缩放只按宽度算：横向视野在所有设备上严格一致，纵向由 {@code World.HEIGHT}
     * 兜底。世界被设计成正好填满屏幕，所以 {@code offsetY} 通常为 0；
     * 只有屏幕比例比 2:3 还宽（如平板）时才会居中留边。
     * <p>
     * 这段计算是 {@link #toWorldX(float)} 与 {@link #toWorldY(float)} 的逆运算，
     * 改一处必须同时改另一处，否则触摸会整体偏移。
     *
     * @param surfaceHolder Surface 持有者
     * @param format        像素格式
     * @param width         屏幕宽
     * @param height        屏幕高
     */
    @Override
    public void surfaceChanged(SurfaceHolder surfaceHolder, int format, int width, int height) {
        scale = (float) width / World.WIDTH;
        offsetX = (width - World.WIDTH * scale) / 2f;
        offsetY = (height - World.HEIGHT * scale) / 2f;
        Log.d(TAG, "surfaceChanged " + width + "x" + height
                + " world=" + World.WIDTH + "x" + World.HEIGHT
                + " scale=" + scale + " offsetY=" + offsetY);
    }

    /**
     * @brief Surface 销毁，停绘制线程并挂起 BGM。
     * <p>
     * 先挂起音乐再停线程，避免退到后台还在响。挂起会记住当前该播哪首，
     * 回来时继续播同一首（可能是 Boss 曲）。
     *
     * @param surfaceHolder Surface 持有者
     */
    @Override
    public void surfaceDestroyed(SurfaceHolder surfaceHolder) {
        Log.d(TAG, "surfaceDestroyed");
        // 先挂起 BGM（记住该播哪首），再停绘制线程，避免退到后台还在响。
        mediaPlayer.suspend();
        stopDrawingThread();
    }

    /**
     * @brief 停止绘制线程并等待它真正结束。
     * <p>
     * 只置标志位不等线程退出，会让 Activity 销毁后仍有线程持有 Surface，
     * 再进入时黑屏或闪退。
     * <p>
     * 等待用循环 {@code join(200)} 而不是一次 {@code join()}：前者给了线程
     * 有限时间收尾，也能在多次超时后继续等，不会因为一次超时就带着未结束的
     * 线程返回。等待期间自己被中断时先记下来，等目标线程结束后再把中断状态
     * 还原，避免吞掉调用方的中断信号。
     */
    public void stopDrawingThread() {
        drawing = false;
        Thread thread = drawThread;
        drawThread = null;
        if (thread != null) {
            thread.interrupt();
            boolean interrupted = false;
            while (thread.isAlive()) {
                try {
                    thread.join(200);
                } catch (InterruptedException e) {
                    // 自己被中断时记录一次，继续等待绘制线程收尾。
                    interrupted = true;
                }
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    // ***********************
    // 绘制线程：算 + 画
    // ***********************

    /**
     * @brief 绘制循环：取事件、推进一帧、锁画布绘制、按时休眠。
     * <p>
     * 节拍用“目标时间戳递增”而不是“睡固定时长”：每帧先算下一帧应该在什么时刻
     * 开始，再用当前时间减去它得到要睡多久。绘制本身耗时波动时，这种写法能自动
     * 补偿，长期帧率稳定。
     * <p>
     * 掉帧严重时 {@code sleep} 为负，此时不做“追赶式疯狂绘制”，而是把目标时间
     * 重置为当前时间，宁可少画几帧也不要连续满负荷跑。
     * <p>
     * {@code lockCanvas} 可能因为 Surface 已被系统回收而抛
     * {@link IllegalStateException}，这属于正常的生命周期收尾，直接跳出循环。
     */
    @Override
    public void run() {
        long nextFrame = System.currentTimeMillis();
        while (drawing) {
            // 先取本帧的 Model 引用：即使 Controller 随后把 game 置空，
            // 这一帧产生的事件（例如 GAME_OVER）仍然能被取到并播放。
            Game current = game;
            // 节拍交给 Controller，由它调 Model.tick()；View 不直接推进 Model。
            Host currentHost = host;
            if (currentHost != null) {
                currentHost.onFrame();
            }
            // PPT 4.3.2：BaseGame 在这里把 Model 的事件翻译成声音。
            if (current != null) {
                playEvents(current);
            }

            Canvas canvas = null;
            try {
                canvas = holder.lockCanvas();
                if (canvas != null) {
                    drawFrame(canvas, current);
                }
            } catch (IllegalStateException e) {
                // Surface 已被系统回收，正常退出循环，不当作崩溃。
                Log.w(TAG, "surface lost while drawing", e);
                break;
            } finally {
                if (canvas != null) {
                    holder.unlockCanvasAndPost(canvas);
                }
            }

            nextFrame += FRAME_INTERVAL_MILLIS;
            long sleep = nextFrame - System.currentTimeMillis();
            if (sleep > 0) {
                try {
                    Thread.sleep(sleep);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            } else {
                // 掉帧时重置节拍，避免追赶式疯狂绘制。
                nextFrame = System.currentTimeMillis();
            }
        }
        Log.d(TAG, "draw loop exited");
    }

    /**
     * @brief 把 Model 这一帧的事件翻译成声音。
     * <p>
     * 顺序很重要：必须在 {@code onFrame()} 返回后立刻调用，不能等到画完；
     * 否则 Game 结束切页时，绘制线程可能已经被停掉，{@code game_over} 就丢了。
     * <p>
     * 事件是枚举，用 {@code switch} 分派到具体音效。Boss 出场与击毁切的是 BGM，
     * 其余是音效。{@code default} 分支留空，将来新增事件不会因为漏处理而编译失败
     * 或崩溃——它只是暂时没有声音。
     *
     * @param current 当前对局
     */
    private void playEvents(Game current) {
        for (GameEvent event : current.drainEvents()) {
            switch (event) {
                case BULLET_HIT:
                    soundPool.playBulletHit();
                    break;
                case BOMB_EXPLOSION:
                    soundPool.playBombExplosion();
                    break;
                case GET_SUPPLY:
                    soundPool.playGetSupply();
                    break;
                case GAME_OVER:
                    soundPool.playGameOver();
                    break;
                case BOSS_APPEARED:
                    mediaPlayer.playBossBgm();
                    break;
                case BOSS_DEFEATED:
                    mediaPlayer.playBgm();
                    break;
                default:
                    break;
            }
        }
    }

    /**
     * @brief 绘制一帧完整画面。
     * <p>
     * 先铺黑底再套变换：黑底保证 letterbox 区域不是花屏；{@code translate}
     * 把原点移到留边处，{@code scale} 把逻辑坐标放大到屏幕比例。
     * <p>
     * {@code clipRect} 是关键一步：它把绘制限制在逻辑世界内。否则背景块、
     * 飞出屏幕的子弹都会被画到世界之外的黑边区域，黑边会随滚动周期性地
     * 被盖住或露出。
     * <p>
     * 绘制顺序决定遮挡关系：背景 → 敌弹 → 我方子弹 → 敌机 → 补给 → 英雄机 →
     * 分数与血量 → Boss 通栏条。Boss 血条最后画，保证不被机体或道具盖住。
     *
     * @param canvas  当前画布
     * @param current 当前对局，可能为 {@code null}
     */
    private void drawFrame(Canvas canvas, Game current) {
        canvas.drawColor(Color.BLACK);
        if (current == null) {
            return;
        }

        // letterbox 之外用黑色铺底，内侧按比例缩放绘制逻辑世界。
        canvas.save();
        canvas.translate(offsetX, offsetY);
        canvas.scale(scale, scale);
        // 这一步很关键：把绘制限制在逻辑世界内。否则背景块、飞出屏幕的子弹都会
        // 画到世界之外的黑边区域，导致黑边随滚动周期性地被盖住或露出。
        canvas.clipRect(0, 0, World.WIDTH, World.HEIGHT);

        drawBackground(canvas, current);
        drawObjects(canvas, current.getEnemyBullets());
        drawObjects(canvas, current.getHeroBullets());
        drawEnemyAircrafts(canvas, current.getEnemyAircrafts());
        // 虚影画在自己敌机之上、道具与英雄机之下：它是「背景信息」，不该挡住自己的操作目标。
        drawRivalHero(canvas);
        drawObjects(canvas, current.getProps());
        drawSprite(canvas, current.getHeroAircraft().getImage(),
                current.getHeroAircraft().getLocationX(), current.getHeroAircraft().getLocationY());
        drawScoreAndLife(canvas, current);
        // 通栏条最后画：保证不被机体、道具或英雄机盖住。
        drawBossHealthBar(canvas, current);

        // 与 save() 配对，恢复变换，避免影响下一帧。
        canvas.restore();
    }

    /**
     * @brief 绘制滚动背景。
     * <p>
     * 图块始终按原始的 512x768 绘制，绝不向 {@code World.HEIGHT} 拉伸：
     * 世界比图块高时（长屏手机）自动多铺一块，世界正好等于图块时只铺两块。
     * 这样任意屏幕比例下背景都不变形、接缝处也不跳。
     * <p>
     * 循环从 {@code offset - tileHeight} 开始，保证屏幕顶部那一条被裁掉的部分
     * 也有图可画；每次加一个图块高度，直到覆盖整个世界高度。
     *
     * @param canvas  当前画布
     * @param current 当前对局
     */
    private void drawBackground(Canvas canvas, Game current) {
        Bitmap bitmap = bitmapOf(current.getBackgroundImage());
        if (bitmap == null) {
            return;
        }
        int offset = current.getBackgroundOffset();
        int tileHeight = World.BACKGROUND_TILE_HEIGHT;
        for (int worldTop = offset - tileHeight; worldTop < World.HEIGHT; worldTop += tileHeight) {
            drawBackgroundTile(canvas, bitmap, worldTop);
        }
    }

    /**
     * @brief 把背景图缩放绘制到一个图块区域。
     * <p>
     * 源矩形传 {@code null} 表示使用整张图；目标矩形是世界坐标系里的一个
     * 512x768 区块。{@code paint} 开着双线性过滤，缩放后边缘不会出现锯齿。
     *
     * @param canvas   当前画布
     * @param bitmap   背景位图
     * @param worldTop 图块顶边的世界 y 坐标
     */
    private void drawBackgroundTile(Canvas canvas, Bitmap bitmap, int worldTop) {
        targetRect.set(0, worldTop, World.WIDTH, worldTop + World.BACKGROUND_TILE_HEIGHT);
        canvas.drawBitmap(bitmap, null, targetRect, paint);
    }

    /**
     * @brief 批量绘制一组飞行对象的图片。
     *
     * @param canvas  当前画布
     * @param objects 对象列表
     */
    private void drawObjects(Canvas canvas, List<? extends AbstractFlyingObject> objects) {
        for (AbstractFlyingObject object : objects) {
            drawSprite(canvas, object.getImage(), object.getLocationX(), object.getLocationY());
        }
    }

    /**
     * @brief 绘制敌机，每架敌机画完机身立刻画它自己的血条。
     * <p>
     * 顺序不能反：若等所有机身画完再统一画条，后画的敌机会盖住前面敌机的血条。
     * Boss 不在这里画条，它的血量统一显示在屏幕底部的通栏条上。
     *
     * @param canvas  当前画布
     * @param enemies 敌机列表
     */
    private void drawEnemyAircrafts(Canvas canvas, List<AbstractAircraft> enemies) {
        for (AbstractAircraft enemy : enemies) {
            drawSprite(canvas, enemy.getImage(), enemy.getLocationX(), enemy.getLocationY());
            if (!(enemy instanceof BossEnemy)) {
                drawHealthBar(canvas, enemy);
            }
        }
    }

    /**
     * @brief 画对手英雄机的虚影。
     * <p>
     * 只画英雄机，<b>不画对手的敌机</b>：敌机是各自世界里的本地对象，画到对方屏幕上
     * 既没有意义（打不到、不算分），又会和自己场上的敌机混淆。
     * <p>
     * 位置取自 {@link RivalTracker} 的插值结果，而不是直接用最近一次收到的坐标：
     * 网络采样是 25Hz，屏幕是 25Hz，两者相位不一致，直接画会一顿一顿。
     * 插值让两次采样之间变成匀速滑动。
     * <p>
     * 虚影不参与任何碰撞，也不进 {@code Game} 的对象列表。
     *
     * @param canvas 当前画布
     */
    private void drawRivalHero(Canvas canvas) {
        if (!rivalTracker.hasPosition()) {
            return;
        }
        long now = SystemClock.uptimeMillis();
        drawSpriteAlpha(canvas, ImageManager.HERO_IMAGE,
                Math.round(rivalTracker.x(now)), Math.round(rivalTracker.y(now)),
                GHOST_HERO_ALPHA);
    }

    /**
     * @brief 按透明度绘制一个精灵。
     * <p>
     * 与 {@link #drawSprite} 的唯一区别是画笔不同：这里用 {@code ghostPaint}
     * 并临时改 alpha，避免影响主画笔（主画笔被自己所有对象共用）。
     *
     * @param canvas  当前画布
     * @param sprite  精灵，可以为 {@code null}
     * @param centerX 中心点世界 x 坐标
     * @param centerY 中心点世界 y 坐标
     * @param alpha   透明度 0–255
     */
    private void drawSpriteAlpha(Canvas canvas, Sprite sprite, int centerX, int centerY, int alpha) {
        Bitmap bitmap = bitmapOf(sprite);
        if (bitmap == null) {
            return;
        }
        int halfWidth = sprite.getWidth() / 2;
        int halfHeight = sprite.getHeight() / 2;
        sourceRect.set(0, 0, bitmap.getWidth(), bitmap.getHeight());
        targetRect.set(centerX - halfWidth, centerY - halfHeight,
                centerX - halfWidth + sprite.getWidth(), centerY - halfHeight + sprite.getHeight());
        ghostPaint.setAlpha(alpha);
        canvas.drawBitmap(bitmap, sourceRect, targetRect, ghostPaint);
    }

    /**
     * @brief 画普通敌机的血条。
     * <p>
     * 满血不显示：只有掉过血才需要提示。血条位置在机身上方，贴顶时下压到
     * 世界内而不是翻到机身下方——位置保持一致，玩家不会觉得条忽上忽下。
     * <p>
     * 分两次画同一个矩形：先画整条底盘，再按血量比例画填充部分。圆角半径取
     * 高度的一半，得到胶囊形状。
     *
     * @param canvas 当前画布
     * @param enemy  目标敌机
     */
    private void drawHealthBar(Canvas canvas, AbstractAircraft enemy) {
        float ratio = enemy.getHpRatio();
        if (ratio >= 1f) {
            return;
        }
        float width = enemy.getWidth() * HEALTH_BAR_WIDTH_RATIO;
        float height = HEALTH_BAR_HEIGHT;
        float left = enemy.getLocationX() - width / 2f;
        // 敌机中心可以贴到世界左右边缘，血条要夹进来，避免半截被裁掉。
        left = Math.max(0f, Math.min(left, World.WIDTH - width));
        float top = enemy.getLocationY() - enemy.getHeight() / 2f - HEALTH_BAR_GAP - height;
        top = Math.max(top, HEALTH_BAR_MIN_TOP);

        float radius = height / 2f;
        healthBarRect.set(left, top, left + width, top + height);
        canvas.drawRoundRect(healthBarRect, radius, radius, healthBarBackPaint);
        // 填充部分宽度乘以血量比，右边界随之左移。
        healthBarRect.set(left, top, left + width * ratio, top + height);
        canvas.drawRoundRect(healthBarRect, radius, radius, healthBarFillPaint);
    }

    /**
     * @brief 画 Boss 通栏血条。
     * <p>
     * 贴世界底边、覆盖整个宽度，一出现就显示（含满血）：Boss 是整局重点，
     * 即使满血也需要让玩家知道它已经来了。
     * <p>
     * 找到第一只 Boss 就 {@code return}：同屏最多一只，不必继续遍历。
     *
     * @param canvas  当前画布
     * @param current 当前对局
     */
    private void drawBossHealthBar(Canvas canvas, Game current) {
        for (AbstractAircraft aircraft : current.getEnemyAircrafts()) {
            if (!(aircraft instanceof BossEnemy)) {
                continue;
            }
            float ratio = aircraft.getHpRatio();
            float top = World.HEIGHT - BOSS_BAR_HEIGHT;
            healthBarRect.set(0f, top, World.WIDTH, World.HEIGHT);
            canvas.drawRect(healthBarRect, healthBarBackPaint);
            healthBarRect.set(0f, top, World.WIDTH * ratio, World.HEIGHT);
            canvas.drawRect(healthBarRect, healthBarFillPaint);
            return;
        }
    }

    /**
     * @brief 按中心坐标绘制一个精灵。
     * <p>
     * 精灵只提供宽高，绘制尺寸以它为准而不是以位图原始尺寸为准：两者通常相同，
     * 但把“逻辑尺寸”与“像素尺寸”分开，将来换素材不必改碰撞代码。
     * <p>
     * 源矩形取整张位图，目标矩形以中心点反推左上角，这是中心坐标系与
     * Canvas 左上角坐标系之间的换算。
     *
     * @param canvas  当前画布
     * @param sprite  精灵，可以为 {@code null}
     * @param centerX 中心点世界 x 坐标
     * @param centerY 中心点世界 y 坐标
     */
    private void drawSprite(Canvas canvas, Sprite sprite, int centerX, int centerY) {
        Bitmap bitmap = bitmapOf(sprite);
        if (bitmap == null) {
            return;
        }
        int halfWidth = sprite.getWidth() / 2;
        int halfHeight = sprite.getHeight() / 2;
        sourceRect.set(0, 0, bitmap.getWidth(), bitmap.getHeight());
        targetRect.set(centerX - halfWidth, centerY - halfHeight,
                centerX - halfWidth + sprite.getWidth(), centerY - halfHeight + sprite.getHeight());
        canvas.drawBitmap(bitmap, sourceRect, targetRect, paint);
    }

    /**
     * @brief 在左上角画分数与生命值。
     * <p>
     * 用逻辑坐标（10, 25）与（10, 45）绘制，因此会随世界一起缩放，
     * 在不同分辨率上相对位置一致。
     *
     * @param canvas  当前画布
     * @param current 当前对局
     */
    private void drawScoreAndLife(Canvas canvas, Game current) {
        textPaint.setColor(Color.RED);
        textPaint.setTextSize(22f);
        canvas.drawText("SCORE: " + current.getScore(), 10, 25, textPaint);
        canvas.drawText("LIFE: " + current.getHeroAircraft().getHp(), 10, 45, textPaint);
    }

    /**
     * @brief 把 {@link Sprite} 转成 Android 位图，类型不符时返回 {@code null}。
     * <p>
     * {@code nativeImage()} 的返回类型是 {@code Object}，因为领域层不能依赖
     * Android。这里用 {@code instanceof} 做一次运行期检查：测试环境的精灵
     * 可能没有真实位图，直接强转会抛 {@link ClassCastException}。
     *
     * @param sprite 精灵，可以为 {@code null}
     * @return 位图；不可用时返回 {@code null}
     */
    private static Bitmap bitmapOf(Sprite sprite) {
        if (sprite == null || !(sprite.nativeImage() instanceof Bitmap)) {
            return null;
        }
        return (Bitmap) sprite.nativeImage();
    }

    // ***********************
    // 触屏输入：拖动即移动英雄机
    // ***********************

    /**
     * @brief 处理触摸事件，把屏幕坐标换算成世界坐标后交给 Controller。
     * <p>
     * 只处理按下、移动、抬起三种，其他事件交给父类。按下时只上报坐标，
     * 不移动飞机——移动发生在 Controller 记下偏移之后的 MOVE 事件里，
     * 这样轻点屏幕不会让飞机瞬移。
     * <p>
     * {@code getActionMasked()} 会去掉多点触控里附带的手指编号，只保留事件类型；
     * 直接用 {@code getAction()} 在双指操作时会得到意外值。
     *
     * @param event 触摸事件
     * @return {@code true} 表示事件已被消费
     */
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        Host currentHost = host;
        if (game == null || currentHost == null) {
            return false;
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                // 只上报按下，由 Controller 记录偏移；这里若直接移动，就会“点哪飞哪”。
                currentHost.onTouchDown(toWorldX(event.getX()), toWorldY(event.getY()));
                return true;
            case MotionEvent.ACTION_MOVE:
                currentHost.onTouchMove(toWorldX(event.getX()), toWorldY(event.getY()));
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                // 抬手后英雄机停在最后位置，不回到原点。
                currentHost.onTouchUp();
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    // ***********************
    // 坐标映射（触摸与单测共用）
    // ***********************

    /**
     * @brief 返回当前的渲染缩放系数。
     * @return 屏幕像素与逻辑像素之比
     */
    public float getRenderScale() {
        return scale;
    }

    /**
     * @brief 返回横向留边。
     * @return 屏幕像素
     */
    public float getRenderOffsetX() {
        return offsetX;
    }

    /**
     * @brief 返回纵向留边。
     * @return 屏幕像素
     */
    public float getRenderOffsetY() {
        return offsetY;
    }

    /**
     * @brief 把屏幕 x 坐标换算成世界 x 坐标。
     * <p>
     * 先减留边再除以缩放，是 {@code surfaceChanged} 里变换的逆运算。
     * {@code Math.round} 把浮点结果取整到最近像素，避免坐标出现小数。
     *
     * @param screenX 屏幕 x 坐标
     * @return 世界 x 坐标
     */
    public int toWorldX(float screenX) {
        return Math.round((screenX - offsetX) / scale);
    }

    /**
     * @brief 把屏幕 y 坐标换算成世界 y 坐标。
     *
     * @param screenY 屏幕 y 坐标
     * @return 世界 y 坐标
     */
    public int toWorldY(float screenY) {
        return Math.round((screenY - offsetY) / scale);
    }
}
