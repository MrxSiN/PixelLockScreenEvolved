package my.github.MrxSiN.pixellockscreenevolved.host

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.ComposeShader
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager

import java.util.concurrent.atomic.AtomicBoolean

import my.github.MrxSiN.pixellockscreenevolved.core.Logger

/**
 * The lock screen photo in layers that move with the phone's tilt, each at its own depth ([DepthPlanes]):
 * the far background still, what the depth map finds near the subject a little, the subject most, and
 * where they move off, the background filled in behind them ([DepthScene.background]).
 *
 * SystemUI's still wallpaper draws the photo once, on its own surface. While the layers are away from rest
 * ([MotionParallax]) that surface is drawn again here, on a thread of its own, the photo and then each
 * layer over it, moved; back at rest it is drawn once more as SystemUI drew it, and left alone. No host
 * method is called or hooked for it: only the surface the engine draws on ([LockWallpaperFeed.surface]).
 * Should SystemUI draw at the same moment, the surface is already held and this frame is skipped; the
 * engine's own draw is only ever of the photo at rest, and the next tilt draws over it.
 *
 * Kept only while chosen ([DepthParallaxWallpaper]) with the tilt motion on: then the photo is held as a
 * hardware bitmap, at most a little larger than the screen.
 *
 * With [DepthHomeMotion] the layers move on the home screen too, with no clock to ask for the tilt: this
 * holds the motion ([MotionParallax.holdHome]) while [homeMotionWanted], and releases it the moment the
 * wallpaper is covered, the screen goes dark or the keyguard shows. A home screen with a photo of its own
 * has a second of these, made [forHome] on that photo's feed and layers ([HomeWallpaperDepth]): it holds
 * the motion the same way, but leaves the lock screen clock's cut-out ([drawing]) alone. Each draws only
 * while its engine is on show, so neither redraws a wallpaper hidden behind the other.
 * The layers are drawn on the engine's own surface in its own pixels, so the launcher's scroll and zoom,
 * which the window manager applies to that surface, move them with the photo; only the shift is scaled for
 * the zoom ([onFrame]).
 */
