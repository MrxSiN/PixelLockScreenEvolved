package my.github.MrxSiN.pixellockscreenevolved.host

import android.annotation.SuppressLint
import android.app.WallpaperManager
import android.content.Context
import android.graphics.Point
import android.graphics.Rect
import android.view.MotionEvent
import android.view.SurfaceHolder

import java.lang.reflect.Method

import my.github.MrxSiN.pixellockscreenevolved.core.Invoke

/**
 * SystemUI's still-image wallpaper, which draws the lock screen photo in
 * SystemUI's own process. The photo fills a surface as big as the photo; the
 * window manager scales it so the photo's crop for the screen fills the
 * screen, and slides it within that crop by the wallpaper's scroll.
 * HOOK_NOTES.md records the shapes.
 */
@SuppressLint("BlockedPrivateApi") // This Xposed adapter intentionally reflects SystemUI's platform-owned wallpaper engine.
internal class LockWallpaperApi(classLoader: ClassLoader) {

    val engineType: Class<*> = Class.forName("com.android.systemui.wallpapers.ImageWallpaper\$CanvasEngine", false, classLoader)

    /** Draws a loaded photo, stretched over the whole wallpaper surface; its one argument is the photo. */
    val drawPhoto: Method = engineType.getDeclaredMethod("drawFrameOnCanvas", android.graphics.Bitmap::class.java)

    /**
     * Tells the engine how far the wallpaper is scrolled; its first two
     * arguments are that scroll, from 0 to 1 across and down the wallpaper.
     */
    val offsetsChanged: Method = engineType.getDeclaredMethod(
        "onOffsetsChanged",
        Float::class.javaPrimitiveType, Float::class.javaPrimitiveType, Float::class.javaPrimitiveType, Float::class.javaPrimitiveType,
        Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
    )

    /** Tells an engine the wallpaper's zoom, from 0 zoomed in to 1 zoomed out; its one argument is the zoom. */
    val zoomChanged: Method = Class.forName("android.service.wallpaper.WallpaperService\$Engine")
        .getDeclaredMethod("onZoomChanged", Float::class.javaPrimitiveType)

    /** Tells an engine it is shown or hidden: the wallpaper's window is on screen, behind the lock screen or the home screen, or is not. */
    val visibilityChanged: Method = Class.forName("android.service.wallpaper.WallpaperService\$Engine")
        .getDeclaredMethod("onVisibilityChanged", Boolean::class.javaPrimitiveType)

    /**
     * Hands an engine a touch on the window over its wallpaper, as a live wallpaper gets it; its one argument is
     * the event. Only an engine that asked ([followTouches]) gets any.
     */
    val touched: Method = Class.forName("android.service.wallpaper.WallpaperService\$Engine")
        .getDeclaredMethod("onTouchEvent", MotionEvent::class.java)

    private val zoomOf = Class.forName("android.service.wallpaper.WallpaperService\$Engine").getDeclaredMethod("getZoom")
        .apply { isAccessible = true }

    private val dimAmount = Class.forName("android.service.wallpaper.WallpaperService\$Engine").getDeclaredField("mWallpaperDimAmount")
        .apply { isAccessible = true }

    /** How much an engine's wallpaper is dimmed, as by battery saver or dark theme, from 0 to 1. */
    fun dim(engine: Any): Float = runCatching { dimAmount.getFloat(engine) }.getOrDefault(0f)

    /** The zoom an engine last heard. */
    fun zoom(engine: Any): Float = runCatching { zoomOf.invoke(engine) as Float }.getOrDefault(1f)

    /** The least and most the window manager scales a wallpaper as it zooms, from the platform's configuration. */
    fun zoomScales(): WallpaperPlacement.ZoomScales {
        val system = android.content.res.Resources.getSystem()
        fun scale(name: String, fallback: Float): Float =
            system.getIdentifier(name, "dimen", "android").takeIf { it != 0 }?.let(system::getFloat) ?: fallback
        return WallpaperPlacement.ZoomScales(scale("config_wallpaperMinScale", 1f), scale("config_wallpaperMaxScale", 1f))
    }

    private val surfaceHolder = engineType.getDeclaredField("mSurfaceHolder").apply { isAccessible = true }
    private val wallpaperFlags = Class.forName("android.service.wallpaper.WallpaperService\$Engine")
        .getMethod("getWallpaperFlags")

    /**
     * The photo an engine draws, read again from the wallpaper service: the lock screen's own, or the home
     * screen's where the lock screen shares it. SystemUI may read wallpapers. Null where there is none.
     */
    fun photo(engine: Any, context: Context): android.graphics.Bitmap? = runCatching {
        val which = if (flags(engine) and FLAG_SYSTEM != 0) FLAG_SYSTEM else FLAG_LOCK
        (WallpaperManager.getInstance(context).getDrawable(which) as? android.graphics.drawable.BitmapDrawable)?.bitmap
    }.getOrNull()

    /** Whether an engine draws the lock screen, alone or shared with the home screen. */
    fun drawsLockScreen(engine: Any): Boolean = flags(engine) and FLAG_LOCK != 0

    /** Whether an engine draws the home screen too: the same photo, the lock screen's, behind the home screen. */
    fun drawsHomeScreen(engine: Any): Boolean = flags(engine) and FLAG_SYSTEM != 0

    /**
     * Which screens an engine draws, [FLAG_SYSTEM] and [FLAG_LOCK]; read on every scroll and zoom frame,
     * so with no argument array made per call.
     */
    fun flags(engine: Any): Int = Invoke.with(wallpaperFlags, engine, NO_ARGS) as Int

    /** The surface an engine draws its photo on. */
    fun surface(engine: Any): SurfaceHolder? = surfaceHolder.get(engine) as SurfaceHolder?

    /** The width and height of the surface an engine draws its photo over. */
    fun surfaceSize(engine: Any): Pair<Int, Int>? {
        val frame = surface(engine)?.surfaceFrame ?: return null
        return frame.width() to frame.height()
    }

    /**
     * The part of the photo an engine draws that is shown on a screen of
     * [width] by [height], in the photo's pixels, as the window manager crops
     * it, with the room the wallpaper scrolls across; null where the platform
     * has no such crops, when the whole photo is shown. A lock screen that
     * shares the home screen's photo keeps its crops with the home screen's.
     */
    fun crop(engine: Any, context: Context, width: Int, height: Int): Rect? = runCatching {
        crop(context, if (flags(engine) and FLAG_SYSTEM != 0) FLAG_SYSTEM else FLAG_LOCK, width, height)
    }.getOrNull()

    companion object {
        private val NO_ARGS = emptyArray<Any?>()

        private val bitmapCrops by lazy(LazyThreadSafetyMode.PUBLICATION) {
            runCatching {
                WallpaperManager::class.java
                    .getMethod("getBitmapCrops", List::class.java, Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType)
            }.getOrNull()
        }

        /**
         * The part of wallpaper [which]'s photo, as `WallpaperManager.getDrawable` gives it, shown on a screen of
         * [width] by [height], with the room it scrolls across; null where the platform has no such crops.
         */
        fun crop(context: Context, which: Int, width: Int, height: Int): Rect? = runCatching {
            val crops = bitmapCrops?.invoke(WallpaperManager.getInstance(context), listOf(Point(width, height)), which, false) as List<*>?
            crops?.firstOrNull() as Rect?
        }.getOrNull()

        /** `WallpaperManager.FLAG_SYSTEM`. */
        const val FLAG_SYSTEM = 1

        /** `WallpaperManager.FLAG_LOCK`. */
        const val FLAG_LOCK = 2
    }
}
