package my.github.MrxSiN.pixellockscreenevolved.host

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.WallpaperColors
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.ImageDecoder
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RenderEffect
import android.graphics.Shader
import android.hardware.display.DisplayManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout

import java.util.concurrent.Executors

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

import my.github.MrxSiN.pixellockscreenevolved.core.AndroidLogger
import my.github.MrxSiN.pixellockscreenevolved.motion.ExpressiveSpring
import my.github.MrxSiN.pixellockscreenevolved.motion.SystemMotion

/** How the album art of what plays fills the lock screen ([NowPlayingArt], [LockScreenLargePlayer]). */
internal enum class NowPlayingArtStyle(val title: String, val description: String, val largePlayer: Boolean, val wallpaper: Boolean) {
    LARGE_PLAYER("Large player", "The media player grows into a large card filled with the art", largePlayer = true, wallpaper = false),
    FULL_SCREEN("Full screen", "The art as the wallpaper, dimmed", largePlayer = false, wallpaper = true),
    BOTH("Both", "The large player over the art as the wallpaper", largePlayer = true, wallpaper = true),
}

/** Which [NowPlayingArtStyle] the album art takes; the large player until chosen. */
internal object NowPlayingArtStyleSetting :
    SecureChoice<NowPlayingArtStyle>("pixel_lock_screen_evolved_now_playing_art_look", NowPlayingArtStyle.entries, NowPlayingArtStyle.LARGE_PLAYER)

/** Whether the large player has this module's large controls ([LargePlayerControls]) or SystemUI's own; large until turned off. */
internal object NowPlayingArtControlsSetting : SecureSwitch("pixel_lock_screen_evolved_now_playing_art_controls", onByDefault = true)

/** Whether a tap on the notification icons under the large player makes it small, rather than opening the shade as Android has it. */
internal object NowPlayingArtShelfSetting : SecureSwitch("pixel_lock_screen_evolved_now_playing_art_shelf")

/**
 * The album art of what plays as the lock screen's wallpaper ([NowPlayingArt]), where the style asks for it: at the
 * back of the shade's window, so the clock, the media player, notifications and the lock icon all stand over it.
 * The art covers the screen, its colours a little dimmed, shaded darker at the top and the bottom so the time and
 * the icons stay readable, and drifts slowly in and out; a new track opens out over the last in a circle from the
 * bottom of the screen, on a spring. It also says whether the media player is to grow large ([largePlayer]), as it
 * reads the settings anyway.
 *
 * It comes in a beat after the lock screen as the screen wakes, so the time and the player lead; it is gone the
 * moment the screen starts to go to sleep (`ACTION_SCREEN_OFF`), before SystemUI's sleep animation; it fades as the
 * music stops or the phone unlocks; it is never drawn on the always-on display. The sessions
 * are read with `MediaSessionManager` (SystemUI holds MEDIA_CONTENT_CONTROL), the lock with
 * `KeyguardManager.addKeyguardLockedStateListener`, the display with `DisplayManager`; nothing is listened for while
 * the setting is off, and frames run only while something moves on an awake, shown screen.
 *
 * While it shows, the depth effect stands aside ([covering]): over the art the subject's hole would show the art.
 *
 * Where [preview], for the picker's Album art page ([PickerAlbumArtPreview]), it listens for nothing but the style
 * and shows the art it is handed ([previewArt]), as the lock screen would.
 *
 * Anything it throws is handed to [onFault] and it takes itself off.
 */
