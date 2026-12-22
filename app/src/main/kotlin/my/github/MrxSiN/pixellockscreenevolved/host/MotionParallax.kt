package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Choreographer
import android.view.View

import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArrayList

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2

import my.github.MrxSiN.pixellockscreenevolved.motion.SystemMotion

/**
 * How the phone's tilt moves the lock screen's layers against each other, so the time and the photo's
 * subject seem to stand at their own depths: the clock ([DepthLayer]) and, where chosen, the photo's own
 * layers ([ParallaxWallpaper]), each by its depth ([DepthPlanes]) times how strong the motion is
 * ([DepthMotionIntensity]).
 *
 * The phone's lean, side to side and toward or away from the face, is read from the game rotation vector,
 * the sensor fusion that needs no magnetometer, measured from where the phone has been held lately:
 * holding it at a slant settles back to the middle over a couple of seconds, and only the movement shows.
 * The lean is followed on a critically damped spring, a frame at a time ([Choreographer]), so the layers
 * glide between the sensor's readings rather than step, and glide back to rest as the lock screen goes.
 * The sensor listens only while a clock asks ([ask]) before its frames, and stops a moment after the last
 * ask, so a dark screen or a closed lock screen costs nothing. Off with the setting ([DepthMotionSetting])
 * or with animations off. The home screen has no clock to ask: [holdHome] keeps the sensor and the frames
 * running for the wallpaper's layers alone while [ParallaxWallpaper] says the wallpaper is on show there.
 */
internal object MotionParallax : SensorEventListener {

    /** The widest the clock behind the subject moves either way at the standard strength, in dp. */
    private const val SHIFT_DP = 12f

    /** The tilt, in radians, that moves everything all the way. */
    private const val FULL_TILT = 0.35f

    /** How fast the middle follows how the phone is held, per second. */
    private const val RECENTRE_PER_SECOND = 0.5f

    /** How firmly the layers follow the lean: settled in about a quarter of a second, smoothing the sensor's steps. */
    private const val STIFFNESS = 220f
    private const val SETTLED = 0.001f

    /**
     * How far the lean must move from where the layers are before they follow, as a share of the full tilt: a
     * phone held still reads a little noise, and each frame the layers move redraws the wallpaper.
     */
    private const val DEAD_BAND = 0.01f

    /**
     * The least time between two frames of the layers: every other frame of a 120 Hz screen, every frame of a
     * 60 Hz one. Each redraws the whole wallpaper, and whatever is blurred over it.
     */
    private const val FRAME_MS = 10L

    /** How long the layers stand still after the last touch or move of the wallpaper ([hold]): a fling's length. */
    private const val HOLD_MS = 1_000L

    private val main = Handler(Looper.getMainLooper())
    private var sensors: SensorManager? = null
    private var listening = false
    private var enabled = false
    private var watching = false
    private var retired = false

    /** Whether the home screen shows the wallpaper's layers ([holdHome]); no clock asks for that. */
    private var homeHeld = false

    /** Who holds the motion for the home screen: the lock screen's photo, shared, or a home screen photo of its own. */
    private val homeHolders = ArrayList<Any>(2)
    private var lastAsk = 0L
    private var lastEvent = 0L
    private var lastFrame = 0L
    private var framing = false

    /** Until when the layers stand where they are ([hold]); written on the wallpaper's thread too. */
    @Volatile private var heldUntil = 0L
    private var centreX = Float.NaN
    private var centreY = Float.NaN
    private var tiltX = 0f
    private var tiltY = 0f
    private val springX = SpringFollower(STIFFNESS)
    private val springY = SpringFollower(STIFFNESS)

    /** The lean followed now, each from -1 to 1. */
    private var shareX = 0f
    private var shareY = 0f

    /** How strong the motion is ([DepthMotionIntensity]), and so how far a layer of depth 1 moves, in dp. */
    private var reach = SHIFT_DP

    /** The clocks following the tilt, walked by index: it runs on every frame and every sensor event. */
    private val views = ArrayList<WeakReference<View>>()

    /** Told on the main thread of every frame the layers move on, the last one back at rest included. */
    private val frameListeners = CopyOnWriteArrayList<() -> Unit>()

    private val rotation = FloatArray(9)

    private val idle = object : Runnable {
        override fun run() {
            if (!keepsListening(homeHeld, SystemClock.uptimeMillis() - lastAsk)) stop() else main.postDelayed(this, IDLE_MS)
        }
    }

    private val frame = Choreographer.FrameCallback { step() }

    /** Whether the layers are away from rest. */
    val moving: Boolean get() = shareX != 0f || shareY != 0f

