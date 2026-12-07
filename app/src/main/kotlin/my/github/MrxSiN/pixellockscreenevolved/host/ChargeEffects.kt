package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.Context
import android.graphics.Canvas
import android.os.SystemClock

import kotlin.math.min
import kotlin.math.pow

import my.github.MrxSiN.pixellockscreenevolved.motion.SystemMotion

/**
 * The charge on the lock icon ([VisualizerRing]): what [ChargeWatcher] reads, drawn by [ChargePainter].
 *
 * Plugging in on an awake screen fills the ring from nothing to the level with one ripple; unplugging drains it;
 * filling up sends one ripple. In between, while the music visualizer is not playing, the ring stands round the
 * sensor with one line over it of what SystemUI's own charging line does not say; while music plays, the music has
 * the ring and the line steps aside. The always-on display shows the ring still, without words, where chosen
 * ([ChargingAodSetting]). A charge already there when the lock screen comes up just shows, without the fill.
 *
 * Power: everything here moves only while the phone is plugged in or an animation runs, on an awake screen; the
 * watts are read once a second only then ([ChargeWatcher.live]).
 */
internal class ChargeEffects(private val context: Context, private val invalidate: () -> Unit) {

    private val resolver = context.contentResolver
    // Made the first time the effects are turned on: nothing of them is built for a phone that never uses them.
    private val painter by lazy(LazyThreadSafetyMode.NONE) { ChargePainter(context) }
    private var made: ChargeWatcher? = null
    private val watcher: ChargeWatcher get() = made ?: ChargeWatcher(context, ::onChange).also { made = it }

    /** Whether the effects are on, so the view knows to listen for the screen. */
    var enabled = false
        private set
    private var detailed = true
    private var onAod = true
    private var dozing = false
    private var primed = false

    private var state = ChargeState.UNPLUGGED
    private var leaving = ChargeState.UNPLUGGED
    private var line: String? = null

    private var connectAt = Moments.NEVER
    private var disconnectAt = Moments.NEVER
    private var doneAt = Moments.NEVER
    private var shown = 0f
    private var phase = 0f

    fun readSettings() {
        enabled = ChargingEffectsSetting.isOn(resolver)
        detailed = ChargingDetailsSetting.isOn(resolver)
        onAod = ChargingAodSetting.isOn(resolver)
        if (enabled) {
            watcher.start()
            line = ChargeText.line(state, watcher.usb, detailed)
            keepLive()
        } else {
            detach()
            line = null
        }
        invalidate()
    }

    /** Hears the screen go to the always-on display or wake. */
    fun screen(dozing: Boolean) {
        this.dozing = dozing
        keepLive()
    }

    /** Whether the always-on display shows the charge now, so it is moved there for burn-in each minute. */
    val onAodNow: Boolean get() = enabled && onAod && state.plugged

    fun detach() {
        made?.stop()
        primed = false
        state = ChargeState.UNPLUGGED
    }

    private fun onChange(new: ChargeState, usb: UsbLink) {
        val now = SystemClock.uptimeMillis()
        val old = state
        // The first reading is how things already stand; only changes after it play.
        if (primed && !dozing) {
            if (!old.plugged && new.plugged) connectAt = now
            if (old.plugged && !new.plugged) {
                disconnectAt = now
                leaving = old
            }
            if (old.plugged && new.plugged && !old.full && new.full) doneAt = now
        }
        primed = true
        state = new
        line = ChargeText.line(new, usb, detailed)
        keepLive()
        invalidate()
    }

    private fun keepLive() {
        if (enabled) watcher.live = !dozing && state.plugged
    }

    /**
     * Draws the charge round an icon at ([cx], [cy]) whose visible circle ends at [inner], [music] whether the music
     * visualizer has the ring. True while anything moves.
     */
    fun draw(canvas: Canvas, cx: Float, cy: Float, inner: Float, now: Long, dt: Float, music: Boolean): Boolean {
        if (!enabled) return false
        if (music) {
            // Music owns the icon immediately, including during a charging transition.
            shown = 0f
            connectAt = Moments.NEVER
            disconnectAt = Moments.NEVER
            doneAt = Moments.NEVER
            return false
        }
        val radius = painter.ringRadius(inner)
        val visible = state.plugged && (!dozing || onAod)
        val target = if (visible) 1f else 0f
        shown = if (dozing) target else VisualizerLevels.arrive(shown, target, dt)
        if (!dozing && !SystemMotion.isReduced) {
            val power = min(1f, state.watts / ChargePainter.FULL_POWER_W)
            phase = (phase + dt / 1000f * (ChargePainter.WAVE_REST + ChargePainter.WAVE_POWER * power)) % Moments.TURN
        }

        val connecting = since(now, connectAt, ChargePainter.CONNECT_MS)
        val disconnecting = since(now, disconnectAt, ChargePainter.DISCONNECT_MS)
        val finishing = since(now, doneAt, ChargePainter.DONE_MS)

        if (state.plugged) {
            val fill = if (connecting in 0f..1f) 1f - (1f - connecting).pow(3) else 1f
            painter.ring(canvas, cx, cy, radius, state, shown, fill, phase, dozing)
            painter.ripple(canvas, cx, cy, radius, connecting)
        } else if (disconnecting in 0f..1f) {
            painter.ring(canvas, cx, cy, radius, leaving, 1f - disconnecting, 1f - disconnecting * disconnecting, phase, false)
        }
        painter.ripple(canvas, cx, cy, radius, finishing)
        if (!dozing) painter.words(canvas, cx, cy - radius, line, state.warning, shown)

        if (dozing) return false
        return state.plugged || shown != target || connecting in 0f..1f || disconnecting in 0f..1f || finishing in 0f..1f
    }

    private fun since(now: Long, at: Long, duration: Long): Float = Moments.since(now, at, duration)
}