internal class ParallaxWallpaper(
    private val feed: LockWallpaperFeed,
    private val logger: Logger,
    private val forHome: Boolean = false,
) : LockWallpaperFeed.Listener {

    private val main = Handler(Looper.getMainLooper())
    private val render: Handler by lazy { Handler(HandlerThread(THREAD).apply { start() }.looper) }

    // On the render thread.
    private var photo: Bitmap? = null
    private var wide = false
    private var layers: DepthScene? = null
    private var cutouts: Cutouts? = null
    private var drawnAway = false
    private val frame = Rect()

    private val forget = Runnable {
        photo = null
        cutouts = null
    }

    // On the main thread.
    private var chosen = false
    private var watching = false
    private var context: Context? = null
    private var scene: DepthScene? = null
    private var homeChosen = false
    private var homeHeld = false
    private var homeListening = false
    private var retired = false

    /** Whether the layers can be drawn: chosen, with the subject found. */
    private var ready = false

    /** The latest shift for a layer of depth 1, in surface pixels, for the render thread to take. */
    @Volatile private var shiftX = 0f
    @Volatile private var shiftY = 0f
    private val posted = AtomicBoolean(false)

    init {
        MotionParallax.addFrameListener(::onFrame)
    }

    /** The photo's layers from the depth effect ([KeyguardDepthEffect.addSceneListener]); on the main thread. */
    fun onScene(layers: DepthScene?, context: Context) {
        if (retired) return
        this.context = context
        watch(context)
        scene = layers
        render.post {
            this.layers = layers
            cutouts = null
        }
        update()
    }

    override fun onEngineChanged() {
        // The home screen's own photo gave way to the lock screen's, shared again: nothing of it is kept.
        if (forHome && feed.currentEngine == null) render.post(forget)
        refreshHome()
    }

    /** The window manager zoomed or scrolled the wallpaper: a layer away from rest is placed again for the new zoom once it stands. */
    override fun onPlacementChanged() {
        if (ready) MotionParallax.onWallpaperMoved()
    }

    override fun onPhoto(photo: Bitmap, surface: WallpaperPlacement.Size, key: String, context: Context) {
        if (!chosen) return
        take(photo, context)
    }

    /**
     * Lets the photo, the layers and the tilt go, for the code replacing this one on a hot reload; any thread.
     * Left running, each replaced load kept reading the sensor and redrawing the same wallpaper beside the new
     * one until SystemUI restarted.
     */
    fun retire() {
        main.post {
            retired = true
            chosen = false
            homeChosen = false
            scene = null
            MotionParallax.retire()
            update()
            render.post {
                forget.run()
                layers = null
            }
        }
    }

    /** Keeps a copy of [source], the engine's, which it may let go once this returns. */
    private fun take(source: Bitmap, context: Context) {
        val screen = context.resources.displayMetrics
        val most = maxOf(screen.widthPixels, screen.heightPixels) * MOST_OVER_SCREEN
        val scale = minOf(1f, most / maxOf(source.width, source.height))
        val sized = if (scale < 1f) Bitmap.createScaledBitmap(source, (source.width * scale).toInt(), (source.height * scale).toInt(), true) else source
        val kept = sized.copy(Bitmap.Config.HARDWARE, false)
        if (sized !== source) sized.recycle()
        if (kept == null) return logger.warn("The lock screen photo could not be kept for its layers")
        val gamut = source.colorSpace?.isSrgb == false && context.display?.isWideColorGamut == true
        render.post {
            photo = kept
            wide = gamut
            cutouts = null
        }
    }

    private fun watch(context: Context) {
        if (watching) return
        watching = true
        val resolver = context.contentResolver
        val follow = follow@{
            if (retired) return@follow
            val now = DepthParallaxWallpaper.isOn(resolver) && DepthMotionSetting.isOn(resolver) &&
                (!forHome || DepthHomeMotion.isOn(resolver))
            if (now != chosen) {
                chosen = now
                if (now) readPhoto(context) else render.post(forget)
                update()
            }
            val home = DepthHomeMotion.isOn(resolver)
            if (home != homeChosen) {
                homeChosen = home
                refreshHome()
            }
        }
        DepthParallaxWallpaper.observe(resolver, follow)
        DepthMotionSetting.observe(resolver, follow)
        DepthHomeMotion.observe(resolver, follow)
    }

    private val homeEvent = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = refreshHome()
    }

    /**
     * Holds the motion for the home screen, or releases it, from where the wallpaper stands now; on the main
     * thread, on every event that can change it: the setting, the engine shown or hidden, the screen on or off
     * and the keyguard gone. Animations turned off are found by [MotionParallax] on its next frame. A keyguard
     * that shows with the screen on is not followed: it shows the same photo, whose layers move there anyway.
     * Any failure releases the motion: the wallpaper is then as SystemUI drew it.
     */
    private fun refreshHome() {
        val context = context ?: return
        try {
            val interested = homeChosen && chosen
            listenForHome(context, interested)
            val want = interested && homeMotionWanted(
                ready = ready,
                sharedWithHome = feed.sharedWithHome,
                visible = feed.engineVisible(),
                interactive = context.getSystemService(PowerManager::class.java)?.isInteractive == true,
                keyguardLocked = context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false,
            )
            if (want || homeHeld) homeHeld = MotionParallax.holdHome(this, context, want)
        } catch (error: RuntimeException) {
            logger.warn("The wallpaper's layers cannot follow the tilt on the home screen", error)
            homeChosen = false
            homeHeld = false
            MotionParallax.holdHome(this, context, false)
            listenForHome(context, false)
        }
    }

    private fun listenForHome(context: Context, on: Boolean) {
        if (on == homeListening) return
        homeListening = on
        val app = context.applicationContext ?: context
        if (on) {
            val filter = IntentFilter(Intent.ACTION_SCREEN_ON).apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            app.registerReceiver(homeEvent, filter, null, main, Context.RECEIVER_NOT_EXPORTED)
        } else {
            app.unregisterReceiver(homeEvent)
        }
    }

    /** Reads the photo SystemUI draws now, as when the layers are chosen after it was drawn; off the main thread. */
    private fun readPhoto(context: Context) {
        render.post {
            runCatching {
                feed.photo()?.let { take(it, context) }
            }.onFailure { logger.warn("The lock screen photo could not be read for its layers", it) }
        }
    }

    private fun update() {
        val now = chosen && scene?.background != null
        if (ready != now) {
            ready = now
            feed.followsTouches = now
            if (!forHome) drawing = now
            if (!now) post(0f, 0f)
        }
        refreshHome()
    }

    /** A frame of the tilt; on the main thread. */
    private fun onFrame() {
        if (!ready) return
        // Its wallpaper hidden, behind the other screen's: put back at rest once, then left alone.
        if (!feed.engineVisible()) return post(0f, 0f)
        val surface = scene?.front ?: return
        val metrics = context?.resources?.displayMetrics ?: return
        val placed = feed.place(screenSize(metrics.widthPixels, metrics.heightPixels), surfaceSize(surface.width, surface.height))
        // Screen pixels to the surface's: the window manager scales the surface to the screen, and zooms it.
        val toSurface = surface.width / (placed.width * placed.scale)
        val density = metrics.density
        post(MotionParallax.shiftX(1f, density) * toSurface, MotionParallax.shiftY(1f, density) * toSurface)
    }

    // The sizes handed to the placement each frame, kept while they stand: no two objects made per frame.
    private var screen = WallpaperPlacement.Size(0, 0)
    private var surface = WallpaperPlacement.Size(0, 0)

    private fun screenSize(width: Int, height: Int): WallpaperPlacement.Size =
        screen.takeIf { it.width == width && it.height == height } ?: WallpaperPlacement.Size(width, height).also { screen = it }

    private fun surfaceSize(width: Int, height: Int): WallpaperPlacement.Size =
        surface.takeIf { it.width == width && it.height == height } ?: WallpaperPlacement.Size(width, height).also { surface = it }

    private fun post(x: Float, y: Float) {
        shiftX = x
        shiftY = y
        if (posted.compareAndSet(false, true)) render.post(draw)
    }

    private val draw = Runnable {
        posted.set(false)
        val x = shiftX
        val y = shiftY
        val away = x != 0f || y != 0f
        // At rest, once it is as SystemUI drew it, the surface is left alone.
        if (!away && !drawnAway) return@Runnable
        runCatching { if (drawFrame(x, y)) drawnAway = away }
            .onFailure { logger.warn("The lock screen photo could not be drawn in layers", it) }
    }

    /** Draws the photo, its layers moved by [x] and [y] times their depth; false where the surface could not be had. */
    private fun drawFrame(x: Float, y: Float): Boolean {
        val picture = photo ?: return false
        val holder = feed.surface() ?: return false
        val surface = holder.surface ?: return false
        if (!surface.isValid) return false
        frame.set(holder.surfaceFrame)
        if (frame.isEmpty) return false
        val canvas = try {
            (if (wide) WIDE_CANVAS?.invoke(surface) as Canvas? else null) ?: surface.lockHardwareCanvas()
        } catch (_: IllegalStateException) {
            // SystemUI is drawing the photo itself just now.
            return false
        } catch (_: IllegalArgumentException) {
            return false
        } catch (error: java.lang.reflect.InvocationTargetException) {
            if (error.cause is IllegalStateException) return false
            throw error
        }
        try {
            canvas.drawBitmap(picture, null, frame, PHOTO)
            if (x != 0f || y != 0f) cutoutsOf(picture)?.draw(canvas, x, y)
        } finally {
            surface.unlockCanvasAndPost(canvas)
        }
        return true
    }

    /** The layers cut from [picture], over a surface of [frame]; kept until the photo, its layers or the surface change. */
    private fun cutoutsOf(picture: Bitmap): Cutouts? {
        val scene = layers ?: return null
        cutouts?.let { if (it.isFor(frame)) return it }
        return Cutouts(picture, scene, frame).also { cutouts = it }
    }

    /**
     * The photo's layers ready to draw, each in one pass over its own bounds: the picture and its matte are read
     * together by one shader ([Cutout]). Drawn as a surface-sized layer each, cut by its matte afterwards, they
     * filled the GPU three times over on every frame and took it from the launcher's and SystemUI's.
     */
    private class Cutouts(picture: Bitmap, scene: DepthScene, frame: Rect) {
        private val width = frame.width()
        private val height = frame.height()
        private val background = scene.background?.let { plate -> scene.holes?.let { cutoutOf(plate, it) } }
        private val near = scene.near?.let { cutoutOf(picture, it) }
        private val front = cutoutOf(picture, scene.front)

        private fun cutoutOf(picture: Bitmap, matte: Bitmap): Cutout? = opaqueBounds(matte)?.let { Cutout(picture, matte, it, width, height) }

        fun isFor(frame: Rect): Boolean = frame.width() == width && frame.height() == height

        /** Over the photo at rest: the background where the layers stood, then each moved by [x] and [y] times its depth. */
        fun draw(canvas: Canvas, x: Float, y: Float) {
            background?.draw(canvas, 0f, 0f)
            near?.draw(canvas, x * DepthPlanes.NEAR, y * DepthPlanes.NEAR)
            front?.draw(canvas, x * DepthPlanes.SUBJECT, y * DepthPlanes.SUBJECT)
        }
    }

    /** [picture] where [matte] says, both spread over [width] by [height], drawn only within [opaque], the matte's bounds. */
    private class Cutout(picture: Bitmap, matte: Bitmap, opaque: WallpaperPlacement.Crop, width: Int, height: Int) {
        private val paint = Paint().apply {
            shader = ComposeShader(spread(picture, width, height), spread(matte, width, height), PorterDuff.Mode.DST_IN)
        }
        private val bounds = run {
            val sx = width.toFloat() / matte.width
            val sy = height.toFloat() / matte.height
            // A pixel of the matte's more each way: its edge is smoothed as it is spread.
            RectF((opaque.left - 1) * sx, (opaque.top - 1) * sy, (opaque.right + 1) * sx, (opaque.bottom + 1) * sy)
        }

        fun draw(canvas: Canvas, dx: Float, dy: Float) {
            canvas.translate(dx, dy)
            canvas.drawRect(bounds, paint)
            canvas.translate(-dx, -dy)
        }

        private fun spread(bitmap: Bitmap, width: Int, height: Int) = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            filterMode = BitmapShader.FILTER_MODE_LINEAR
            setLocalMatrix(Matrix().apply { setScale(width.toFloat() / bitmap.width, height.toFloat() / bitmap.height) })
        }
    }

    companion object {
        /** Whether the lock screen photo's layers are moved with the tilt, so the clock's cut-out of them is moved too ([DepthLayer]). */
        @Volatile var drawing = false
            private set

        private const val THREAD = "PixelLockScreenEvolved.parallax"

        /**
         * `Surface.lockHardwareWideColorGamutCanvas`, hidden from apps, which SystemUI's wallpaper draws a wide
         * gamut photo with; null where the platform has none, and the photo is drawn in sRGB.
         */
        private val WIDE_CANVAS by lazy(LazyThreadSafetyMode.PUBLICATION) {
            runCatching { android.view.Surface::class.java.getMethod("lockHardwareWideColorGamutCanvas") }.getOrNull()
        }

        /** The most the photo is kept at, against the screen's long side: enough for the window manager's zoom. */
        private const val MOST_OVER_SCREEN = 1.25f

        private val PHOTO = Paint(Paint.FILTER_BITMAP_FLAG)

        /** Where [matte] is not clear, or null where it is clear all over. */
        private fun opaqueBounds(matte: Bitmap): WallpaperPlacement.Crop? {
            val row = IntArray(matte.width)
            return opaqueBounds(matte.width, matte.height) { y ->
                row.also { matte.getPixels(it, 0, matte.width, 0, y, matte.width, 1) }
            }
        }
    }
}

