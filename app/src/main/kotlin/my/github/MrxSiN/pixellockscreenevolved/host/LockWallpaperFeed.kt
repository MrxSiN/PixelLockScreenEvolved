package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.service.wallpaper.WallpaperService

import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

import my.github.MrxSiN.pixellockscreenevolved.core.Logger
import my.github.MrxSiN.pixellockscreenevolved.hook.Hooks
import my.github.MrxSiN.pixellockscreenevolved.hook.HostPatch

/**
 * The still lock screen photo SystemUI draws, and where the window manager puts
 * it on screen, for whatever draws with it over the lock screen ([Listener]):
 * the depth effect and the wallpaper on the always-on display.
 *
 * SystemUI draws a still lock screen photo itself, stretched to the wallpaper
 * surface. Each time it draws one it has not drawn before (after Apply, not the
 * previews Wallpaper & style shows while photos are browsed), the photo is
 * handed on as drawn. The window that surface is in is cropped, scrolled and
 * zoomed on screen, which is followed here, on the main thread ([place]). Live
 * wallpapers are drawn by their own apps and never reach this.
 *
 * A feed made [forHome] follows instead the engine drawing a home screen photo of its own, one the lock
 * screen does not share; it installs nothing itself, but is handed its engine's draws by the lock screen's
 * feed ([homeFeed]), whose hooks see every engine.
 */