@SuppressLint("ViewConstructor")
internal class NowPlayingBackdrop(
    context: Context,
    private val onFault: (Throwable) -> Unit,
    private val preview: Boolean = false,
) : FrameLayout(context) {

    private val main = Handler(Looper.getMainLooper())
    private val resolver = context.contentResolver
    private val sessions = context.getSystemService(MediaSessionManager::class.java)
    private val keyguard = context.getSystemService(KeyguardManager::class.java)
    private val displays = context.getSystemService(DisplayManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private val closers = mutableListOf<AutoCloseable>()

    private val wash = Wash()
    private val shade = Paint()
    private var shadeFor = 0L

    private var enabled = false
    private var style = NowPlayingArtStyle.LARGE_PLAYER
    private var listening = false
    private var locked = false
    private var awake = true
    private var interactive = true
    private var wokeAt = 0L
    private var controller: MediaController? = null
    private var art: Bitmap? = null

    /** The art address being read off the main thread ([load]), so a late answer for another track is dropped. */
    private var loading: String? = null

    /** The address the art shown belongs to, and whether it was read from there: the session's own bitmap may be a placeholder. */
    private var artFor: String? = null
    private var artRead = false
    private var active = false

    /** The art's deep colour, for the shade over it. */
    private var deep = Color.BLACK

    private val presence = Glide(ENTER, initial = 0f)
    private var drift = 0f
    private var lastFrame = 0L
    private var framing = false

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { guarded { pick(it.orEmpty()) } }

    private val follow = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = guarded { pick(sessions.getActiveSessions(null)) }

        override fun onMetadataChanged(metadata: MediaMetadata?) = guarded { show(metadata) }

        override fun onSessionDestroyed() = guarded { pick(sessions.getActiveSessions(null)) }
    }

    /**
     * The keyguard locks as the screen goes to sleep, ahead of `ACTION_SCREEN_OFF` and while PowerManager still says
     * interactive (MEASURED: going to sleep from the home screen, locked 264 ms before the broadcast, and the art came
     * in for the sleep animation). So a lock while the screen is on counts as going to sleep, until it wakes again.
     */
    private val lockChanged = KeyguardManager.KeyguardLockedStateListener { isLocked ->
        guarded {
            if (isLocked && !locked) interactive = false
            locked = isLocked
            update()
        }
    }

    private val screen = object : DisplayManager.DisplayListener {
        override fun onDisplayChanged(displayId: Int) = guarded { if (displayId == display?.displayId) readDisplay() }
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
    }

    /** Heard as the screen starts to wake or to go to sleep, ahead of the display's own change. */
    private val wakefulness = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = guarded {
            interactive = intent.action == Intent.ACTION_SCREEN_ON
            if (interactive) wokeAt = SystemClock.uptimeMillis()
            update()
        }
    }

    private val frame = Runnable { guarded { step() } }

    init {
        tag = TAG
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        isClickable = false
        isFocusable = false
        visibility = GONE
        setWillNotDraw(false)
        addView(wash, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        guarded {
            if (preview) {
                enabled = true
                listening = true
                locked = true
                active = true
                closers += NowPlayingArtStyleSetting.observe(resolver) { guarded { style = NowPlayingArtStyleSetting.get(resolver); update() } }
                return@guarded
            }
            // One observer for the switch and the style.
            closers += observeSecureSettings(resolver, SETTING_PREFIXES) { guarded { readSettings() } }
            closers += AutoCloseable { listen(false) }
        }
    }

    override fun onDetachedFromWindow() {
        closers.forEach { runCatching(it::close) }
        closers.clear()
        if (!preview) {
            covering = false
            largePlayer = false
            onPlayerSettings?.invoke()
        }
        super.onDetachedFromWindow()
    }

    /** Shows [bitmap] as the art of what plays, in a preview. */
    fun previewArt(bitmap: Bitmap) = guarded {
        take(bitmap)
        update()
    }

    private fun readSettings() {
        enabled = NowPlayingArtSetting.isOn(resolver)
        style = NowPlayingArtStyleSetting.get(resolver)
        largePlayer = enabled && style.largePlayer
        largeControls = NowPlayingArtControlsSetting.isOn(resolver)
        shelfShrinksPlayer = NowPlayingArtShelfSetting.isOn(resolver)
        onPlayerSettings?.invoke()
        // The sessions are followed only for the wallpaper; the large player is SystemUI's own.
        listen(enabled && style.wallpaper)
    }

    /** Follows the sessions, the lock and the screen while [on], and only then. */
    private fun listen(on: Boolean) {
        if (on == listening) return update()
        listening = on
        if (on) {
            sessions.addOnActiveSessionsChangedListener(sessionsChanged, null as ComponentName?, main)
            keyguard.addKeyguardLockedStateListener(context.mainExecutor, lockChanged)
            displays.registerDisplayListener(screen, main)
            val filter = IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) }
            context.registerReceiver(wakefulness, filter, null, main, Context.RECEIVER_NOT_EXPORTED)
            locked = keyguard.isKeyguardLocked
            interactive = power.isInteractive
            readDisplay()
            pick(sessions.getActiveSessions(null))
        } else {
            sessions.removeOnActiveSessionsChangedListener(sessionsChanged)
            keyguard.removeKeyguardLockedStateListener(lockChanged)
            displays.unregisterDisplayListener(screen)
            context.unregisterReceiver(wakefulness)
            controller?.unregisterCallback(follow)
            controller = null
            update()
        }
    }

    private fun readDisplay() {
        awake = display?.state == Display.STATE_ON
        update()
    }

    /** Follows the session that plays, or else one paused with something to show. */
    private fun pick(all: List<MediaController>) {
        val chosen = all.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: all.firstOrNull { it.playbackState?.state in SHOWN_STATES && hasArt(it.metadata) }
        if (chosen?.sessionToken != controller?.sessionToken) {
            controller?.unregisterCallback(follow)
            controller = chosen
            chosen?.registerCallback(follow, main)
        }
        active = chosen?.playbackState?.state in SHOWN_STATES
        show(chosen?.metadata)
    }

    /**
     * Takes the art of [metadata]: the session's latest bitmap at once, then the art at the address it names, read
     * off the main thread, which stands from then on. A player's bitmap is not always the art: Spotify hands over a
     * large grey placeholder first and the real picture later under the same address (MEASURED: 960 px placeholder,
     * 640 px art), and many players send a new track's art only as an address, as SystemUI's own player reads it.
     * The last art stays meanwhile.
     */
    private fun show(metadata: MediaMetadata?) {
        val bitmap = artOf(metadata)
        val address = addressOf(metadata)
        val sameTrack = address != null && address == artFor
        when {
            sameTrack && artRead -> Unit
            bitmap != null -> {
                take(bitmap, sharper = sameTrack)
                artFor = address
                artRead = false
            }
            address == null && metadata != null -> {
                art = null
                artFor = null
            }
        }
        if (address != null && !(address == artFor && artRead)) load(address)
        update()
    }

    /** Opens [next] out over the art shown, unless it is the same picture; [sharper] the same track's art, crossfaded in place. */
    private fun take(next: Bitmap, sharper: Boolean = false) {
        if (next === art || runCatching { next.sameAs(art) }.getOrDefault(false)) return
        val last = art
        art = next
        readColours(next)
        wash.setArt(next, last, crossfade = sharper)
    }

    private fun load(address: String) {
        if (address == loading) return
        loading = address
        LOADER.execute {
            val read = runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, Uri.parse(address))) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val largest = max(info.size.width, info.size.height)
                    if (largest > MAX_ART_PX) decoder.setTargetSize(info.size.width * MAX_ART_PX / largest, info.size.height * MAX_ART_PX / largest)
                }
            }.onFailure { AndroidLogger.warn("Album art at $address could not be read", it) }.getOrNull()
            main.post {
                guarded {
                    if (loading != address) return@guarded
                    loading = null
                    if (read == null) return@guarded
                    take(read, sharper = address == artFor)
                    artFor = address
                    artRead = true
                    update()
                }
            }
        }
    }

    private fun readColours(bitmap: Bitmap) {
        val readable = if (bitmap.config == Bitmap.Config.HARDWARE) bitmap.copy(Bitmap.Config.ARGB_8888, false) else bitmap
        val colours = runCatching { WallpaperColors.fromBitmap(readable) }.getOrNull() ?: return
        deep = darken(colours.primaryColor.toArgb(), DEEP_SHARE)
        shadeFor = 0L
        invalidate()
    }

    /** Whether it should show now, and the spring set off toward it. */
    private fun update() {
        val want = enabled && style.wallpaper && listening && art != null && active && locked && awake && interactive
        val target = if (want) 1f else 0f
        if (target != presence.target) {
            AndroidLogger.info("Album art ${if (want) "shown" else "hidden"} (art ${art != null}, locked $locked, awake $awake, interactive $interactive)")
        }
        when {
            // Never seen on the always-on display, nor in the sleep animation before it, not even fading: gone the
            // moment the screen starts to go to sleep (the owner found the art in that animation out of place).
            !awake || !interactive -> presence.jump(target)
            target == presence.target -> Unit
            want -> {
                // Waking, the lock screen leads and the art follows it in.
                val waking = SystemClock.uptimeMillis() - wokeAt < WAKE_WINDOW_MS
                presence.spring = ENTER
                presence.to(target, delayMillis = if (waking) WAKE_DELAY_MS else 0L)
            }
            else -> {
                presence.spring = LEAVE
                presence.to(target)
            }
        }
        apply()
        schedule()
    }

    private fun schedule() {
        if (framing || visibility != VISIBLE || !awake) return
        framing = true
        lastFrame = 0L
        postOnAnimation(frame)
    }

    /** One frame: the spring and the art's drift; asks for the next while anything moves. */
    private fun step() {
        framing = false
        val now = SystemClock.uptimeMillis()
        val dt = if (lastFrame == 0L) FRAME_S else min((now - lastFrame) / 1000f, MAX_STEP_S)
        lastFrame = now
        val still = SystemMotion.isReduced
        if (!still) drift = (drift + SystemMotion.scaled(dt)) % DRIFT_PERIOD_S
        apply()
        val moving = !presence.settled() || (!still && presence.value() > 0f)
        if (moving && visibility == VISIBLE && awake) schedule()
    }

    /** Shows the spring's value now. */
    private fun apply() {
        val shown = presence.value().coerceIn(0f, 1f)
        val visible = shown > 0f || presence.target > 0f
        val next = if (visible) VISIBLE else GONE
        if (visibility != next) visibility = next
        if (!preview) covering = visible
        alpha = shown
        // The art drifts as a whole layer: its colours are worked out once, and only moved.
        val t = drift / DRIFT_PERIOD_S * TWO_PI
        val scale = DRIFT_SCALE + DRIFT_BREATH * sin(t)
        wash.scaleX = scale
        wash.scaleY = scale
        wash.translationX = width * DRIFT_SWAY * sin(t * 2f + 1f)
        wash.translationY = height * DRIFT_SWAY * cos(t)
    }

    /** The shade over the art, darker at the top and the bottom, in the art's own deep colour. */
    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val h = height.toFloat()
        if (h == 0f) return
        val key = (h.toLong() shl 32) xor deep.toLong()
        if (key != shadeFor) {
            shadeFor = key
            shade.shader = LinearGradient(
                0f, 0f, 0f, h,
                intArrayOf(withAlpha(deep, SHADE_TOP), withAlpha(deep, SHADE_MIDDLE), withAlpha(deep, SHADE_MIDDLE), withAlpha(deep, SHADE_BOTTOM)),
                floatArrayOf(0f, 0.32f, 0.6f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), h, shade)
    }

    /** The art covering the screen, its colours dimmed; a new track opens out over the last in a circle, or the same one's art crossfades. */
    private inner class Wash : View(context) {
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val matrix = Matrix()
        private val circle = Path()
        private var current: Bitmap? = null
        private var previous: Bitmap? = null
        private var crossfade = false
        private val reveal = Glide(REVEAL, initial = 1f)

        init {
            val dim = ColorMatrix().apply { setSaturation(SATURATION) }
            dim.postConcat(ColorMatrix().apply { setScale(DIM, DIM, DIM, 1f) })
            setRenderEffect(RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(dim)))
        }

        fun setArt(next: Bitmap, last: Bitmap?, crossfade: Boolean) {
            previous = last
            current = next
            this.crossfade = crossfade
            if (last != null) reveal.restart(0f, 1f)
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            canvas.drawColor(Color.BLACK)
            val open = reveal.value().coerceIn(0f, 1f)
            val before = previous
            val now = current ?: return
            if (before == null || open >= 1f && reveal.settled()) {
                previous = null
                draw(canvas, now, 255)
                return
            }
            draw(canvas, before, 255)
            if (crossfade) {
                draw(canvas, now, (255 * open).toInt())
            } else {
                // Out from the bottom of the screen, where the player and the lock icon stand, to the farthest corner.
                val x = width / 2f
                val y = height.toFloat()
                circle.rewind()
                circle.addCircle(x, y, hypot(x, y) * open, Path.Direction.CW)
                canvas.save()
                canvas.clipPath(circle)
                draw(canvas, now, 255)
                canvas.restore()
            }
            postInvalidateOnAnimation()
        }

        /** Draws [bitmap] covering the view, centred. */
        private fun draw(canvas: Canvas, bitmap: Bitmap, alpha: Int) {
            val cover = max(width.toFloat() / bitmap.width, height.toFloat() / bitmap.height)
            matrix.setScale(cover, cover)
            matrix.postTranslate((width - bitmap.width * cover) / 2f, (height - bitmap.height * cover) / 2f)
            paint.alpha = alpha
            canvas.drawBitmap(bitmap, matrix, paint)
        }
    }

    /** A value carried to a target on [spring], from wherever it was, after an optional delay. */
    private class Glide(var spring: ExpressiveSpring, initial: Float) {
        private var from = initial
        var target = initial
            private set
        private var at = 0L

        fun to(next: Float, delayMillis: Long = 0L) {
            if (next == target) return
            restart(value(), next, delayMillis)
        }

        fun restart(start: Float, next: Float, delayMillis: Long = 0L) {
            from = start
            target = next
            at = SystemClock.uptimeMillis() + delayMillis
        }

        fun jump(next: Float) {
            from = next
            target = next
            at = 0L
        }

        fun value(): Float = if (at == 0L || SystemMotion.isReduced) target else from + (target - from) * spring.valueAt(seconds())

        fun settled(): Boolean = at == 0L || SystemMotion.isReduced || seconds() * 1000f >= spring.settleMillis

        private fun seconds() = SystemMotion.scaled(((SystemClock.uptimeMillis() - at) / 1000f).coerceAtLeast(0f))
    }

    /** Calls [body], handing anything it throws to [onFault] and taking the backdrop off, so SystemUI never sees it. */
    private inline fun guarded(body: () -> Unit) {
        try {
            body()
        } catch (error: Throwable) {
            AndroidLogger.warn("Album art backdrop failed; taking it off", error)
            main.post { (parent as? ViewGroup)?.removeView(this) }
            onFault(error)
        }
    }

    companion object {
        /** Marks the backdrop, this code's or one a hot reload replaced. */
        const val TAG = "pixel_lock_screen_evolved_now_playing_art"

        /** Whether the backdrop is on screen, so the depth effect stands aside ([DepthLayer]). Main thread. */
        @JvmStatic
        var covering = false
            private set

        /** Whether the lock screen's media player is to grow large ([LockScreenLargePlayer]). Main thread. */
        @JvmStatic
        var largePlayer = false
            private set

        /** Whether the large player is to have the large controls ([LargePlayerControls]). Main thread. */
        @JvmStatic
        var largeControls = true
            private set

        /** Whether a tap on the notification icons is to make the large player small ([LockScreenLargePlayer]). Main thread. */
        @JvmStatic
        var shelfShrinksPlayer = false
            private set

        /** Called on the main thread after [largePlayer] or [largeControls] may have changed. */
        @JvmStatic
        var onPlayerSettings: (() -> Unit)? = null

        /** The switch, the style and the large controls all start with this. */
        private val SETTING_PREFIXES = arrayOf("pixel_lock_screen_evolved_now_playing_art")

        private val SHOWN_STATES = setOf(PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING, PlaybackState.STATE_PAUSED)

        private val ENTER = ExpressiveSpring(dampingRatio = 0.9f, stiffness = 140f)
        private val LEAVE = ExpressiveSpring.DEFAULT_EFFECTS
        private val REVEAL = ExpressiveSpring(dampingRatio = 0.85f, stiffness = 120f)

        /** Waking, the art waits this long after the screen comes on, so the lock screen leads it in. */
        private const val WAKE_DELAY_MS = 180L
        private const val WAKE_WINDOW_MS = 1_000L

        private const val TWO_PI = (2 * PI).toFloat()

        private const val SATURATION = 1.05f
        private const val DIM = 0.72f
        private const val SHADE_TOP = 0.7f
        private const val SHADE_MIDDLE = 0.2f
        private const val SHADE_BOTTOM = 0.7f
        private const val DEEP_SHARE = 0.22f

        private const val DRIFT_PERIOD_S = 30f
        private const val DRIFT_SCALE = 1.12f
        private const val DRIFT_BREATH = 0.04f
        private const val DRIFT_SWAY = 0.02f
        private const val FRAME_S = 1 / 60f
        private const val MAX_STEP_S = 0.1f

        /** Reads art addresses off the main thread, one at a time, for every backdrop (there is one per process). */
        private val LOADER = Executors.newSingleThreadExecutor { Thread(it, "PixelLockScreenEvolved-art").apply { isDaemon = true } }

        /** Art is read no larger than this on its longer side, in pixels: it is shown at most a screen tall. */
        private const val MAX_ART_PX = 1024

        private fun hasArt(metadata: MediaMetadata?): Boolean = artOf(metadata) != null || addressOf(metadata) != null

        /** The first art address the session names: the album's art, then the track's, then its icon. */
        private fun addressOf(metadata: MediaMetadata?): String? = metadata?.let {
            listOf(MediaMetadata.METADATA_KEY_ALBUM_ART_URI, MediaMetadata.METADATA_KEY_ART_URI, MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)
                .firstNotNullOfOrNull { key -> it.getString(key)?.takeIf(String::isNotEmpty) }
        }

        /** The first bitmap the session offers of what plays: the album's art, then the track's, then its icon. */
        private fun artOf(metadata: MediaMetadata?): Bitmap? = metadata?.let {
            it.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: it.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: it.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        }

        private fun darken(color: Int, share: Float): Int =
            Color.rgb((Color.red(color) * share).toInt(), (Color.green(color) * share).toInt(), (Color.blue(color) * share).toInt())

        private fun withAlpha(color: Int, alpha: Float): Int = VisualizerPainter.withAlpha(color, alpha)
    }
}