/** The least rectangle holding every pixel with any alpha of a picture of [width] by [height], read a [row] at a time; null for none. */
internal fun opaqueBounds(width: Int, height: Int, row: (Int) -> IntArray): WallpaperPlacement.Crop? {
    var left = width
    var top = height
    var right = 0
    var bottom = 0
    for (y in 0 until height) {
        val pixels = row(y)
        var first = 0
        while (first < width && pixels[first] ushr ALPHA_SHIFT == 0) first++
        if (first == width) continue
        var last = width - 1
        while (pixels[last] ushr ALPHA_SHIFT == 0) last--
        left = minOf(left, first)
        right = maxOf(right, last + 1)
        top = minOf(top, y)
        bottom = y + 1
    }
    return if (bottom == 0) null else WallpaperPlacement.Crop(left, top, right, bottom)
}

/** Where a colour's alpha is. */
private const val ALPHA_SHIFT = 24

/**
 * Whether the photo's layers should move with the tilt on the home screen now: the layers are ready, the
 * home screen shows the lock screen's photo ([sharedWithHome]), the wallpaper is on show ([visible]) with
 * the screen on and the keyguard gone. The setting is checked by the caller.
 */
internal fun homeMotionWanted(ready: Boolean, sharedWithHome: Boolean, visible: Boolean, interactive: Boolean, keyguardLocked: Boolean): Boolean =
    ready && sharedWithHome && visible && interactive && !keyguardLocked
