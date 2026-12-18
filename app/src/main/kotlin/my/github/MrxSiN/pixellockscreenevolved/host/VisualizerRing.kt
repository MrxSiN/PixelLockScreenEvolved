package my.github.MrxSiN.pixellockscreenevolved.host

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Matrix
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.audiofx.Visualizer
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.FrameLayout

import kotlin.math.max
import kotlin.math.min

import my.github.MrxSiN.pixellockscreenevolved.core.AndroidLogger
import my.github.MrxSiN.pixellockscreenevolved.host.VisualizerLevels.Companion.ease
import my.github.MrxSiN.pixellockscreenevolved.host.VisualizerPainter.Companion.lerp

/**
 * The music visualizer on SystemUI's lock icon ([LockIconVisualizer]): a child of the icon's own view, drawn behind
 * its circle and glyph by [VisualizerPainter], centred where SystemUI stands the icon, on the fingerprint sensor,
 * and moved with it for burn-in on the always-on display. It takes no touches and is hidden from accessibility, so
 * the icon keeps its touch handling, its fingerprint area and what it says to TalkBack.
 *
 * While media plays (`AudioManager.isMusicActive`, heard through the playback callback) the visualizer grows out of
 * the icon and moves with the music. `Visualizer` follows the active media session when available and can fall
 * back to the output mix. The levels stay in this process, only drawn. Where chosen ([VisualizerMinimalIcon]) the
 * icon shrinks to its glyph meanwhile, still showing whether the phone is locked: its circle fades (transition
 * alpha) and the glyph shrinks (animation matrix), two properties SystemUI never sets, so nothing it animates is
 * fought over. A touch on the sensor or a face being looked for brings the full icon back at once, with a pulse;
 * success sends out a ripple and a failure shakes it ([UnlockSteps]), the music ducking out of the way meanwhile.
 * When playback stops, the setting goes off or the capture fails, it all eases back to the stock icon.
 *
 * Capture runs only while drawn on an awake screen: it starts from a draw and stops the moment the display dozes,
 * playback stops, the view leaves the window, or no draw has come for [STALE_MS]. It eases into a thin, dim outline
 * on the always-on display where chosen ([VisualizerAodSetting]). The settled outline stays still between the
 * minute shifts for burn-in ([AodBurnIn]), on top of SystemUI's own moves of the icon.
 *
 * The same view shows the charge ([ChargeEffects]) where chosen: the connection flowing in, the charging ring,
 * completion and disconnection, and a line of what SystemUI's own charging line leaves out, above it ([IndicationLine]). The music has the ring while it plays; the charge takes it back after.
 *
 * Anything this view throws is handed to [onFault] and the view takes itself off, putting the icon back as it was.
 */
