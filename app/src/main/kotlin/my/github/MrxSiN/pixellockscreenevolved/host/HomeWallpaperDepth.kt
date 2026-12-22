package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

import my.github.MrxSiN.pixellockscreenevolved.core.Logger

/**
 * The layers of a home screen photo of its own, one the lock screen does not share, for its layers to move
 * with the tilt there ([ParallaxWallpaper] made for the home screen). Found as the lock screen photo's are
 * ([KeyguardDepthEffect]): the mask kept on disk for the photo, else one the module's app finds
 * ([SubjectMaskClient]), laid out by the same settings ([depthSceneOf]). Nothing else follows this photo: no
 * clock, status, notification, editor or preview.
 *
 * Wanted only while the depth effect, its moving wallpaper, the tilt motion and the home screen motion are all
 * on; otherwise no photo is kept and the layers are let go. Turned on, the photo the engine draws is read again
 * ([LockWallpaperFeed.replay]).
 */
internal class HomeWallpaperDepth(
    private val feed: LockWallpaperFeed,
    private val modulePackage: String,
    private val logger: Logger,
) : LockWallpaperFeed.Listener {

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val listeners = CopyOnWriteArrayList<(DepthScene?, Context) -> Unit>()

    /** Read on the wallpaper's drawing thread, written on the main thread. */
    @Volatile private var wanted = false

    /** The photo whose layers are wanted, or shown; written on the worker and the main thread. */
    @Volatile private var photoKey: String? = null

    // On the main thread.
    private var watching = false
    private var context: Context? = null
    private var client: SubjectMaskClient? = null

    // On the worker.
    private var store: DepthCutout? = null

    /** Tells [listener], on the main thread, of the photo's layers, or null when there are none. */
    fun addSceneListener(listener: (DepthScene?, Context) -> Unit) {
        listeners += listener
    }

    private class Photo(val context: Context, val photo: Bitmap, val key: String, val surface: WallpaperPlacement.Size)

    override fun onPhoto(photo: Bitmap, surface: WallpaperPlacement.Size, key: String, context: Context) {
        if (!wanted) {
            main.post { watch(context) }
            return
        }
        // The engine may let its photo go once this returns: a copy at the size it is segmented at is kept.
        val size = DepthCutout.segmentationSize(surface)
        val scaled = Bitmap.createScaledBitmap(photo, size.width, size.height, true)
        val small = if (scaled !== photo) scaled else photo.copy(Bitmap.Config.ARGB_8888, false) ?: return
        main.post {
            watch(context)
            if (key != photoKey) tell(null)
            val taken = Photo(context, small, key, surface)
            worker.execute { runCatching { find(taken) }.onFailure { logger.warn("The home screen photo's layers could not be found", it) } }
        }
    }

    override fun onEngineChanged() {
        // The home screen shares the lock screen's photo again: what was kept for its own goes.
        if (feed.currentEngine == null && photoKey != null) {
            photoKey = null
            tell(null)
        }
    }

    /** Follows the settings the layers depend on, once; any change finds them again, or lets them go. On the main thread. */
    private fun watch(context: Context) {
        this.context = context
        if (watching) return
        watching = true
        val resolver = context.contentResolver
        val follow = {
            wanted = DepthEffectSetting.isOn(resolver) && DepthParallaxWallpaper.isOn(resolver) &&
                DepthMotionSetting.isOn(resolver) && DepthHomeMotion.isOn(resolver)
            photoKey = null
            tell(null)
            if (wanted) {
                // The photo the engine draws now, handed on again; a draw meanwhile hands it on itself.
                feed.forgetPhoto()
                feed.currentEngine?.let(feed::replay)
            }
        }
        // Each observer calls back as it registers; those calls are skipped for the one [follow] after them.
        var first = true
        val once = { if (!first) follow() }
        DepthEffectSetting.observe(resolver, once)
        DepthParallaxWallpaper.observe(resolver, once)
        DepthMotionSetting.observe(resolver, once)
        DepthHomeMotion.observe(resolver, once)
        DepthSubjects.observe(resolver, once)
        DepthLayers.observe(resolver, once)
        first = false
        follow()
    }

    /** On the worker: finds [taken]'s layers and shows them, unless they are the ones already wanted. */
    private fun find(taken: Photo) {
        if (taken.key == photoKey) return taken.photo.recycle()
        photoKey = taken.key
        val context = taken.context
        val resolver = context.contentResolver
        val cutouts = store ?: DepthCutout(context.filesDir).also { store = it }
        val wantsDepth = DepthLayers.get(resolver) == DepthLayers.DEPTH
        val stored = cutouts.storedMask(taken.key, WallpaperPlacement.Size(taken.photo.width, taken.photo.height))
        val storedDepth = if (stored != null && wantsDepth) cutouts.stored(taken.key, DepthCutout.Kind.DEPTH) else null
        if (stored != null && (!wantsDepth || storedDepth != null)) return publish(taken, cutouts, stored, storedDepth)

        // The client parcels its photo while the worker may already be on the next one, so it gets its own.
        val sent = taken.photo.copy(Bitmap.Config.ARGB_8888, false)
        main.post {
            val appContext = context.applicationContext ?: context
            val masks = client ?: SubjectMaskClient(appContext, modulePackage, logger).also { client = it }
            logger.info("Finding the subject of the home screen photo")
            masks.request(
                sent,
                careful = false,
                depth = wantsDepth,
                known = stored,
                onMask = { mask, depth ->
                    worker.execute {
                        runCatching {
                            if (mask !== stored) cutouts.storeMask(taken.key, mask)
                            depth?.let { cutouts.store(taken.key, DepthCutout.Kind.DEPTH, it) }
                            publish(taken, cutouts, mask, depth)
                        }.onFailure { logger.warn("The home screen photo's layers could not be found", it) }
                    }
                },
                onFailed = {
                    logger.info("No subject found in the home screen photo; its layers stay still")
                    main.post { if (photoKey == taken.key) photoKey = null }
                    worker.execute { taken.photo.recycle() }
                },
            )
        }
    }

    /** On the worker: lays [taken]'s layers out from its [mask] and [depth] map and shows them, if still wanted. */
    private fun publish(taken: Photo, cutouts: DepthCutout, mask: Bitmap, depth: Bitmap?) {
        if (taken.key != photoKey) return taken.photo.recycle()
        val scene = depthSceneOf(cutouts, taken.context, taken.photo, taken.key, taken.surface, mask, depth)
        taken.photo.recycle()
        main.post {
            if (taken.key != photoKey || !wanted) return@post
            tell(scene)
            logger.info("Depth layers ready for the home screen photo")
        }
    }

    private fun tell(scene: DepthScene?) {
        val at = context ?: return
        listeners.forEach { it(scene, at) }
    }
}
