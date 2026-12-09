package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Draws the charge round the lock icon as Material 3 Expressive's circular wavy progress indicator ([wavyArc]), in
 * the music visualizer's flat tonal colour ([VisualizerPainter]): a low steady wave filled from the top to the
 * battery's level, and after a gap, the flat track the rest of the way round. The wave runs faster the more power
 * flows in; it lies flat once full or paused.
 *
 * Plugging in, the ring fills from nothing to the level and one ripple goes out; unplugging, it drains and fades;
 * full, one ripple. A warning tints it: the error colour where something needs attention, the third accent where it
 * is only a note.
 *
 * On the always-on display it is a thin still arc, drawn once.
 */
internal class ChargePainter(context: Context) {

    private val density = context.resources.displayMetrics.density
    private val accent = context.getColor(android.R.color.system_accent1_200)
    private val note = context.getColor(android.R.color.system_accent3_200)
    private val error = context.getColor(android.R.color.system_error_200)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val path = Path()

    /** The radius the ring stands at round an icon whose visible circle ends at [inner]. */
    fun ringRadius(inner: Float): Float = inner + RING_GAP_DP * density

    /**
     * The ring for [state] round ([cx], [cy]) at [radius]: [shown] of it (fading in and out), its wave filled to
     * [fillShare] of the level (rising as it connects, draining as it disconnects), [phase] how far the wave has run,
     * [clock] seconds of the ring's own time (still on the always-on display and with reduced motion).
     *
     * Where Pixel's battery protection caps the charge ([ChargeState.cap]), the track ends at the cap in Material's
     * stop indicator, a dot, and the rest of the way round stays in reserve as a row of small dots: the share the
     * battery is kept from on purpose. Held at the cap ([ChargePolicy.HELD]), the wave lies flat and the stop breathes
     * in a soft halo. Held by Adaptive Charging ([ChargePolicy.ADAPTIVE]), a light also runs along the reserve, the
     * charge still to come, in time for the alarm.
     */
    fun ring(
        canvas: Canvas, cx: Float, cy: Float, radius: Float, state: ChargeState, shown: Float, fillShare: Float,
        phase: Float, clock: Float, aod: Boolean,
    ) {
        if (shown <= 0f) return
        val stroke = (if (aod) AOD_STROKE_DP else RING_DP) * density
        // A gap between the parts, round caps included.
        val arcs = ChargeArcs.of(state.level * fillShare, state.cap, (GAP_DP * density + stroke) / radius)
        val colour = if (aod) Color.WHITE else colourOf(state)
        val trackAlpha = (if (aod) AOD_TRACK_ALPHA else TRACK_ALPHA) * shown
        paint.color = colour
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = stroke

        if (arcs.trackSweep > 0f) {
            paint.alpha = trackAlpha.toInt()
            path.wavyArc(cx, cy, radius, 1, 0f, arcs.trackFrom, arcs.trackSweep) { 0f }
            canvas.drawPath(path, paint)
        }
        reserve(canvas, cx, cy, radius, arcs, stroke, trackAlpha * DOT_ALPHA, 255 * shown, if (aod || state.policy != ChargePolicy.ADAPTIVE) null else clock)

        // Held on purpose: breathing, slowly, unless still.
        val breath = if (aod || !state.policy.holds) 0f else 0.5f - 0.5f * cos(2 * PI.toFloat() * clock / BREATH_S)
        if (arcs.wave > 0f) {
            val calm = aod || state.full || state.warning != null || !state.charging || state.policy.holds
            val amplitude = if (calm) 0f else AMPLITUDE_DP * density
            val waves = max(MIN_WAVES, (Moments.TURN * radius / (WAVELENGTH_DP * density)).roundToInt())
            val pinch = PINCH_DP * density / radius
            val sweep = arcs.wave
            path.wavyArc(cx, cy, radius, waves, phase, 0f, sweep) { run ->
                // Pinned to the circle at both ends, so the caps sit where the track would.
                amplitude * (run / pinch).coerceAtMost(1f) * ((sweep - run) / pinch).coerceAtMost(1f)
            }
            paint.color = colour
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = stroke
            paint.alpha = ((if (aod) AOD_ALPHA else 255) * shown * (1f - HELD_DIM * breath)).toInt()
            canvas.drawPath(path, paint)
        }

        val stop = arcs.stop ?: return
        val sx = cx + radius * sin(stop)
        val sy = cy - radius * cos(stop)
        paint.style = Paint.Style.FILL
        paint.color = colour
        if (state.policy.holds && !aod) {
            // A halo round the stop the wave has reached, swelling out and fading as it breathes.
            paint.alpha = (HALO_ALPHA * shown * (1f - breath)).toInt()
            canvas.drawCircle(sx, sy, stroke * (HALO_FROM + HALO_REACH * breath), paint)
        }
        if (!arcs.reached) {
            paint.alpha = ((if (aod) AOD_ALPHA else 255) * shown).toInt()
            canvas.drawCircle(sx, sy, STOP_DP * density / 2, paint)
        }
        paint.style = Paint.Style.STROKE
    }

