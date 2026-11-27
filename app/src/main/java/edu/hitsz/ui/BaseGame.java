package edu.hitsz.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.Log;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

import edu.hitsz.aircraft.AbstractAircraft;
import edu.hitsz.aircraft.BossEnemy;
import edu.hitsz.application.Game;
import edu.hitsz.application.GameEvent;
import edu.hitsz.basic.AbstractFlyingObject;
import edu.hitsz.basic.World;
import edu.hitsz.music.MyMediaPlayer;
import edu.hitsz.music.MySoundPool;
import edu.hitsz.render.Sprite;

import java.util.List;

/**
 * 游戏画面容器：{@link SurfaceView} + 独立绘制线程。
 * <p>
 * 为什么不用普通 View：普通 View 的绘制发生在主线程，一帧画得慢就会阻塞触摸
 * 与生命周期回调；SurfaceView 有独立的 Surface 和双缓冲，可以在子线程 lockCanvas
 * 绘制后再 unlockCanvasAndPost 提交，主线程只负责生命周期与页面切换。
 * <p>
 * 线程边界（指导书"子线程不能碰 UI"）：本类只在绘制线程里画 Canvas，不改任何控件；
 * 游戏结束等需要跳页的事件通过主线程 Handler 转发给 Activity。
 * <p>
 * MVC 角色（知识点5）：本类是 <b>View</b>。它<b>不直接推进 Model</b>——每帧只通过
 * {@link Host#onFrame()} 告诉 Controller"该走一帧了"，触摸也只把世界坐标交给
 * {@link Host#onTouchDown(int, int)} / {@link Host#onTouchMove(int, int)}。
 * 这样 View 与 Model 之间不存在直接调用，
 * 对应 PPT 四步流程的第①步（接受用户操作）与第②步（交给 Controller）。
 */
public class BaseGame extends SurfaceView implements SurfaceHolder.Callback, Runnable {

    /**
     * View 与 Controller 之间的接缝。
     * <p>
     * 为什么需要它：PPT 明确指出 Android MVC 的缺点就是"View 与 Model 直接交互"。
     * 让 View 只认这个接口、不认 {@code Game}，两条直连（tick / moveHeroTo）就被剪断了。
     */
    public interface Host {

        /** 一帧的节拍到了。Controller 应在此调用 Model 的 tick()。 */
        void onFrame();

        /**
         * 手指按下。Controller 只应记录“手指与飞机的偏移”，<b>不要</b>直接移动飞机，
         * 否则轻点屏幕会让飞机瞬移过去。
         */
        void onTouchDown(int x, int y);

        /** 手指拖动。Controller 按按下时记录的偏移换算出目标位置再移动。 */
        void onTouchMove(int x, int y);

        /** 手指抬起或事件被取消。 */
        void onTouchUp();
    }

    private static final String TAG = "AircraftWar";

    /** 一帧的目标间隔，取自引擎的固定步长。 */
    private static final long FRAME_INTERVAL_MILLIS = Game.FRAME_INTERVAL_MILLIS;

    /** 血条宽度占机身宽度的比例。 */
    private static final float HEALTH_BAR_WIDTH_RATIO = 0.9f;
    /** 普通血条高度（世界像素）。 */
    private static final float HEALTH_BAR_HEIGHT = 5f;
    /** 血条与机身上缘的间距（世界像素）。 */
    private static final float HEALTH_BAR_GAP = 6f;
    /** 贴顶时的最小 y：出生点在最上方，不放这一手会被 clipRect 裁掉。 */
    private static final float HEALTH_BAR_MIN_TOP = 2f;
    /** Boss 通栏条高度（世界像素）：比普通血条厚 5 倍，远看也能读出剩余血量。 */
    private static final float BOSS_BAR_HEIGHT = 30f;
    /** 血条填充色：红。 */
    private static final int HEALTH_BAR_FILL_COLOR = 0xFFE24B4A;
    /** 血条底盘色：40% 黑，保证亮背景上也看得清。 */
    private static final int HEALTH_BAR_BACK_COLOR = 0x66000000;