    /**
     * Says [view], a clock, is on screen and follows the tilt, and starts the sensor if it is off; asked
     * before each of its frames, on the main thread. False where the motion is off.
     */
    fun ask(view: View): Boolean {
        watch(view.context)
        if (!enabled || SystemMotion.isReduced) {
            stop()
            return false
        }
        lastAsk = SystemClock.uptimeMillis()
        if (!follows(view)) {
            views.removeAll { it.get() == null }
            views += WeakReference(view)
        }
        start(view.context)
        return true
    }

    /**
     * Says the home screen shows the wallpaper's layers ([on]) or no longer does, for [ParallaxWallpaper]; on
     * the main thread, and safe to repeat. Held, the sensor and frames run with no clock asking; released,
     * the layers glide back to rest unless a lock screen clock or another [owner] still holds them. False
     * where the motion is off.
     */
    fun holdHome(owner: Any, context: Context, on: Boolean): Boolean {
        watch(context)
        if (on && enabled && !SystemMotion.isReduced) {
            if (owner !in homeHolders) homeHolders += owner
            if (!homeHeld) hold()
            homeHeld = true
            start(context)
            return true
        }
        homeHolders -= owner
        if (homeHolders.isNotEmpty() && enabled && !SystemMotion.isReduced) return false
        homeHolders.clear()
        homeHeld = false
        if (!keepsListening(false, SystemClock.uptimeMillis() - lastAsk)) stop()
        return false
    }

    /**
     * Stands the layers where they are for a moment ([HOLD_MS]): a finger is on the screen, or the screen is
     * changing, and redrawing the wallpaper then takes the GPU's time from the frames being watched. Any
     * thread, and cheap enough for every touch event.
     */
    fun hold() {
        heldUntil = SystemClock.uptimeMillis() + HOLD_MS
    }

    /** The wallpaper was zoomed or scrolled: the layers stand still through it, then are placed again; on the main thread. */
    fun onWallpaperMoved() {
        hold()
        if (moving) schedule()
    }

    /** Stops for good, the layers at rest: another load of the module's code moves them from now on. On the main thread. */
    fun retire() {
        retired = true
        enabled = false
        homeHolders.clear()
        homeHeld = false
        stop()
        frameListeners.clear()
        views.clear()
    }

    /** How far, in pixels at [density], a layer of [depth] ([DepthPlanes]) is moved across now. */
    fun shiftX(depth: Float, density: Float): Float = -shareX * reach * depth * density

    /** How far, in pixels at [density], a layer of [depth] is moved down now. */
    fun shiftY(depth: Float, density: Float): Float = -shareY * reach * depth * density

    fun addFrameListener(listener: () -> Unit) {
        frameListeners += listener
    }

    private fun watch(context: Context) {
        if (watching) return
        watching = true
        val resolver = context.contentResolver
        DepthMotionSetting.watch(resolver) { on ->
            enabled = on && !retired
            if (!on) stop()
        }
        DepthMotionIntensity.observe(resolver) { reach = SHIFT_DP * DepthMotionIntensity.scale(DepthMotionIntensity.get(resolver)) }
    }