internal class LockWallpaperFeed(
    private val hooks: Hooks,
    private val logger: Logger,
    private val forHome: Boolean = false,
) : HostPatch {

    /** The feed following a home screen photo of its own, handed the draws of the engine drawing it; set before [install]. */
    var homeFeed: LockWallpaperFeed? = null

    /** Whether the engines are handed the touches over them, for [MotionParallax.hold]; taken as each is next shown. */
    @Volatile var followsTouches = false

    interface Listener {
        /**
         * A lock screen photo not handed on before, the engine's own, which it may let
         * go once this returns, so what is kept must be copied now; [surface] is the
         * size it is stretched to, [key] tells it from other photos. Called on the
         * wallpaper's drawing thread.
         */
        fun onPhoto(photo: Bitmap, surface: WallpaperPlacement.Size, key: String, context: Context) = Unit

        /** Where the photo is placed on screen, or how dimmed, has changed. Called on the main thread. */
        fun onPlacementChanged() = Unit

        /**
         * The engine drawing the lock screen photo is shown or hidden ([engineVisible]), or a new one
         * ([sharedWithHome]) draws it. Called on the main thread.
         */
        fun onEngineChanged() = Unit
    }

    private val listeners = CopyOnWriteArrayList<Listener>()
    private val main = Handler(Looper.getMainLooper())

    @Volatile
    private var seenKey: String? = null
    private var engine = WeakReference<Any>(null)
    private var dimOf: (Any) -> Float = { 0f }

    private var crop: WallpaperPlacement.Crop? = null
    private var scroll = WallpaperPlacement.Scroll(0f, 0.5f)
    private var zoom = 1f
    private var zoomScales = WallpaperPlacement.ZoomScales(1f, 1f)

    /** The crop and scroll the placement follows, for telling one placement from another; on the main thread. */
    val placementCrop: Any? get() = crop
    val placementScroll: Any get() = scroll

    fun addListener(listener: Listener) {
        listeners += listener
    }

    /**
     * Where a photo stretched to [surface] is on [screen] now; on the main
     * thread. [zoomed] false places it as it rests, leaving out the zoom the
     * lock screen breathes the wallpaper with as it comes and goes, for
     * whatever should not follow that breath.
     */
    fun place(screen: WallpaperPlacement.Size, surface: WallpaperPlacement.Size, zoomed: Boolean = true): WallpaperPlacement.Placed {
        val atZoom = if (zoomed) zoom else RESTING_ZOOM
        lastPlaced?.let { if (it.matches(screen, surface, crop, scroll, atZoom, zoomScales)) return it.placed }
        val placed = WallpaperPlacement.place(
            screen = screen,
            surface = surface,
            crop = crop ?: WallpaperPlacement.Crop(0, 0, surface.width, surface.height),
            scroll = scroll,
            zoom = atZoom,
            zoomScales = zoomScales,
        )
        lastPlaced = LastPlaced(screen, surface, crop, scroll, atZoom, zoomScales, placed)
        return placed
    }

    /**
     * The last placement worked out and what it was worked out from: the subject is placed before
     * every frame it is drawn, and the placement changes only as the wallpaper scrolls or zooms.
     */
    private class LastPlaced(
        val screen: WallpaperPlacement.Size,
        val surface: WallpaperPlacement.Size,
        val crop: WallpaperPlacement.Crop?,
        val scroll: WallpaperPlacement.Scroll,
        val zoom: Float,
        val zoomScales: WallpaperPlacement.ZoomScales,
        val placed: WallpaperPlacement.Placed,
    ) {
        fun matches(
            screen: WallpaperPlacement.Size,
            surface: WallpaperPlacement.Size,
            crop: WallpaperPlacement.Crop?,
            scroll: WallpaperPlacement.Scroll,
            zoom: Float,
            zoomScales: WallpaperPlacement.ZoomScales,
        ): Boolean = screen == this.screen && surface == this.surface && crop === this.crop && scroll === this.scroll &&
            zoom == this.zoom && zoomScales === this.zoomScales
    }

    private var lastPlaced: LastPlaced? = null

    /**
     * Whether the engine drawing the lock screen photo draws the home screen's too: the lock screen shares the
     * home screen's wallpaper, so the photo the home screen shows is the one the depth effect found layers for.
     * Where they differ, the home screen is drawn by another engine, which this never follows.
     */
    @Volatile var sharedWithHome = false
        private set

    /** Whether the wallpaper behind the lock screen, or the home screen it is shared with, is on screen now; on the main thread. */
    fun engineVisible(): Boolean = (engine.get() as? WallpaperService.Engine)?.isVisible == true

    /** How much the wallpaper dims its own photo, as by battery saver or dark theme, from 0 to 1. */
    fun dim(): Float = engine.get()?.let(dimOf) ?: 0f

    /** The surface the lock screen photo is drawn on, for drawing it there in layers ([ParallaxWallpaper]); any thread. */
    fun surface(): android.view.SurfaceHolder? {
        val owner = engine.get() ?: return null
        return runCatching { api?.surface(owner) }.getOrNull()
    }

    /** The photo the lock screen engine draws now, read again from the wallpaper service; off the main thread. */
    fun photo(): Bitmap? {
        val owner = engine.get() as? WallpaperService.Engine ?: return null
        val context = owner.displayContext ?: return null
        return api?.photo(owner, context)
    }

    /** The engine that last drew the lock screen photo, for the code replacing this one on a hot reload ([replay]). */
    val currentEngine: Any? get() = engine.get()

    private var api: LockWallpaperApi? = null

    /**
     * Hands the photo [engine] draws on as if SystemUI had just drawn it: for the code a hot reload brings
     * in, which no draw reaches until the wallpaper changes, so the depth effect, and the clock sizes and
     * places that follow its subject, stood without one until SystemUI restarted. The photo is read again
     * from the wallpaper service, off the main thread; the same photo finds the subject its cache keeps.
     */
    fun replay(engine: Any) {
        val api = api ?: return
        if (!follows(api, engine)) return
        Thread {
            runCatching {
                val context = (engine as WallpaperService.Engine).displayContext ?: return@Thread
                val photo = api.photo(engine, context) ?: return@Thread
                handlePhoto(api, engine, photo)
            }.onFailure { logger.warn("The lock screen photo could not be read again after a reload", it) }
        }.start()
    }

    /** Hands the current photo on again the next time SystemUI draws it, as for a listener that could not use it. */
    fun forgetPhoto() {
        seenKey = null
    }

    override fun install(classLoader: ClassLoader) {
        if (forHome) return
        val api = try {
            LockWallpaperApi(classLoader)
        } catch (error: ReflectiveOperationException) {
            logger.warn("Lock screen wallpaper not found; nothing is drawn with the lock screen photo", error)
            return
        }
        adopt(api)
        homeFeed?.adopt(api)

        hooks.after(api.zoomChanged) { engine, args ->
            val owner = engine ?: return@after
            if (!api.engineType.isInstance(owner)) return@after
            followerOf(api, owner)?.postZoom(args[0] as Float)
        }

        hooks.after(api.offsetsChanged) { engine, args ->
            val feed = followerOf(api, requireNotNull(engine)) ?: return@after
            val next = WallpaperPlacement.Scroll(args[0] as Float, args[1] as Float)
            main.post {
                feed.scroll = next
                feed.placementChanged()
            }
        }

        hooks.after(api.touched) { engine, _ ->
            if (api.engineType.isInstance(engine)) MotionParallax.hold()
        }

        hooks.after(api.visibilityChanged) { engine, args ->
            val owner = engine ?: return@after
            if (!api.engineType.isInstance(owner)) return@after
            // Here, on the engine's own thread, as the platform wants it; a repeat changes nothing.
            if (args[0] == true) followerOf(api, owner)?.let { (owner as WallpaperService.Engine).setTouchEventsEnabled(it.followsTouches) }
            val home = homeFeed
            val feed = when {
                owner === this.engine.get() -> this
                home != null && owner === home.engine.get() -> home
                // A home screen photo of its own not drawn since this code came in, as after a hot reload or
                // since it stopped being shared: read from its engine the first time it is shown.
                home != null && home.engine.get() == null && home.follows(api, owner) -> return@after home.replay(owner)
                else -> return@after
            }
            main.post { feed.listeners.forEach(Listener::onEngineChanged) }
        }

        hooks.after(api.drawPhoto) { engine, args ->
            val owner = requireNotNull(engine)
            val feed = followerOf(api, owner) ?: return@after
            val photo = args.firstOrNull() as? Bitmap ?: return@after
            feed.handlePhoto(api, owner, photo)
        }
    }

    private fun adopt(api: LockWallpaperApi) {
        this.api = api
        zoomScales = api.zoomScales()
        dimOf = api::dim
    }

    /**
     * This feed where [engine] draws the lock screen, the home screen's own feed where it draws that alone,
     * else null; as [follows] for each, with the engine's flags read once (this runs on every scroll frame).
     * Called on the lock screen's feed, which owns the hooks.
     */
    private fun followerOf(api: LockWallpaperApi, engine: Any): LockWallpaperFeed? {
        if ((engine as WallpaperService.Engine).isPreview) return null
        val flags = api.flags(engine)
        return when {
            flags and LockWallpaperApi.FLAG_LOCK != 0 -> this
            flags and LockWallpaperApi.FLAG_SYSTEM != 0 -> homeFeed
            else -> null
        }
    }

    /**
     * Forgets the engine followed, as the home screen's own photo gives way to the lock screen's, shared again,
     * so whatever was kept for it can go ([currentEngine] null); its next engine hands its photo on afresh.
     */
    private fun release() {
        engine = WeakReference(null)
        seenKey = null
        main.post { listeners.forEach(Listener::onEngineChanged) }
    }

    /** Hands [photo], as [owner] draws it, on to the listeners, unless it is the one handed on last. */
    private fun handlePhoto(api: LockWallpaperApi, owner: Any, photo: Bitmap) {
        val (width, height) = api.surfaceSize(owner) ?: return
        if (photo.isRecycled || width <= 0 || height <= 0) return
        if (engine.get() !== owner) {
            // Another engine draws the lock screen now, as when its photo stops being the home screen's: the same photo, redrawn.
            engine = WeakReference(owner)
            sharedWithHome = api.drawsHomeScreen(owner)
            if (sharedWithHome && !forHome) homeFeed?.takeIf { it.engine.get() != null }?.release()
            main.post { listeners.forEach(Listener::onEngineChanged) }
        }
        // The same photo is redrawn as the screen wakes or the picker closes; only a new one is handed on.
        val key = DepthCutout.keyOf(photo)
        if (key == seenKey) return
        seenKey = key
        val context = (owner as WallpaperService.Engine).displayContext ?: return
        val screen = context.resources.displayMetrics
        val newCrop = api.crop(owner, context, screen.widthPixels, screen.heightPixels)
            ?.let { scaleCrop(it, photo.width, photo.height, width, height) }
            ?: WallpaperPlacement.Crop(0, 0, width, height)
        val engineZoom = api.zoom(owner)
        val surface = WallpaperPlacement.Size(width, height)
        listeners.forEach { it.onPhoto(photo, surface, key, context) }
        main.post {
            crop = newCrop
            placementChanged()
        }
        postZoom(engineZoom)
    }

    /** The engine's latest zoom, waiting to be taken on the main thread ([applyZoom]). */
    @Volatile private var pendingZoom = 1f
    private val zoomPosted = AtomicBoolean(false)

    /**
     * The zoom changes on every frame the lock screen comes or goes, so it is handed to the main
     * thread through one task, which takes the latest value, rather than a new task each frame.
     */
    private val applyZoom = Runnable {
        zoomPosted.set(false)
        zoom = pendingZoom
        placementChanged()
    }

    private fun postZoom(value: Float) {
        pendingZoom = value
        if (zoomPosted.compareAndSet(false, true)) main.post(applyZoom)
    }

    private fun placementChanged() = listeners.forEach(Listener::onPlacementChanged)

    /** [crop], in a photo of [photoWidth] by [photoHeight], in the pixels of the same photo stretched to [width] by [height]. */
    private fun scaleCrop(crop: Rect, photoWidth: Int, photoHeight: Int, width: Int, height: Int): WallpaperPlacement.Crop {
        val sx = width.toFloat() / photoWidth
        val sy = height.toFloat() / photoHeight
        return WallpaperPlacement.Crop((crop.left * sx).toInt(), (crop.top * sy).toInt(), (crop.right * sx).toInt(), (crop.bottom * sy).toInt())
    }

    /**
     * Whether [engine] draws the real lock screen, or for a feed [forHome] a home screen photo the lock screen
     * does not share, not one of the previews Wallpaper & style shows with the same engine while photos are browsed.
     */
    private fun follows(api: LockWallpaperApi, engine: Any): Boolean {
        if ((engine as WallpaperService.Engine).isPreview) return false
        return if (forHome) api.drawsHomeScreen(engine) && !api.drawsLockScreen(engine) else api.drawsLockScreen(engine)
    }

    private companion object {
        /** The zoom of a wallpaper at rest, fully zoomed out, which the window manager reports as 1. */
        const val RESTING_ZOOM = 1f
    }
}