    private final SurfaceHolder holder;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect sourceRect = new Rect();
    private final Rect targetRect = new Rect();
    /** 血条绘制复用：每帧不分配新对象。 */
    private final RectF healthBarRect = new RectF();
    private final Paint healthBarBackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint healthBarFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private Thread drawThread;
    /** 绘制标志位：surfaceDestroyed 置 false，run() 循环据此退出。 */
    private volatile boolean drawing;
    private volatile Game game;
    /** Controller 接缝；为空时本页既不推进逻辑也不响应触摸（如页面已销毁）。 */
    private volatile Host host;

    /**
     * 音频输出。PPT 4.3.2 要求「在 BaseGame 中调用 MySoundPool 控制音效」，
     * 因此这两个对象由 View 持有；Model 只发 {@link GameEvent}，不碰音频 API。
     */
    private final MySoundPool soundPool;
    private final MyMediaPlayer mediaPlayer;

    /** 逻辑世界到屏幕的等比变换。 */
    private float scale = 1f;
    private float offsetX;
    private float offsetY;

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

    public void setGame(Game game) {
        this.game = game;
        // 开局播普通 BGM；页面退出（setGame(null)）时停掉，避免音乐残留。
        if (game == null) {
            mediaPlayer.stop();
        } else {
            mediaPlayer.playBgm();
        }
    }

    /** 静音开关：BGM 与音效同时生效。 */
    public void setMuted(boolean muted) {
        soundPool.setMuted(muted);
        mediaPlayer.setMuted(muted);
    }

    /** 释放音频原生资源，页面销毁时调用。 */
    public void release() {
        soundPool.release();
        mediaPlayer.release();
    }

    public Game getGame() {
        return game;
    }

    /**
     * 绑定 Controller。必须在绘制线程启动前调用，否则前几帧不会推进逻辑。
     */
    public void setHost(Host host) {
        this.host = host;
    }

    // ***********************
    // SurfaceHolder.Callback
    // ***********************

    @Override
    public void surfaceCreated(SurfaceHolder surfaceHolder) {
        Log.d(TAG, "surfaceCreated");
        // 从后台回来：按记录续播 BGM（静音时内部会拒绝）。
        mediaPlayer.resume();
        drawing = true;
        drawThread = new Thread(this, "aircraft-war-draw");
        drawThread.start();
    }

    @Override
    public void surfaceChanged(SurfaceHolder surfaceHolder, int format, int width, int height) {
        // 缩放只按宽度算：横向视野在所有设备上严格一致，纵向由 World.HEIGHT 兜底，
        // 世界被设计成正好填满屏幕，所以 offsetY 通常为 0；只有屏幕比例比 2:3 还宽
        // （如平板）时才会居中留边。
        scale = (float) width / World.WIDTH;
        offsetX = (width - World.WIDTH * scale) / 2f;
        offsetY = (height - World.HEIGHT * scale) / 2f;
        Log.d(TAG, "surfaceChanged " + width + "x" + height
                + " world=" + World.WIDTH + "x" + World.HEIGHT
                + " scale=" + scale + " offsetY=" + offsetY);
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder surfaceHolder) {
        Log.d(TAG, "surfaceDestroyed");
        // 先挂起 BGM（记住该播哪首），再停绘制线程，避免退到后台还在响。
        mediaPlayer.suspend();
        stopDrawingThread();
    }

