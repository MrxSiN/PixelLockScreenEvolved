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
 * the icon and moves with the music, heard as it is played and never through the microphone ([PlaybackCapture]). The
 * levels stay in this process, only drawn. Where chosen ([VisualizerMinimalIcon]) the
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
 * The same view shows the charge ([ChargeEffects]) where chosen: energy flowing in, completion and disconnection
 * (on the always-on display through [ChargeStage], as the icon may be hidden there), and a line of what SystemUI's own charging line leaves out, above it ([IndicationLine]). While music plays too, it parts round the charge and closes in again after ([ChargeEffects.part]).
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
    private val charge = ChargeEffects(
        context,
        invalidate = { invalidate(); showStage() },
        words = { text -> guarded { indication?.show(text) } },
        guard = { body -> guarded(body) },
    )

    private var stage: ChargeStage? = null
    private var stageFrame = 0L
    private val at = IntArray(2)

    /** Whether the always-on display is up or coming up. */
    private var asleep = false

    /** Whether SystemUI hides the icon, and this view with it, as on the always-on display of a phone that is unlocked. */
    private var iconHidden = false

    private var enabled = false
    private var minimalIcon = false
    private var onAod = true
    private var sensitivity = VisualizerStep.STOPS / 2
    private var smoothing = VisualizerStep.STOPS / 2
    private var playing = false
    private var dozing = false
    private var listening = false

    private var capture: PlaybackCapture? = null
    private var captureFailed = false
    private var presence = 0f

    /** How far the drawing has gone over from the still outline to what is heard. */
    private var heard = 0f
    private var minimal = 0f
    private var shownMinimal = 0f
    private var lastFrame = 0L
    private var awakeRadius = 0f
    private var ambient = 0f
    private var ambientTarget = Float.NaN

    /** When, on the uptime clock, the lock screen has settled after a wake and the music may be listened to. */
    private var hearFrom = 0L
    private val ambientAnimation = ValueAnimator().apply {
        interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
        addUpdateListener {
            ambient = it.animatedValue as Float
            redraw()
        }
    }

    private val interactive = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = guarded { refresh() }
    }

    private val playback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) = guarded {
            refresh()
            // A pause or skip can report an intermediate player list. Query it again after the change settles.
            main.removeCallbacks(recheck)
            main.postDelayed(recheck, RECHECK_MS)
        }
    }
    private val recheck = Runnable { guarded { refresh() } }

    private val screen = object : DisplayManager.DisplayListener {
        override fun onDisplayChanged(displayId: Int) = guarded { if (displayId == display?.displayId) refresh() }
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
    }

    /** Redraws on the always-on display at the turn of each minute, for burn-in ([AodBurnIn]). */
    private val minuteMove = Runnable {
        invalidate()
        stage?.invalidate()
    }

    private val follow = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> guarded { fit() } }

    init {
        id = generateViewId()
        tag = TAG
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        isClickable = false
        isFocusable = false
        // SystemUI hides the icon a tenth of a second before the screen is told to be off (MEASURED on a Pixel 8 Pro).
        BeforeEachDraw.follow(this) {
            if (listening) guarded {
                val hidden = isIconHidden()
                if (hidden != iconHidden) {
                    iconHidden = hidden
                    refresh()
                }
            }
        }
    }

    private fun isIconHidden(): Boolean {
        var view: View? = icon
        while (view != null) {
            if (view.visibility != VISIBLE || view.alpha == 0f) return true
            view = view.parent as? View
        }
        return false
    }

    /** Whether the stage draws the music, as the icon it stands round is hidden; still so while the stage fades as the screen wakes. */
    private var musicOnStage = false

    private fun redraw() {
        postInvalidateOnAnimation()
        if (musicOnStage) stage?.postInvalidateOnAnimation()
    }

    /** Hears one step of fingerprint or face unlock; ahead of the music, as it plays. */
    fun onUnlockStep(step: UnlockStep) = guarded {
        steps.hear(step, SystemClock.uptimeMillis())
        if (presence > 0f || charge.hasIcon) invalidate()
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
                stage?.dispose()
                stage = null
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
    private fun refresh() {
        val wasPlaying = playing
        // Asked of the audio service only while the visualizer is on.
        playing = enabled && audio.isMusicActive
        if (playing && !wasPlaying) captureFailed = false
        dozing = display?.state.let { it != null && it != Display.STATE_ON }
        val goingToSleep = !power.isInteractive
        updateAmbient(if (goingToSleep) 1f else 0f)
        if (!wanted() || dozing || goingToSleep) stopCapture()
        if (!dozing) removeCallbacks(minuteMove)
        // By wakefulness: the display stays fully on for seconds after the always-on display is up (MEASURED: 4 s).
        asleep = dozing || goingToSleep
        charge.screen(asleep, music = wanted() && (!asleep || onAod))
        invalidate()
        showStage()
    }

    /** Shows the charge, and the music where the icon is hidden, on the always-on display, or takes them off; the view for it is made the first time it is needed. */
    private fun showStage() {
        if (BeforeEachDraw.retired) {
            // Replaced by a hot reload, and hidden, so no draw has told it: the stage is the new code's.
            main.post { dispose() }
            return
        }
        // Off altogether rather than dozing: nothing is seen, so nothing is drawn.
        val on = asleep && (charge.onAodNow || iconHidden && onAod && wanted()) && display?.state != Display.STATE_OFF
        if (on && stage == null) stage = (rootView as? ViewGroup)?.let { root -> ChargeStage(root) { guarded { stageFrame(it) } } }
        if (on) musicOnStage = iconHidden
        // Where SystemUI fades a hidden icon in again, the stage fades over to it.
        stage?.show(on, atOnce = if (on) charge.showing || iconHidden && presence > 0f else charge.showing && !iconHidden)
        if (on) stage?.invalidate()
    }

    /** One frame of the charge on the always-on display, in the window's own coordinates, round where the icon stands. */
    private fun stageFrame(canvas: Canvas) {
        val view = stage ?: return
        if (BeforeEachDraw.retired) {
            view.post { view.dispose() }
            return
        }
        val now = SystemClock.uptimeMillis()
        val dt = VisualizerLevels.frameStep(now, stageFrame)
        stageFrame = now
        icon.getLocationInWindow(at)
        val cx = at[0] + icon.width / 2f
        val cy = at[1] + icon.height / 2f
        val radius = iconRadius()
        if (radius <= 0f) return
        if (musicOnStage) frame(canvas, cx, cy)
        // Eases from where the lock icon drew it a moment ago.
        val dozed = charge.dozed(now)
        burnInShift(canvas, cx, cy, radius, dozed)
        val moving = charge.drawAod(canvas, cx, cy, chargeRadius(dozed), now, dt)
        canvas.restore()
        if (moving || asleep && dozed < 1f) view.postInvalidateOnAnimation()
        // An event is over: the music closes in again.
        if (!moving && presence > 0f && !musicOnStage) invalidate()
    }

    private fun iconRadius() = min(icon.width, icon.height) / 2f

    /** The circle the charge stands round, [dozed] of the way from the awake icon's to the always-on display's. */
    private fun chargeRadius(dozed: Float) = if (awakeRadius > 0f) lerp(awakeRadius, iconRadius(), dozed) else iconRadius()

    /** Wakefulness changes can announce the transition before the display switches to or from doze. */
    private fun updateAmbient(target: Float) {
        if (ambientTarget.isNaN() || !wanted()) {
            ambientAnimation.cancel()
            ambient = target
        } else if (target != ambientTarget) {
            ambientAnimation.cancel()
            ambientAnimation.setFloatValues(ambient, target)
            ambientAnimation.duration = AOD_MORPH_MS
            hearFrom = SystemClock.uptimeMillis() + WAKE_MS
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
        stage?.dispose()
        stage = null
        (parent as? ViewGroup)?.removeView(this)
    }

    /** The newest levels of what plays into [levels], opening the capture where it is not, or giving up on one that failed. */
    private fun hear() {
        val open = capture?.takeIf { it.isOpen || it.failed }
            ?: PlaybackCapture(context, VisualizerPainter.BANDS, VisualizerLevels.GAINS[sensitivity]).also { capture = it }
        if (open.failed) {
            stopCapture()
            captureFailed = true
            // The charge may have the icon after all.
            main.post(recheck)
        } else {
            open.gain = VisualizerLevels.GAINS[sensitivity]
            open.read(levels.targets)
        }
    }

    private fun stopCapture() {
        capture?.close() ?: return
        capture = null
        levels.targets.fill(0f)
    }

    override fun onDraw(canvas: Canvas) {
        if (BeforeEachDraw.retired) {
            // Replaced by a hot reload: the new code puts its own on the icon.
            post { dispose() }
            return
        }
        try {
            // Hidden with the icon, it is drawn on the stage instead.
            if (!asleep || !iconHidden) frame(canvas, width / 2f, height / 2f)
        } catch (error: Throwable) {
            post { dispose() }
            onFault(error)
        }
    }

    /** One frame round the icon centred on ([cx], [cy]) of [canvas]. */
    private fun frame(canvas: Canvas, cx: Float, cy: Float) {
        val now = SystemClock.uptimeMillis()
        val dt = VisualizerLevels.frameStep(now, lastFrame)
        lastFrame = now
        val awake = !dozing && ambientTarget == 0f
        // Not before the wake animation is over: opening the capture costs the audio server and SystemUI frames of it.
        val waiting = wanted() && awake && (ambient > 0f || now < hearFrom)
        if (wanted() && awake && !waiting) hear()
        heard = when {
            ambient == 1f || presence == 0f -> 0f
            capture?.hearing == true -> min(1f, heard + dt / HEARD_MS)
            awake && wanted() -> max(0f, heard - dt / HEARD_MS)
            else -> heard
        }

        val showAmbient = onAod && (ambient > 0f || ambientTarget == 1f)
        val target = if (wanted() && (showAmbient || onAod && waiting || capture != null)) 1f else 0f
        presence = VisualizerLevels.arrive(presence, target, dt)
        charge.part(now, dt, presence)
        val duck = if (awake) steps.duck(now) else 0f
        // The full icon back as an unlock step starts, eased rather than snapped, minimal again once it is over.
        val wantMinimal = if (minimalIcon) target * (1f - duck) else 0f
        minimal = ease(minimal, wantMinimal, dt, VisualizerPainter.MORPH_MS)
        val moving = awake && levels.step(dt, smoothing, if (awake) steps.quiet(now) else 0f)
        morphIcon(minimal * presence)

        val aodRadius = iconRadius() * ICON_SHARE
        val badgeRadius = badge?.takeIf { !dozing && it.visibility == VISIBLE && it.width > 0 }
            ?.let { min(it.width, it.height) / 2f * it.scaleX }
        if (awake && badgeRadius != null && badgeRadius > 0f) awakeRadius = badgeRadius
        val radius = badgeRadius ?: aodRadius
        if (presence > 0f) {
            if (ambient > 0f) burnInShift(canvas, cx, cy, radius, ambient, rows = painter.layout == VisualizerLayout.HORIZONTAL)
            painter.room = charge.room
            painter.taken = charge.taken(chargeRadius(charge.dozed(now)))
            val fromRadius = if (ambient > 0f && awakeRadius > 0f) awakeRadius else radius
            steps.apply(painter, now)
            painter.draw(canvas, cx, cy, lerp(fromRadius, aodRadius, ambient), width / 2f, levels, presence, minimal, ambient, heard)
            if (ambient > 0f) canvas.restore()
        }
        // Without music, the unlock steps play round the charge as they do round the music.
        val stepsOnCharge = awake && presence == 0f && charge.hasIcon
        if (stepsOnCharge) steps.apply(painter, now)
        val burst = if (awake && (presence > 0f || stepsOnCharge)) VisualizerPainter.burstSeconds(painter.ripple) else -1f
        val burnIn = if (charge.showing) charge.dozed(now) else 0f
        if (burnIn > 0f) burnInShift(canvas, cx, cy, radius, burnIn)
        val charging = charge.draw(canvas, cx, cy, radius, now, dt, bare = shownMinimal > 0f, burst = burst)
        if (burnIn > 0f) canvas.restore()
        if (stepsOnCharge) painter.drawSteps(canvas, cx, cy, radius, charge.coreRadius(radius))
        val easing = presence != target || minimal != wantMinimal || charge.parting
        // The charge on the always-on display draws in as the music comes.
        if (easing && asleep) stage?.invalidate()
        if (easing || charging || !dozing && (capture != null || waiting || moving || steps.active(now))) redraw()
    }

    /**
     * Moves what is drawn on the always-on display for this minute ([AodBurnIn]): turned and resized round the sensor,
     * or slid sideways for rows, and asks to be drawn again at the next minute. SystemUI's own burn-in moves of the
     * icon come on top, as this view moves with it.
     */
    private fun burnInShift(canvas: Canvas, cx: Float, cy: Float, radius: Float, fraction: Float, rows: Boolean = false) {
        val nowMs = System.currentTimeMillis()
        val minutes = nowMs / AodBurnIn.MINUTE_MS
        val density = resources.displayMetrics.density
        canvas.save()
        if (rows) {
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
        private const val AOD_MORPH_MS = 380L
        private const val WAKE_MS = 700L
        private const val RECHECK_MS = 800L

        /** How long the still outline takes to come alive once the music is heard. */
        private const val HEARD_MS = 350f
        private const val ICON_SHARE = 0.62f

        /** Every setting of the visualizer and the charge starts with one of these. */
        private val SETTING_PREFIXES = arrayOf("pixel_lock_screen_evolved_visualizer", "pixel_lock_screen_evolved_charging")
    }
}