@SuppressLint("ViewConstructor")
internal class VisualizerRing(
    context: Context,
    private val icon: ViewGroup,
    /** The icon's circle, which fades as the icon goes minimal, and around which the visualizer stands. */
    private val badge: View?,
    /** The icon's lock or fingerprint glyph, which shrinks as the icon goes minimal. */
    private val glyph: View?,
    /** SystemUI's indication area, for the charge's line above its own; null where this build lacks it. */
    indicationApi: IndicationLine.Api?,
    private val onFault: (Throwable) -> Unit,
) : View(context) {

    private val resolver = context.contentResolver
    private val audio = context.getSystemService(AudioManager::class.java)
    private val displays = context.getSystemService(DisplayManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val closers = mutableListOf<AutoCloseable>()
    private val unclipped = mutableListOf<Triple<ViewGroup, Boolean, Boolean>>()
    private val painter = VisualizerPainter(context)
    private val levels = VisualizerLevels()
    private val steps = UnlockSteps()
    private val shrink = Matrix()
    private val indication = indicationApi?.let { IndicationLine(it, this) }
    private val charge = ChargeEffects(context, ::invalidate) { text -> guarded { indication?.show(text) } }

    private var enabled = false
    private var minimalIcon = false
    private var onAod = true
    private var sensitivity = VisualizerStep.STOPS / 2
    private var smoothing = VisualizerStep.STOPS / 2
    private var playing = false
    private var dozing = false
    private var listening = false

    private var capture: Visualizer? = null
    private var playbackSession: Int? = null
    private var useOutputMix = false
    private var captureFailed = false
    private var retryCaptureAt = 0L
    private var spectrum: SpectrumBands? = null
    private var presence = 0f
    private var minimal = 0f
    private var shownMinimal = 0f
    private var lastFrame = 0L
    private var lastDrawn = 0L
    private var awakeRadius = 0f
    private var ambient = 0f
    private var ambientTarget = Float.NaN
    private val ambientAnimation = ValueAnimator().apply {
        interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
        addUpdateListener {
            ambient = it.animatedValue as Float
            invalidate()
        }
    }

    private val interactive = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = guarded { refresh() }
    }

    private val playback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) = guarded {
            refresh(configs)
            // A pause or skip can report an intermediate player list. Query it again after the change settles.
            main.removeCallbacks(recheck)
            main.postDelayed(recheck, RECHECK_MS)
        }
    }
    private val recheck = Runnable { guarded { refresh(settled = true) } }

    private val screen = object : DisplayManager.DisplayListener {
        override fun onDisplayChanged(displayId: Int) = guarded { if (displayId == display?.displayId) refresh() }
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
    }

    private val listener = object : Visualizer.OnDataCaptureListener {
        override fun onWaveFormDataCapture(visualizer: Visualizer, waveform: ByteArray, samplingRate: Int) = Unit

        override fun onFftDataCapture(visualizer: Visualizer, fft: ByteArray, samplingRate: Int) = guarded {
            if (visualizer !== capture) return@guarded
            if (SystemClock.uptimeMillis() - lastDrawn > STALE_MS) {
                // Not drawn for a while: covered or gone. The next draw starts it again.
                stopCapture()
                invalidate()
                return@guarded
            }
            val bands = spectrum ?: SpectrumBands(VisualizerPainter.BANDS, fft.size, samplingRate / 1000f).also { spectrum = it }
            bands.read(fft, VisualizerLevels.GAINS[sensitivity], levels.targets)
        }
    }

    /** Redraws on the always-on display at the turn of each minute, for burn-in ([AodBurnIn]). */
    private val minuteMove = Runnable { invalidate() }

    private val follow = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> guarded { fit() } }

    init {
        id = generateViewId()
        tag = TAG
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        isClickable = false
        isFocusable = false
    }

    /** Hears one step of fingerprint or face unlock; ahead of the music, as it plays. */
    fun onUnlockStep(step: UnlockStep) = guarded {
        steps.hear(step, SystemClock.uptimeMillis())
        if (presence > 0f || charge.ringShown) invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        guarded {
            icon.addOnLayoutChangeListener(follow)
            fit()
            // One observer for every setting of the visualizer and the charge; it reads them all at once.
            closers += observeSecureSettings(resolver, SETTING_PREFIXES) { guarded { readSettings() } }
            closers += AutoCloseable {
                listen(false)
                charge.detach()
                indication?.remove()
                removeCallbacks(minuteMove)
                icon.removeOnLayoutChangeListener(follow)
            }
        }
    }

    override fun onDetachedFromWindow() {
        ambientAnimation.cancel()
        ambientTarget = Float.NaN
        awakeRadius = 0f
        stopCapture()
        closers.forEach { runCatching(it::close) }
        closers.clear()
        super.onDetachedFromWindow()
    }

    private fun readSettings() {
        enabled = VisualizerSetting.isOn(resolver)
        minimalIcon = VisualizerMinimalIcon.isOn(resolver)
        onAod = VisualizerAodSetting.isOn(resolver)
        painter.read(resolver)
        sensitivity = VisualizerStep.SENSITIVITY.get(resolver)
        smoothing = VisualizerStep.SMOOTHING.get(resolver)
        charge.readSettings()
        // Nothing is listened for while both are off: a phone that never turns them on pays one settings observer.
        listen(enabled || charge.enabled)
        refresh()
    }

    /** Registers for playback and the screen's state while [on], and only then. */
    private fun listen(on: Boolean) {
        if (on == listening) return
        listening = on
        if (on) {
            audio.registerAudioPlaybackCallback(playback, main)
            displays.registerDisplayListener(screen, main)
            val filter = IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) }
            context.registerReceiver(interactive, filter, null, main, Context.RECEIVER_NOT_EXPORTED)
        } else {
            audio.unregisterAudioPlaybackCallback(playback)
            displays.unregisterDisplayListener(screen)
            context.unregisterReceiver(interactive)
            main.removeCallbacks(recheck)
        }
    }

    /** Reads what plays and how the screen stands, and stops capturing the moment it is not wanted. */
    private fun refresh(configs: List<AudioPlaybackConfiguration>? = null, settled: Boolean = false) {
        val wasPlaying = playing
        // Asked of the audio service only while the visualizer is on.
        playing = enabled && audio.isMusicActive
        if (playing && (!wasPlaying || configs != null || settled)) {
            val session = VisualizerPlaybackApi.activeSession(configs ?: audio.activePlaybackConfigurations)
            // During a skip the old player can stop before its replacement starts.
            // Keep the current source through that gap and use the settled list if necessary.
            if ((session != null || settled || !wasPlaying) && (session != playbackSession || !wasPlaying)) {
                stopCapture()
                playbackSession = session
                useOutputMix = false
                captureFailed = false
                retryCaptureAt = 0
            }
        }
        dozing = display?.state.let { it != null && it != Display.STATE_ON }
        val goingToSleep = !power.isInteractive
        updateAmbient(if (goingToSleep) 1f else 0f)
        if (!wanted() || dozing || goingToSleep || (settled && capture?.enabled == false)) stopCapture()
        if (!dozing) removeCallbacks(minuteMove)
        charge.screen(dozing)
        invalidate()
    }

    /** Wakefulness changes can announce the transition before the display switches to or from doze. */
    private fun updateAmbient(target: Float) {
        if (ambientTarget.isNaN() || !wanted() || (!onAod && presence == 0f)) {
            ambientAnimation.cancel()
            ambient = target
        } else if (target != ambientTarget) {
            ambientAnimation.cancel()
            ambientAnimation.setFloatValues(ambient, target)
            ambientAnimation.duration = AOD_MORPH_MS
            ambientAnimation.start()
        }
        ambientTarget = target
    }

    private fun wanted() = enabled && playing && !captureFailed

    /** Sizes the view to the icon, room all round for a ripple and either side for a row, and lets it draw past the icon. */
    private fun fit() {
        val side = max(icon.width, icon.height)
        if (side == 0) return
        val wide = side * WIDE_ROOM
        val tall = side * ROOM
        val params = layoutParams as? FrameLayout.LayoutParams
        if (params == null || params.width != wide || params.height != tall) {
            layoutParams = FrameLayout.LayoutParams(wide, tall, Gravity.CENTER)
        }
        // Each holder smaller than the view would clip it to its own bounds; only those are opened, and put back on dispose.
        if (unclipped.isNotEmpty()) return
        var child: View = this
        var parent: ViewGroup? = icon
        while (parent != null && (child === this || child.width < wide || child.height < tall)) {
            unclipped += Triple(parent, parent.clipChildren, parent.clipToPadding)
            parent.clipChildren = false
            parent.clipToPadding = false
            child = parent
            parent = parent.parent as? ViewGroup
        }
    }

    /** Takes the visualizer off the icon for good, putting back all it changed: the stock icon. */
    fun dispose() {
        stopCapture()
        morphIcon(0f)
        unclipped.forEach { (group, children, padding) ->
            group.clipChildren = children
            group.clipToPadding = padding
        }
        unclipped.clear()
        indication?.remove()
        (parent as? ViewGroup)?.removeView(this)
    }

    private fun startCapture(now: Long) {
        var opened: Visualizer? = null
        val session = if (useOutputMix) OUTPUT_MIX_SESSION else playbackSession ?: OUTPUT_MIX_SESSION
        try {
            // A longer window resolves kick and bass frequencies in the output mix.
            val captureSize = Visualizer.getCaptureSizeRange().last()
            opened = Visualizer(session)
            if (opened.enabled) {
                // An equalizer or Now Playing can already hold this effect.
                opened.release()
                retryCapture(now)
                return
            }
            check(opened.setCaptureSize(captureSize) == Visualizer.SUCCESS) { "capture size refused" }
            // Keep the difference in level between a hit and the audio around it.
            check(opened.setScalingMode(Visualizer.SCALING_MODE_AS_PLAYED) == Visualizer.SUCCESS) { "scaling mode refused" }
            check(opened.setDataCaptureListener(listener, Visualizer.getMaxCaptureRate(), false, true) == Visualizer.SUCCESS) { "listener refused" }
            check(opened.setEnabled(true) == Visualizer.SUCCESS && opened.enabled) { "capture refused" }
            capture = opened
            AndroidLogger.info(if (session == OUTPUT_MIX_SESSION) "Music visualizer capturing the output mix" else "Music visualizer capturing the media session")
        } catch (error: Exception) {
            runCatching { opened?.release() }
            if (session != OUTPUT_MIX_SESSION) {
                useOutputMix = true
                retryCapture(now)
                AndroidLogger.warn("Music visualizer could not capture the media session; trying the output mix", error)
            } else {
                captureFailed = true
                AndroidLogger.warn("Music visualizer could not capture the output; the lock icon stays as it is", error)
            }
        }
    }

    private fun retryCapture(now: Long) {
        retryCaptureAt = now + RECHECK_MS
        postInvalidateDelayed(RECHECK_MS)
    }

    private fun stopCapture() {
        val open = capture ?: return
        capture = null
        spectrum = null
        runCatching { open.setEnabled(false) }
        runCatching { open.release() }
        levels.targets.fill(0f)
        AndroidLogger.info("Music visualizer stopped capturing")
    }

    override fun onDraw(canvas: Canvas) {
        if (BeforeEachDraw.retired) {
            // Replaced by a hot reload: the new code puts its own on the icon.
            post { dispose() }
            return
        }
        try {
            frame(canvas)
        } catch (error: Throwable) {
            post { dispose() }
            onFault(error)
        }
    }

    private fun frame(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        lastDrawn = now
        val dt = VisualizerLevels.frameStep(now, lastFrame)
        lastFrame = now
        val awake = !dozing && ambientTarget == 0f
        if (wanted() && awake && capture == null && now >= retryCaptureAt) startCapture(now)

        val showAmbient = onAod && (ambient > 0f || ambientTarget == 1f)
        val target = if (wanted() && (showAmbient || capture != null)) 1f else 0f
        val still = dozing && !ambientAnimation.isRunning
        presence = if (still) target else VisualizerLevels.arrive(presence, target, dt)
        val duck = if (awake) steps.duck(now) else 0f
        // The full icon back as an unlock step starts, eased rather than snapped, minimal again once it is over.
        val wantMinimal = if (minimalIcon) target * (1f - duck) else 0f
        minimal = if (still) wantMinimal else ease(minimal, wantMinimal, dt, VisualizerPainter.MORPH_MS)
        val moving = awake && levels.step(dt, smoothing, if (awake) steps.quiet(now) else 0f)
        morphIcon(minimal * presence)

        val cx = width / 2f
        val cy = height / 2f
        val aodRadius = min(icon.width, icon.height) / 2f * ICON_SHARE
        val badgeRadius = badge?.takeIf { !dozing && it.visibility == VISIBLE && it.width > 0 }
            ?.let { min(it.width, it.height) / 2f * it.scaleX }
        if (awake && badgeRadius != null && badgeRadius > 0f) awakeRadius = badgeRadius
        val radius = badgeRadius ?: aodRadius
        val musicOwnsIcon = target > 0f || presence > 0f
        val burnIn = if (musicOwnsIcon) ambient else if (dozing && charge.onAodNow) 1f else 0f
        if (burnIn > 0f) burnInShift(canvas, cx, cy, radius, burnIn)
        if (presence > 0f) {
            val fromRadius = if (ambient > 0f && awakeRadius > 0f) awakeRadius else radius
            steps.apply(painter, now)
            painter.draw(canvas, cx, cy, lerp(fromRadius, aodRadius, ambient), cx, levels, presence, minimal, ambient)
        }
        // The charging ring has the icon: the unlock steps play round it as they do round the music.
        val stepsOnCharge = awake && !musicOwnsIcon && charge.ringShown
        if (stepsOnCharge) steps.apply(painter, now)
        val burst = if (stepsOnCharge) VisualizerPainter.burstSeconds(painter.ripple) else -1f
        val charging = charge.draw(canvas, cx, cy, radius, now, dt, music = musicOwnsIcon, burst = burst)
        if (stepsOnCharge) painter.drawSteps(canvas, cx, cy, radius, charge.ringRadius(radius))
        if (burnIn > 0f) canvas.restore()
        val settled = presence == target && minimal == wantMinimal && capture == null && !moving && !steps.active(now) && !charging
        if (!dozing && !settled) postInvalidateOnAnimation()
    }

    /**
     * Moves what is drawn on the always-on display for this minute ([AodBurnIn]): turned and resized round the sensor,
     * or slid sideways for rows, and asks to be drawn again at the next minute. SystemUI's own burn-in moves of the
     * icon come on top, as this view moves with it.
     */
    private fun burnInShift(canvas: Canvas, cx: Float, cy: Float, radius: Float, fraction: Float) {
        val nowMs = System.currentTimeMillis()
        val minutes = nowMs / AodBurnIn.MINUTE_MS
        val density = resources.displayMetrics.density
        canvas.save()
        if (presence > 0f && painter.layout == VisualizerLayout.HORIZONTAL) {
            canvas.translate(AodBurnIn.slide(minutes) * density * fraction, 0f)
        } else {
            canvas.rotate(AodBurnIn.turn(minutes) * fraction, cx, cy)
            val scale = 1f + AodBurnIn.grow(minutes) * density * fraction / radius.coerceAtLeast(1f)
            canvas.scale(scale, scale, cx, cy)
        }
        if (dozing && fraction == 1f) {
            removeCallbacks(minuteMove)
            postDelayed(minuteMove, AodBurnIn.untilNextMinute(nowMs))
        }
    }

    /** Fades the icon's circle and shrinks its glyph by [amount], 0 the stock icon; only what changed is written. */
    private fun morphIcon(amount: Float) {
        if (amount == shownMinimal) return
        shownMinimal = amount
        badge?.transitionAlpha = 1f - amount
        glyph?.let { mark ->
            if (amount == 0f) {
                mark.animationMatrix = null
            } else {
                val scale = lerp(1f, VisualizerPainter.GLYPH_SCALE, amount)
                shrink.setScale(scale, scale, mark.width / 2f, mark.height / 2f)
                mark.animationMatrix = shrink
            }
        }
    }

    /** Calls [body], handing anything it throws to [onFault] and taking the visualizer off, so SystemUI never sees it. */
    private inline fun guarded(body: () -> Unit) {
        try {
            body()
        } catch (error: Throwable) {
            main.post { dispose() }
            onFault(error)
        }
    }

    companion object {
        /** Marks the visualizer on the icon, this code's or one a hot reload replaced. */
        const val TAG = "pixel_lock_screen_evolved_visualizer"

        private const val ROOM = 3
        private const val WIDE_ROOM = 5
        private const val STALE_MS = 1000L
        private const val AOD_MORPH_MS = 380L
        private const val OUTPUT_MIX_SESSION = 0
        private const val RECHECK_MS = 800L
        private const val ICON_SHARE = 0.62f

        /** Every setting of the visualizer and the charge starts with one of these. */
        private val SETTING_PREFIXES = arrayOf("pixel_lock_screen_evolved_visualizer", "pixel_lock_screen_evolved_charging")
    }
}