    /**
     * The reserve past the cap as dots at [alpha], one every [DOT_SPACING_DP]; [clock] runs a light along them from the
     * cap onwards, raising each it passes towards [peak]; where null they lie still.
     */
    private fun reserve(
        canvas: Canvas, cx: Float, cy: Float, radius: Float, arcs: ChargeArcs, stroke: Float, alpha: Float, peak: Float, clock: Float?,
    ) {
        if (arcs.reserveSweep <= 0f) return
        val count = max(2, (arcs.reserveSweep * radius / (DOT_SPACING_DP * density)).toInt() + 1)
        val head = clock?.let { (it % COMET_S) / COMET_S * (1f + 2 * COMET_WIDTH) - COMET_WIDTH }
        paint.style = Paint.Style.FILL
        for (i in 0 until count) {
            val along = i / (count - 1f)
            val angle = arcs.reserveFrom + arcs.reserveSweep * along
            // How near the running light is, 0 to 1, a soft bell round it.
            val lit = head?.let { exp(-((along - it) / COMET_WIDTH).let { d -> d * d }) } ?: 0f
            paint.alpha = (alpha + (peak - alpha) * lit).toInt().coerceIn(0, 255)
            canvas.drawCircle(cx + radius * sin(angle), cy - radius * cos(angle), stroke * (DOT_SHARE + DOT_GROW * lit) / 2, paint)
        }
        paint.style = Paint.Style.STROKE
    }

    /** One ripple out of the ring at [radius], [t] from 0 to 1: as power arrives, and as the battery fills. */
    fun ripple(canvas: Canvas, cx: Float, cy: Float, radius: Float, t: Float) {
        if (t !in 0f..1f) return
        val eased = 1f - (1f - t).pow(3)
        paint.color = accent
        paint.alpha = (RIPPLE_ALPHA * (1f - t)).toInt()
        paint.strokeWidth = RING_DP * density * (1f - t) + density / 2
        canvas.drawCircle(cx, cy, radius + radius * RIPPLE_REACH * eased, paint)
    }

    private fun colourOf(state: ChargeState): Int = when {
        state.warning?.severe == true -> error
        state.warning != null -> note
        else -> accent
    }

    companion object {
        /** How long each animation runs, in ms. */
        const val CONNECT_MS = 1100L
        const val DISCONNECT_MS = 700L
        const val DONE_MS = 900L

        /** How fast the wave runs at rest and at full power, in radians a second. */
        const val WAVE_REST = 1.5f
        const val WAVE_POWER = 6f

        /** How long one breath of a held charge takes, and one run of Adaptive Charging's light, in seconds. */
        const val BREATH_S = 4f
        const val COMET_S = 3.2f

        /** Power at which the wave runs its fastest, in watts. */
        const val FULL_POWER_W = 45f

        private const val RING_GAP_DP = 7f
        private const val RING_DP = 4f
        private const val GAP_DP = 4f
        private const val TRACK_ALPHA = 70
        private const val AMPLITUDE_DP = 1.6f
        private const val WAVELENGTH_DP = 18f
        private const val PINCH_DP = 8f
        private const val MIN_WAVES = 10
        private const val RIPPLE_ALPHA = 200
        private const val RIPPLE_REACH = 0.7f

        private const val STOP_DP = 4f
        private const val DOT_SPACING_DP = 7f
        private const val DOT_SHARE = 0.55f
        private const val DOT_GROW = 0.45f
        private const val DOT_ALPHA = 1.6f
        private const val COMET_WIDTH = 0.18f
        private const val HELD_DIM = 0.25f
        private const val HALO_ALPHA = 90
        private const val HALO_FROM = 0.9f
        private const val HALO_REACH = 1.3f

        private const val AOD_ALPHA = 120
        private const val AOD_TRACK_ALPHA = 35
        private const val AOD_STROKE_DP = 2f
    }
}

/**
 * Where each part of the charge ring lies, in radians clockwise from the top: the [wave] from the top to the level,
 * the flat track after it up to the cap, the [stop] at the cap where the battery's protection caps the charge (null
 * where it does not), and the reserve past it. Parts stand [gap] apart.
 */
internal data class ChargeArcs(
    val wave: Float,
    val trackFrom: Float,
    val trackSweep: Float,
    val stop: Float?,
    val reserveFrom: Float,
    val reserveSweep: Float,
) {
    /** Whether the wave has reached the stop, which it then ends on. */
    val reached: Boolean get() = stop != null && trackSweep <= 0f

    companion object {
        fun of(level: Float, cap: Float, gap: Float): ChargeArcs {
            val full = Moments.TURN
            val wave = full * level.coerceIn(0f, 1f)
            if (cap >= 1f) return ChargeArcs(wave, wave + gap, full - wave - 2 * gap, null, 0f, 0f)
            val stop = full * cap
            val reserveFrom = max(stop, wave) + gap
            return ChargeArcs(wave, wave + gap, stop - gap - (wave + gap), stop, reserveFrom, full - gap - reserveFrom)
        }
    }
}
