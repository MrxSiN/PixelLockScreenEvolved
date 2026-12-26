package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.Context
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock

import kotlin.math.max
import kotlin.math.min

import my.github.MrxSiN.pixellockscreenevolved.motion.SystemMotion

/**
 * The charge on the lock screen: what [ChargeWatcher] reads, told as events ([ChargeAct]) drawn by [ChargePainter]
 * where [ChargeShow] says they stand. Between events nothing is drawn on an awake screen: plugging in, reaching the
 * goal, a warning and unplugging each play once, waking shows the charge once, and while power flows a small sip
 * comes by now and then. While music plays, the music parts round it ([part]): it moves out as an event is to begin,
 * the charge draws in closer than on its own, and the music closes in again once the event is over.
 *
 * Awake, [VisualizerRing] draws it behind the lock icon ([draw]). On the always-on display SystemUI may hide the icon
 * and all its children, so [ChargeStage] draws it there ([drawAod]), where chosen ([ChargingAodSetting]): the events
 * dimmed, and between them a still outline at the level.
 *
 * What SystemUI's own charging line does not say goes in one more line just above it, in [words] ([IndicationLine]),
 * on the lock screen and the always-on display alike.
 *
 * Power: frames run only while an event plays; between sips one delayed message waits; the watts are read once a
 * second only while plugged in on an awake screen ([ChargeWatcher.live]).
 */