    /**
     * 停止绘制线程并等待它真正结束。
     * <p>
     * 只置标志位不等线程退出，会让 Activity 销毁后仍有线程持有 Surface，
     * 再进入时黑屏或闪退。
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
     * 把 Model 这一帧的事件翻译成声音。
     * <p>
     * 顺序很重要：必须在 {@code onFrame()} 返回后立刻调用，不能等到画完；
     * 否则 Game 结束切页时，绘制线程可能已经被停掉，{@code game_over} 就丢了。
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
        drawObjects(canvas, current.getProps());
        drawSprite(canvas, current.getHeroAircraft().getImage(),
                current.getHeroAircraft().getLocationX(), current.getHeroAircraft().getLocationY());
        drawScoreAndLife(canvas, current);
        // 通栏条最后画：保证不被机体、道具或英雄机盖住。
        drawBossHealthBar(canvas, current);

        canvas.restore();
    }

    private void drawBackground(Canvas canvas, Game current) {
        Bitmap bitmap = bitmapOf(current.getBackgroundImage());
        if (bitmap == null) {
            return;
        }
        // 图块始终按原始的 512x768 绘制，绝不向 World.HEIGHT 拉伸：
        // 世界比图块高时（长屏手机）自动多铺一块，世界正好等于图块时只铺两块。
        // 这样任意屏幕比例下背景都不变形、接缝处也不跳。
        int offset = current.getBackgroundOffset();
        int tileHeight = World.BACKGROUND_TILE_HEIGHT;
        for (int worldTop = offset - tileHeight; worldTop < World.HEIGHT; worldTop += tileHeight) {
            drawBackgroundTile(canvas, bitmap, worldTop);
        }
    }

    private void drawBackgroundTile(Canvas canvas, Bitmap bitmap, int worldTop) {
        targetRect.set(0, worldTop, World.WIDTH, worldTop + World.BACKGROUND_TILE_HEIGHT);
        canvas.drawBitmap(bitmap, null, targetRect, paint);
    }

    private void drawObjects(Canvas canvas, List<? extends AbstractFlyingObject> objects) {
        for (AbstractFlyingObject object : objects) {
            drawSprite(canvas, object.getImage(), object.getLocationX(), object.getLocationY());
        }
    }

    /**
     * 敌机：先画机身，紧跟着画它自己的血条。
     * <p>
     * 顺序不能反：若等所有机身画完再统一画条，后画的敌机会盖住前面敌机的血条。
     * Boss 不在这里画条，它的血量统一显示在屏幕底部的通栏条上。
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
     * 普通敌机血条：红色细长胶囊，位于机身上方，满血不显示。
     * <p>
     * 出生点贴近屏幕顶部时机身上方没有空间，这里把条下压到世界内（可能压在机沿上），
     * 而不是翻到机身下方——位置保持一致，玩家不会觉得条忽上忽下。
     * 血条是从 {@code hp / maxHp} 每帧算出来的，敌机消失后自然不再绘制，
     * 不需要额外的清理逻辑。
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
        healthBarRect.set(left, top, left + width * ratio, top + height);
        canvas.drawRoundRect(healthBarRect, radius, radius, healthBarFillPaint);
    }

    /**
     * Boss 通栏血条：贴世界底边、覆盖整个宽度，Boss 一出现就显示（含满血）。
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

    private void drawScoreAndLife(Canvas canvas, Game current) {
        textPaint.setColor(Color.RED);
        textPaint.setTextSize(22f);
        canvas.drawText("SCORE: " + current.getScore(), 10, 25, textPaint);
        canvas.drawText("LIFE: " + current.getHeroAircraft().getHp(), 10, 45, textPaint);
    }

    private static Bitmap bitmapOf(Sprite sprite) {
        if (sprite == null || !(sprite.nativeImage() instanceof Bitmap)) {
            return null;
        }
        return (Bitmap) sprite.nativeImage();
    }

    // ***********************
    // 触屏输入：拖动即移动英雄机
    // ***********************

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

    public float getRenderScale() {
        return scale;
    }

    public float getRenderOffsetX() {
        return offsetX;
    }

    public float getRenderOffsetY() {
        return offsetY;
    }

    public int toWorldX(float screenX) {
        return Math.round((screenX - offsetX) / scale);
    }

    public int toWorldY(float screenY) {
        return Math.round((screenY - offsetY) / scale);
    }
}
