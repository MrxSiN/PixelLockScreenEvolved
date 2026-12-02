package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.util.TypedValue

import kotlin.math.PI
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Draws the charge round the lock icon as Material 3 Expressive's circular wavy progress indicator ([wavyArc]), in
 * the music visualizer's flat tonal colour ([VisualizerPainter]): a low steady wave filled from the top to the
 * battery's level, and after a gap, the flat track the rest of the way round. The wave runs faster the more power
 * flows in; it lies flat once full or paused.
 *
 * Plugging in, the ring fills from nothing to the level and one ripple goes out; unplugging, it drains and fades;
 * full, one ripple. A warning tints it: the error colour where something needs attention, the third accent where it
 * is only a note. Over it, one small line of what SystemUI's own charging line does not say ([words]).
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
    private val words = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.create(FONT, Typeface.NORMAL), MEDIUM, false)
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, TEXT_SP, context.resources.displayMetrics)
        setShadowLayer(SHADOW_DP * density, 0f, 0f, SHADOW)
    }
    private val path = Path()

    /** The radius the ring stands at round an icon whose visible circle ends at [inner]. */
    fun ringRadius(inner: Float): Float = inner + RING_GAP_DP * density

    /**
     * The ring for [state] round ([cx], [cy]) at [radius]: [shown] of it (fading in and out), its wave filled to
     * [fillShare] of the level (rising as it connects, draining as it disconnects), [phase] how far the wave has run.
     */
    fun ring(canvas: Canvas, cx: Float, cy: Float, radius: Float, state: ChargeState, shown: Float, fillShare: Float, phase: Float, aod: Boolean) {
        if (shown <= 0f) return
        val full = 2 * PI.toFloat()
        val sweep = full * state.level * fillShare
        val stroke = (if (aod) AOD_STROKE_DP else RING_DP) * density
        // The track starts a gap after the wave ends and stops a gap before it starts, round caps included.
        val gap = (GAP_DP * density + stroke) / radius
        paint.color = if (aod) Color.WHITE else colourOf(state)

        paint.strokeWidth = stroke
        paint.alpha = ((if (aod) AOD_TRACK_ALPHA else TRACK_ALPHA) * shown).toInt()
        val trackSweep = full - sweep - 2 * gap
        if (trackSweep > 0f) {
            path.wavyArc(cx, cy, radius, 1, 0f, sweep + gap, trackSweep) { 0f }
            canvas.drawPath(path, paint)
        }

        if (sweep <= 0f) return
        val calm = aod || state.full || state.warning != null || !state.charging
        val amplitude = if (calm) 0f else AMPLITUDE_DP * density
        val waves = max(MIN_WAVES, (full * radius / (WAVELENGTH_DP * density)).roundToInt())
        val pinch = PINCH_DP * density / radius
        path.wavyArc(cx, cy, radius, waves, phase, 0f, sweep) { run ->
            // Pinned to the circle at both ends, so the caps sit where the track would.
            amplitude * (run / pinch).coerceAtMost(1f) * ((sweep - run) / pinch).coerceAtMost(1f)
        }
        paint.strokeWidth = stroke
        paint.alpha = ((if (aod) AOD_ALPHA else 255) * shown).toInt()
        canvas.drawPath(path, paint)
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

    /** Writes [line] centred just above [top], in the warning's colour where [warning] says. */
    fun words(canvas: Canvas, cx: Float, top: Float, line: String?, warning: ChargeWarning?, shown: Float) {
        if (line.isNullOrEmpty() || shown <= 0f) return
        words.color = when {
            warning?.severe == true -> error
            warning != null -> note
            else -> Color.WHITE
        }
        words.alpha = (WORDS_ALPHA * shown).toInt()
        canvas.drawText(line, cx, top - WORDS_GAP_DP * density, words)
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

        /** Power at which the wave runs its fastest, in watts. */
        const val FULL_POWER_W = 45f

        private const val FONT = "google-sans-text"
        private const val MEDIUM = 500
        private const val TEXT_SP = 13f
        private const val SHADOW_DP = 2f
        private const val SHADOW = 0x66000000
        private const val WORDS_GAP_DP = 12f
        private const val WORDS_ALPHA = 220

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

        private const val AOD_ALPHA = 120
        private const val AOD_TRACK_ALPHA = 35
        private const val AOD_STROKE_DP = 2f
    }
}