    private fun start(context: Context) {
        if (listening) return
        val manager = sensors ?: context.getSystemService(SensorManager::class.java).also { sensors = it } ?: return
        val sensor = manager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) ?: return
        listening = manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI, main)
        centreX = Float.NaN
        centreY = Float.NaN
        lastEvent = 0L
        main.postDelayed(idle, IDLE_MS)
    }

    /** Stops the sensor; the layers glide back to rest, or are put there at once with animations off. */
    private fun stop() {
        if (listening) {
            listening = false
            sensors?.unregisterListener(this)
            main.removeCallbacks(idle)
            centreX = Float.NaN
            centreY = Float.NaN
        }
        if (!moving) return
        if (!enabled || SystemMotion.isReduced) {
            springX.jumpTo(0f)
            springY.jumpTo(0f)
            shareX = 0f
            shareY = 0f
            notifyFrame()
        } else {
            schedule()
        }
    }

    private fun follows(view: View): Boolean {
        for (i in views.indices) if (views[i].get() === view) return true
        return false
    }

    private fun schedule() {
        if (framing) return
        framing = true
        lastFrame = 0L
        Choreographer.getInstance().postFrameCallback(frame)
    }

    /** One frame of the spring toward the lean, or toward rest once no clock asks. */
    private fun step() {
        framing = false
        val now = SystemClock.uptimeMillis()
        val held = heldUntil - now
        if (held > 0L) {
            // Not a step from the last frame: the spring takes up from here once the hold is over.
            lastFrame = 0L
            return frameIn(held)
        }
        val seconds = if (lastFrame == 0L) 1 / 60f else ((now - lastFrame) / 1000f).coerceAtMost(0.1f)
        lastFrame = now
        val following = following(now)
        val targetX = if (following) targetX() else 0f
        val targetY = if (following) targetY() else 0f
        shareX = springX.follow(targetX, SystemMotion.scaled(seconds))
        shareY = springY.follow(targetY, SystemMotion.scaled(seconds))
        val settled = abs(shareX - targetX) < SETTLED && abs(shareY - targetY) < SETTLED
        if (settled) {
            springX.jumpTo(targetX)
            springY.jumpTo(targetY)
            shareX = targetX
            shareY = targetY
        }
        notifyFrame()
        if (!settled) frameIn(FRAME_MS)
    }

    private fun frameIn(delay: Long) {
        framing = true
        Choreographer.getInstance().postFrameCallbackDelayed(frame, delay)
    }

    private fun following(now: Long): Boolean = followsTilt(listening, homeHeld, now - lastAsk, !centreX.isNaN())

    private fun targetX(): Float = ((tiltX - centreX) / FULL_TILT).coerceIn(-1f, 1f)

    private fun targetY(): Float = ((tiltY - centreY) / FULL_TILT).coerceIn(-1f, 1f)

    private fun notifyFrame() {
        for (i in views.indices) views[i].get()?.invalidate()
        frameListeners.forEach { it() }
    }

    override fun onSensorChanged(event: SensorEvent) {
        // Animations turned off while the home screen holds the motion: nothing announces it, and a phone lying
        // still draws no frames, so each reading looks (a static read).
        if (homeHeld && SystemMotion.isReduced) {
            homeHeld = false
            homeHolders.clear()
            stop()
            return
        }
        SensorManager.getRotationMatrixFromVector(rotation, event.values)
        tiltX = sideTilt(rotation)
        tiltY = forwardTilt(rotation)
        val now = SystemClock.uptimeMillis()
        val seconds = if (lastEvent == 0L) 0f else ((now - lastEvent) / 1000f).coerceAtMost(0.2f)
        lastEvent = now
        val pull = (RECENTRE_PER_SECOND * seconds).coerceAtMost(1f)
        centreX = if (centreX.isNaN()) tiltX else centreX + (tiltX - centreX) * pull
        centreY = if (centreY.isNaN()) tiltY else centreY + (tiltY - centreY) * pull
        val far = !following(now) || abs(targetX() - shareX) > DEAD_BAND || abs(targetY() - shareY) > DEAD_BAND
        if (far || moving && !following(now)) schedule()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}

/** How long after the last ask the sensor stops. */
private const val IDLE_MS = 1_500L

/** How long after the last ask the layers still follow the tilt, before they glide back to rest. */
private const val FOLLOW_MS = 250L

/**
 * Whether the layers follow the tilt now: the sensor is read and its centre taken, and a clock asked a
 * moment ago ([sinceAsk] ms) or the home screen holds the motion ([MotionParallax.holdHome]).
 */
internal fun followsTilt(listening: Boolean, homeHeld: Boolean, sinceAsk: Long, centred: Boolean): Boolean =
    listening && centred && (homeHeld || sinceAsk < FOLLOW_MS)

/** Whether the sensor stays on: the home screen holds the motion, or a clock asked within the last [IDLE_MS], [sinceAsk] ms ago. */
internal fun keepsListening(homeHeld: Boolean, sinceAsk: Long): Boolean = homeHeld || sinceAsk < IDLE_MS

/**
 * How far the phone leans from side to side, in radians, right side down positive: the
 * angle between the screen's x axis and the horizontal, read from where "up" points in the
 * phone's frame (the rotation matrix's last row). `SensorManager.getOrientation`'s roll
 * was used before, but it locks up as the phone stands upright, as it is held to read the
 * lock screen: small leans swung it to its ends, and it wrapped through ±π.
 */
internal fun sideTilt(rotation: FloatArray): Float = asin((-rotation[6]).coerceIn(-1f, 1f))

/**
 * How far the phone leans back, its top away from the face, in radians: the angle of "up" within the
 * screen's y and z axes, 0 held upright and π/2 flat on its back. Read as an angle rather than an arcsine,
 * so it moves evenly through upright, where the phone is held to read the lock screen.
 */
internal fun forwardTilt(rotation: FloatArray): Float = atan2(rotation[8], rotation[7])
