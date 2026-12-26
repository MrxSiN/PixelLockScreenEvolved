package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.Context
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock

import my.github.MrxSiN.pixellockscreenevolved.motion.SystemMotion

/**
 * The charge on the lock screen: what [ChargeWatcher] reads, told as events ([ChargeAct]) drawn by [ChargePainter]
 * where [ChargeShow] says they stand. Between events nothing is drawn on an awake screen: plugging in, reaching the
 * goal, a warning and unplugging each play once, waking shows the charge once, and while power flows a small sip
 * comes by now and then. While music plays, the music has the icon and none of these play.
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

    /** Hears the screen go to the always-on display or wake, and whether [music] has the icon there. */
    fun screen(dozing: Boolean, music: Boolean) {
        if (music != this.music) {
            this.music = music
            // Music owns the icon at once, even over an event; after it, the sips come back.
            if (music) stopAct() else rest()
        }
        if (dozing != this.dozing) {
            this.dozing = dozing
            if (!dozing && primed) greet()
            if (dozing && act in PASSING) stopAct()
        }
        keepLive()
    }

    /** Whether the always-on display shows the charge now. */
    val onAodNow: Boolean get() = enabled && onAod && !music && (state.plugged || act != ChargeAct.NONE)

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
        state = new
        when {
            // The first reading is how things already stand; only changes after it play.
            first -> if (!dozing) greet()
            !old.plugged && new.plugged -> play(ChargeAct.CONNECT)
            old.plugged && !new.plugged -> {
                leaving = old
                play(ChargeAct.DISCONNECT)
            }
            !new.plugged -> Unit
            new.warning?.severe == true && new.warning != old.warning -> play(ChargeAct.WARN)
            // Filled, or filled as far as the battery's protection lets it; not in the middle of plugging in, which shows it full already.
            !old.done && new.done && act != ChargeAct.CONNECT -> play(ChargeAct.DONE)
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
            act == ChargeAct.CONNECT && now - actAt < WOKEN_BY_PLUG_MS -> play(ChargeAct.CONNECT, now + WAKE_MS)
            act == ChargeAct.DONE -> Unit
            state.flowing -> play(ChargeAct.SIP, now + WAKE_MS)
            else -> play(ChargeAct.GLANCE, now + WAKE_MS)
        }
    }

    private fun play(next: ChargeAct, at: Long = SystemClock.uptimeMillis()) {
        if (!enabled || music) return
        act = next
        actAt = at
        if (dozing && onAod) wake.acquire(next.ms)
        rest()
        invalidate()
    }

    private fun stopAct() {
        act = ChargeAct.NONE
        main.removeCallbacks(beat)
    }

    /** Whether an event plays now. */
    val playing: Boolean get() = act != ChargeAct.NONE

    private fun canSip() = enabled && !dozing && !music && act == ChargeAct.NONE && state.flowing && !SystemMotion.isReduced

    /** Waits for the next sip, after any event playing; nothing runs meanwhile. */
    private fun rest() {
        main.removeCallbacks(beat)
        if (!enabled || dozing || music || !state.flowing || SystemMotion.isReduced) return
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
     * [music] whether the music visualizer has the icon, [burst] seconds into an unlock's burst. True while anything moves.
     */
    fun draw(canvas: Canvas, cx: Float, cy: Float, inner: Float, now: Long, dt: Float, music: Boolean, burst: Float = -1f): Boolean {
        // The music may still be leaving the icon as an event starts.
        if (!enabled || dozing || !step(now) || music) return false
        // An unlock throws the shape out with the music visualizer's burst, gone as it flies.
        val grown = inner * VisualizerPainter.burstThrow(burst)
        painter.draw(canvas, cx, cy, inner, shownState(), pose, (now - actAt).toFloat(), dt, VisualizerPainter.burstLeft(burst), grown, hollow = false)
        return true
    }

    /** Draws the charge on the always-on display, as [draw]; there is no circle there to stand behind, so it keeps clear of the icon. */
    fun drawAod(canvas: Canvas, cx: Float, cy: Float, inner: Float, now: Long, dt: Float): Boolean {
        if (!onAodNow) return false
        val moving = step(now)
        val t = (now - actAt).toFloat()
        if (moving) painter.draw(canvas, cx, cy, inner, shownState(), pose, t, dt, AOD_STRENGTH, 0f, hollow = true)
        // The outline gives way to an event's shape and comes back as it leaves; plugging in, it is not there before.
        val before = act == ChargeAct.CONNECT && t < act.ms / 2
        if (state.plugged && !before) painter.rest(canvas, cx, cy, inner, state, if (moving) 1f - pose.core.coerceIn(0f, 1f) else 1f)
        return moving
    }

    /** Moves [pose] to [now]; false where no event plays. */
    private fun step(now: Long): Boolean {
        val playing = act
        if (playing == ChargeAct.NONE) return false
        ChargeShow.pose(playing, (now - actAt).toFloat(), SystemMotion.isReduced, pose)
        return true
    }

    private fun shownState() = if (act == ChargeAct.DISCONNECT) leaving else state

    /** Whether the charge has the icon now, awake, for the unlock steps to play round it. */
    val hasIcon: Boolean get() = enabled && state.plugged && !dozing && !music

    /** The radius the unlock steps play at round an icon whose visible circle ends at [inner]. */
    fun coreRadius(inner: Float): Float = painter.coreRadius(inner)

    private companion object {
        /** How often the line's figures may change while it stays up, in ms. */
        const val LINE_MS = 15_000L

        /** Lets the lock screen come up before the charge shows, in ms. */
        const val WAKE_MS = 350L

        /** Plugging in wakes the screen within this of the battery broadcast, in ms. */
        const val WOKEN_BY_PLUG_MS = 2_500L

        /** How bright an event is on the always-on display, against awake. */
        const val AOD_STRENGTH = 0.6f

        /** What does not follow the screen to the always-on display. */
        val PASSING = setOf(ChargeAct.SIP, ChargeAct.GLANCE)

        const val WAKE_TAG = "PixelLockScreenEvolved:charge"
    }
}