internal class ChargeEffects(
    private val context: Context,
    private val invalidate: () -> Unit,
    /** Shows the line above SystemUI's own charging line, or takes it away where null. */
    private val words: (String?) -> Unit,
    /** Runs what SystemUI calls here by itself, keeping anything it throws from SystemUI. */
    private val guard: (() -> Unit) -> Unit,
) {

    private val resolver = context.contentResolver
    private val main = Handler(Looper.getMainLooper())
    // Made the first time the effects are turned on: nothing of them is built for a phone that never uses them.
    private val painter by lazy(LazyThreadSafetyMode.NONE) { ChargePainter(context) }
    private var made: ChargeWatcher? = null
    private val watcher: ChargeWatcher get() = made ?: ChargeWatcher(context) { new, usb -> guard { onChange(new, usb) } }.also { made = it }

    /** Keeps the processor up while an event plays on the always-on display, which may otherwise sleep between frames. */
    private val wake by lazy(LazyThreadSafetyMode.NONE) {
        context.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_TAG).apply { setReferenceCounted(false) }
    }

    /** Whether the effects are on, so the view knows to listen for the screen. */
    var enabled = false
        private set
    private var details: Set<ChargeDetail> = ChargeDetail.entries.toSet()
    private var onAod = true
    private var dozing = false
    private var music = false
    private var primed = false

    private var state = ChargeState.UNPLUGGED
    private var leaving = ChargeState.UNPLUGGED

    private val pacer = ChargeLinePacer(LINE_MS)
    private var said: String? = null

    /** The event playing. One nobody drew, as over an app, is over all the same once its time is up. */
    private var act = ChargeAct.NONE
        get() {
            if (field != ChargeAct.NONE && SystemClock.uptimeMillis() - actAt >= field.ms) field = ChargeAct.NONE
            return field
        }
    private var actAt = 0L
    private val pose = ChargePose()

    /** Where the shape stood when something else began, eased over from [heldAt]; and whether the act found it out. */
    private val held = ChargePose()
    private var heldAt = NEVER
    private var already = false

    /** Whether the act took over from the always-on display's resting outline, which it fades from. */
    private var fromRest = false

    /** When the screen last went to or from the always-on display. */
    private var dozeAt = NEVER

    private val beat = Runnable { guard { if (canSip()) play(ChargeAct.SIP) } }

    fun readSettings() {
        enabled = ChargingEffectsSetting.isOn(resolver)
        details = ChargeDetail.shown(resolver)
        onAod = ChargingAodSetting.isOn(resolver)
        if (enabled) {
            watcher.start()
            say(pacer.line(state, watcher.usb, details, SystemClock.uptimeMillis(), force = true))
            keepLive()
        } else {
            detach()
        }
        invalidate()
    }

    /** Hears the screen go to the always-on display or wake, and whether [music] shows there. */
    fun screen(dozing: Boolean, music: Boolean) {
        this.music = music
        if (dozing != this.dozing) {
            val now = SystemClock.uptimeMillis()
            // The act goes on over there, from where it stands here.
            if (step(now)) hold(now)
            this.dozing = dozing
            dozeAt = now
            if (!dozing && primed) greet()
        }
        keepLive()
    }

    /** Whether the always-on display shows the charge now. */
    val onAodNow: Boolean get() = enabled && onAod && (state.plugged || act != ChargeAct.NONE)

    /** Whether an act is on screen, not one still to begin. */
    val showing: Boolean get() = playing && SystemClock.uptimeMillis() >= actAt

    /** How far the charge has gone over to the always-on display at [now], 0 awake to 1. */
    fun dozed(now: Long): Float = ChargeShow.smooth((now - dozeAt) / ChargeShow.EASE_MS).let { if (dozing) it else 1f - it }

    fun detach() {
        made?.stop()
        primed = false
        state = ChargeState.UNPLUGGED
        stopAct()
        pacer.clear()
        say(null)
    }

    private fun onChange(new: ChargeState, usb: UsbLink) {
        val old = state
        val first = !primed
        primed = true
        val resting = dozing && onAod && old.plugged && !playing
        state = new
        when {
            // The first reading is how things already stand; only changes after it play.
            first -> if (!dozing) greet()
            !old.plugged && new.plugged -> play(ChargeAct.CONNECT)
            old.plugged && !new.plugged -> {
                leaving = old
                play(ChargeAct.DISCONNECT, resting = resting)
            }
            !new.plugged -> Unit
            new.warning?.severe == true && new.warning != old.warning -> play(ChargeAct.WARN, resting = resting)
            // Filled, or filled as far as the battery's protection lets it; not in the middle of plugging in, which shows it full already.
            !old.done && new.done && act != ChargeAct.CONNECT -> play(ChargeAct.DONE, resting = resting)
            // Turned on while plugged in, often by SystemUI's button on this very screen: it arrives as a charger does.
            old.source != ChargeSource.EXTREME && new.source == ChargeSource.EXTREME && new.flowing -> {
                // As the charger itself still arrives, that turns into this.
                if (act != ChargeAct.CONNECT || SystemClock.uptimeMillis() - actAt > ChargeShow.IMPACT_MS) play(ChargeAct.CONNECT, resting = resting)
            }
            old.flowing != new.flowing -> rest()
        }
        say(pacer.line(new, usb, details, SystemClock.uptimeMillis()))
        keepLive()
        invalidate()
    }

    /** Shows the charge once as the lock screen comes up; plugging in is what woke it if it only just happened, so that starts over. */
    private fun greet() {
        val now = SystemClock.uptimeMillis()
        when {
            !enabled || !state.plugged -> Unit
            // Out already, on the always-on display: it goes on.
            step(now) && pose.core > 0f -> Unit
            act == ChargeAct.CONNECT -> play(ChargeAct.CONNECT, now + WAKE_MS)
            playing -> Unit
            state.flowing -> play(ChargeAct.SIP, now + WAKE_MS)
            else -> play(ChargeAct.GLANCE, now + WAKE_MS)
        }
    }

    private fun play(next: ChargeAct, at: Long = SystemClock.uptimeMillis(), resting: Boolean = false) {
        if (!enabled) return
        // Goes on from a shape that is out rather than starting over from behind the icon.
        already = resting || step(at) && pose.core > 0f
        // The music makes way first.
        val start = if (music && !already && parted < 1f) max(at, SystemClock.uptimeMillis() + PART_MS) else at
        fromRest = resting
        if (resting) {
            held.clear()
            held.core = 1f
            heldAt = at
        } else if (already) {
            hold(at)
        } else {
            heldAt = NEVER
        }
        act = next
        actAt = start
        if (dozing && onAod) wake.acquire(next.ms + start - at + PART_MS)
        rest()
        invalidate()
    }

    private fun hold(now: Long) {
        held.set(pose)
        heldAt = now
    }

    private fun stopAct() {
        act = ChargeAct.NONE
        main.removeCallbacks(beat)
    }

    /** Whether an event plays now. */
    val playing: Boolean get() = act != ChargeAct.NONE

    private fun canSip() = enabled && !dozing && act == ChargeAct.NONE && state.flowing && !SystemMotion.isReduced

    /** Waits for the next sip, after any event playing; nothing runs meanwhile. */
    private fun rest() {
        main.removeCallbacks(beat)
        if (!enabled || dozing || !state.flowing || SystemMotion.isReduced) return
        val left = if (playing) actAt + act.ms - SystemClock.uptimeMillis() else 0L
        main.postDelayed(beat, left + ChargeShow.beatGap(state.watts))
    }

    /** Hands [line] to [words] where it changed ([ChargeLinePacer] decides when it may). */
    private fun say(line: String?) {
        if (line == said) return
        said = line
        words(line?.let(ChargeText::wrappable))
    }

    private fun keepLive() {
        if (enabled) watcher.live = !dozing && state.plugged
    }

    /**
     * Draws the charge round an awake icon at ([cx], [cy]) whose visible circle ends at [inner],
     * [burst] seconds into an unlock's burst, [bare] where that circle has faded for the music. True while anything moves.
     */
    fun draw(canvas: Canvas, cx: Float, cy: Float, inner: Float, now: Long, dt: Float, bare: Boolean, burst: Float = -1f): Boolean {
        if (!enabled || dozing && (onAod || dozed(now) >= 1f) || !step(now)) return false
        // Clear of the icon while its circle, which hides the shape, comes and goes.
        // Fades with the screen where the always-on display is not to show it, and comes from its strength there.
        val lit = if (onAod) VisualizerPainter.lerp(1f, AOD_STRENGTH, dozed(now)) else 1f - dozed(now)
        // An unlock throws the shape out with the music visualizer's burst, gone as it flies.
        val grown = inner * VisualizerPainter.burstThrow(burst)
        painter.draw(canvas, cx, cy, inner, shownState(), pose, clock(now), dt, lit * VisualizerPainter.burstLeft(burst), grown, hollow = bare || dozed(now) > 0f)
        return true
    }

    /** Draws the charge on the always-on display, as [draw]; there is no circle there to stand behind, so it keeps clear of the icon. */
    fun drawAod(canvas: Canvas, cx: Float, cy: Float, inner: Float, now: Long, dt: Float): Boolean {
        if (!onAodNow) return false
        val moving = step(now)
        if (!moving) {
            if (state.plugged) painter.rest(canvas, cx, cy, inner, state, 1f)
            return false
        }
        // The outline gives way to an event's shape where the two stand alike, and the shape to it again as it settles.
        val event = (if (fromRest) ChargeShow.smooth((now - actAt) / ChargeShow.EASE_MS) else 1f) * (1f - pose.settled)
        val strength = VisualizerPainter.lerp(1f, AOD_STRENGTH, dozed(now)) * event
        painter.draw(canvas, cx, cy, inner, shownState(), pose, clock(now), dt, strength, 0f, hollow = true)
        if (fromRest || pose.settled > 0f) painter.rest(canvas, cx, cy, inner, shownState(), 1f - event, pose)
        return true
    }

    /**
     * Moves how far the music has parted for the charge by [dt] ms, and has the charge draw in as far as the music has
     * come, [presence] 0 to 1. The music stays apart while an event plays or is about to, and round the resting outline.
     */
    fun part(now: Long, dt: Float, presence: Float) {
        val here = enabled && if (dozing && onAod) onAodNow else playing && dozed(now) < 1f
        val step = if (SystemMotion.isReduced) 1f else dt / PART_MS
        parted = if (here) min(1f, parted + step) else max(0f, parted - step)
        // Nothing of the charge is out before the music has parted, so it draws in unseen.
        if (enabled) painter.snug = ChargeShow.smooth(presence)
    }

    /** How far the music has parted, 0 to 1, and whether it is on its way there or back. */
    private var parted = 0f
    val room: Float get() = ChargeShow.smooth(parted)
    val parting: Boolean get() = parted > 0f && parted < 1f

    /** As far as the charge reaches from the centre of an icon whose visible circle ends at [inner]. */
    fun taken(inner: Float): Float = if (enabled) painter.taken(inner) else inner

    /** Moves [pose] to [now]; false where no event plays. */
    private fun step(now: Long): Boolean {
        val playing = act
        if (playing == ChargeAct.NONE) return false
        val still = SystemMotion.isReduced
        ChargeShow.pose(playing, (now - actAt).toFloat(), still, pose, already, rests = dozing && onAod)
        val eased = (now - heldAt) / ChargeShow.EASE_MS
        if (eased < 1f && !still && now >= actAt) pose.easeFrom(held, ChargeShow.smooth(eased))
        return true
    }

    /** A running time for the waves, which go on from one act to the next. */
    private fun clock(now: Long): Float = (now % CLOCK_MS).toFloat()

    private fun shownState() = if (act == ChargeAct.DISCONNECT) leaving else state

    /** Whether the charge has the icon now, awake, for the unlock steps to play round it. */
    val hasIcon: Boolean get() = enabled && state.plugged && !dozing

    /** The radius the unlock steps play at round an icon whose visible circle ends at [inner]. */
    fun coreRadius(inner: Float): Float = painter.coreRadius(inner)

    private companion object {
        /** How often the line's figures may change while it stays up, in ms. */
        const val LINE_MS = 15_000L

        /** Lets the lock screen come up before the charge shows, in ms. */
        const val WAKE_MS = 350L

        /** How long the music takes to part for the charge, in ms. */
        const val PART_MS = 260L

        /** How bright an event is on the always-on display, against awake. */
        const val AOD_STRENGTH = 0.6f

        /** Long ago on the uptime clock. */
        const val NEVER = -1_000_000L

        /** An hour: short enough that a float still tells its milliseconds apart. */
        const val CLOCK_MS = 3_600_000L

        const val WAKE_TAG = "PixelLockScreenEvolved:charge"
    }
}
