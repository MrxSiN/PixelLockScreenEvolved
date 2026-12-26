package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

import my.github.MrxSiN.pixellockscreenevolved.host.VisualizerPainter.Companion.lerp

/**
 * Draws the charge round the lock icon where [ChargeShow] says everything stands, in Material 3 Expressive's terms:
 * flat tonal colour, wavy strokes, and a shape from Material's set that springs out from behind the icon, morphs out
 * of a circle and fills as a liquid up to the charge's goal ([ChargeState.fill]). Each source has its own arrival,
 * shape and colour role:
 *
 * - a charger's cable: two wavy lines run up round the icon from the port's side, then a soft burst, primary;
 * - USB: blocks light up one by one round the icon, then a rounded square, secondary;
 * - wireless: arcs close in from all round, then a flower, tertiary.
 *
 * A warning takes the error colour. Charging past the limit ([ChargeState.recalibrating]) the full shape turns a
 * tone darker and fills once more, as far as the charge has gone past.
 *
 * Everything stays within [REACH_DP] of the icon's circle, the room SystemUI leaves free round it: text, chips and
 * cards stand just outside, and nothing here may cross them or go under them.
 *
 * On the always-on display between events it is a dim outline and a fainter fill, drawn once ([rest]).
 *
 * Nothing is allocated while drawing.
 */
internal class ChargePainter(context: Context) {

    /** One colour role's tones: the empty part, the wave behind, the charge, and the edge. */
    private class Look(val container: Int, val behind: Int, val fill: Int, val edge: Int)

    private val density = context.resources.displayMetrics.density
    private val looks = with(context) {
        listOf(
            Look(
                getColor(android.R.color.system_accent1_800), getColor(android.R.color.system_accent1_400),
                getColor(android.R.color.system_accent1_200), getColor(android.R.color.system_accent1_50),
            ),
            Look(
                getColor(android.R.color.system_accent2_800), getColor(android.R.color.system_accent2_400),
                getColor(android.R.color.system_accent2_200), getColor(android.R.color.system_accent2_50),
            ),
            Look(
                getColor(android.R.color.system_accent3_800), getColor(android.R.color.system_accent3_400),
                getColor(android.R.color.system_accent3_200), getColor(android.R.color.system_accent3_50),
            ),
        )
    }
    private val error = with(context) {
        Look(
            getColor(android.R.color.system_error_800), getColor(android.R.color.system_error_400),
            getColor(android.R.color.system_error_200), getColor(android.R.color.system_error_50),
        )
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private val hole = Path()

    /** Each source's shape, and the one shown, which eases over as the source changes: a computer is told only once it has connected. */
    private val shapes = ChargeSource.entries.map { source -> FloatArray(POINTS) { ChargeShow.radius(source, it * STEP) } }
    private val shape = FloatArray(POINTS)
    private var shaped: ChargeSource? = null

    /** How far the shape has morphed out of a circle, for the outline being drawn. */
    private var morphed = 1f

    /** The radius the shape stands at round an icon whose visible circle ends at [inner]. */
    fun coreRadius(inner: Float): Float = inner + CORE_DP * density

    /**
     * Everything [pose] shows of [state], round an icon at ([cx], [cy]) whose visible circle ends at [inner]; [t] the
     * act's own time in ms, [dt] since the last frame, [strength] how brightly, 0 to 1, [grown] how much larger an
     * unlock has thrown the shape. [hollow] keeps clear of the icon, where it has no circle to hide what is behind it.
     */
    fun draw(
        canvas: Canvas, cx: Float, cy: Float, inner: Float, state: ChargeState, pose: ChargePose, t: Float, dt: Float,
        strength: Float, grown: Float, hollow: Boolean,
    ) {
        if (strength <= 0f) return
        settle(state.source, dt)
        val look = lookOf(state)
        if (pose.head > pose.tail) arrival(canvas, cx, cy, inner, state.source, look, pose.head, pose.tail, t, strength)
        if (pose.core <= 0f) return

        // Sits behind the icon at 0, so it comes out from it rather than fading in; its spring never takes it past the free room.
        val size = min(lerp(inner * HIDDEN, coreRadius(inner), pose.core), inner + REACH_DP * density) + grown
        val x = cx + pose.shake * SHAKE_DP * density
        val left = strength * min(1f, pose.core * CORE_FADE)
        morphed = pose.morph
        outline(x, cy, size, pose.spin)
        canvas.save()
        canvas.clipPath(path)
        if (hollow) cutHole(canvas, cx, cy, inner)
        val past = state.recalibrating
        canvas.drawColor(withAlpha(if (past) look.behind else look.container, 255 * left))
        liquid(canvas, x, cy, size, look, (if (past) max(state.over, LEAST_OVER) else state.fill) * pose.fill, pose.slosh, t, left)
        canvas.restore()

        outline(x, cy, size, pose.spin)
        stroke(canvas, look.fill, OUTLINE_DP, 255 * left)
        if (pose.seal > 0f) {
            // Closes from the bottom, up both sides, to meet at the top.
            rim(x, cy, size, pose.spin, PI.toFloat() * (0.5f - pose.seal), Moments.TURN * pose.seal)
            stroke(canvas, look.edge, RIM_DP, 255 * left)
        }
    }

    /** The charge at rest on the always-on display, [strength] of it: a dim outline and a fainter fill, still, clear of the icon. */
    fun rest(canvas: Canvas, cx: Float, cy: Float, inner: Float, state: ChargeState, strength: Float) {
        if (strength <= 0f) return
        settle(state.source, Float.MAX_VALUE)
        morphed = 1f
        val look = lookOf(state)
        val size = coreRadius(inner)
        outline(cx, cy, size, 0f)
        canvas.save()
        canvas.clipPath(path)
        cutHole(canvas, cx, cy, inner)
        paint.style = Paint.Style.FILL
        paint.color = withAlpha(look.fill, REST_FILL_ALPHA * strength)
        canvas.drawRect(cx - size, cy + size - 2f * size * state.fill, cx + size, cy + size, paint)
        // Past the limit, a second fill over the first.
        if (state.recalibrating) canvas.drawRect(cx - size, cy + size - 2f * size * max(state.over, LEAST_OVER), cx + size, cy + size, paint)
        canvas.restore()
        outline(cx, cy, size, 0f)
        stroke(canvas, look.fill, REST_DP, REST_ALPHA * strength)
    }

    private fun lookOf(state: ChargeState): Look = if (state.warning?.severe == true) error else looks[state.source.ordinal]

    private fun settle(source: ChargeSource, dt: Float) {
        val target = shapes[source.ordinal]
        val share = if (shaped == null) 1f else min(1f, dt / SHAPE_MS)
        shaped = source
        for (i in shape.indices) shape[i] += (target[i] - shape[i]) * share
    }

    /** The shape at [size] round ([cx], [cy]) into [path], turned by [spin] radians. */
    private fun outline(cx: Float, cy: Float, size: Float, spin: Float) {
        path.rewind()
        for (i in 0 until POINTS) point(cx, cy, size, i, spin, first = i == 0)
        path.close()
    }

    /** The part of the shape's outline at [size] from the screen angle [from] on for [sweep] radians, clockwise, into [path]. */
    private fun rim(cx: Float, cy: Float, size: Float, spin: Float, from: Float, sweep: Float) {
        path.rewind()
        val start = ((from - spin) / STEP).roundToInt()
        val count = (sweep / STEP).roundToInt().coerceIn(1, POINTS)
        for (i in 0..count) point(cx, cy, size, (start + i).mod(POINTS), spin, first = i == 0)
    }

    private fun point(cx: Float, cy: Float, size: Float, index: Int, spin: Float, first: Boolean) {
        val angle = index * STEP + spin
        val r = size * min(1f, lerp(ROUND, shape[index], morphed))
        if (first) path.moveTo(cx + r * cos(angle), cy + r * sin(angle)) else path.lineTo(cx + r * cos(angle), cy + r * sin(angle))
    }

    private fun stroke(canvas: Canvas, colour: Int, widthDp: Float, alpha: Float) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = widthDp * density
        paint.color = withAlpha(colour, alpha)
        canvas.drawPath(path, paint)
    }

    private fun cutHole(canvas: Canvas, cx: Float, cy: Float, radius: Float) {
        hole.rewind()
        hole.addCircle(cx, cy, radius, Path.Direction.CW)
        canvas.clipOutPath(hole)
    }

    /** The charge as a liquid up to [level] of the shape's height, two flat waves one behind the other. */
    private fun liquid(canvas: Canvas, cx: Float, cy: Float, size: Float, look: Look, level: Float, slosh: Float, t: Float, left: Float) {
        if (level <= 0f) return
        // Full stands clear over the top, waves and all.
        val height = WAVE_DP * density * slosh
        val top = cy + size - level * (2f * size + 2f * height)
        surface(canvas, cx, cy, size, top - height, height, BACK_WAVE_SPEED * t + 1.7f, look.behind, left)
        surface(canvas, cx, cy, size, top, height, WAVE_SPEED * t, look.fill, left)
    }

    private fun surface(canvas: Canvas, cx: Float, cy: Float, size: Float, top: Float, height: Float, phase: Float, colour: Int, left: Float) {
        path.rewind()
        path.moveTo(cx - size, cy + size)
        for (i in 0..WAVE_STEPS) {
            val along = i / WAVE_STEPS.toFloat()
            path.lineTo(cx - size + 2f * size * along, top + height * sin(along * WAVES * Moments.TURN + phase))
        }
        path.lineTo(cx + size, cy + size)
        path.close()
        paint.style = Paint.Style.FILL
        paint.color = withAlpha(colour, 255 * left)
        canvas.drawPath(path, paint)
    }

    /** The energy between its [tail] and its [head] as it comes to the icon from [source]; run backwards, as it leaves. */
    private fun arrival(
        canvas: Canvas, cx: Float, cy: Float, inner: Float, source: ChargeSource, look: Look, head: Float, tail: Float, t: Float, strength: Float,
    ) {
        val radius = inner + LANE_DP * density
        when (source) {
            ChargeSource.CABLE -> lines(canvas, cx, cy, radius, look, head, tail, t, strength)
            ChargeSource.USB -> blocks(canvas, cx, cy, radius, look, head, tail, strength)
            ChargeSource.WIRELESS -> field(canvas, cx, cy, inner, look, (head + tail) / 2f, t, strength)
        }
    }

    /** Material's wavy line twice, from the bottom, where the port is, up both sides to meet at the top. */
    private fun lines(canvas: Canvas, cx: Float, cy: Float, radius: Float, look: Look, head: Float, tail: Float, t: Float, strength: Float) {
        val half = Moments.TURN / 2f
        val sweep = half * (head - tail)
        val pinch = PINCH_DP * density / radius
        for (side in 0..1) {
            val from = if (side == 0) half * (1f - head) else half * (1f + tail)
            // Both waves run up, away from the port.
            val phase = LINE_SPEED * t * (if (side == 0) -1f else 1f)
            path.wavyArc(cx, cy, radius, LINE_WAVES, phase, from, sweep) { run ->
                LINE_WAVE_DP * density * min(1f, run / pinch) * min(1f, (sweep - run) / pinch)
            }
            stroke(canvas, look.fill, LINE_DP, 255 * strength)
        }
    }

    /** Blocks round the icon, clockwise from the bottom, each springing up as the head reaches it and gone as the tail does. */
    private fun blocks(canvas: Canvas, cx: Float, cy: Float, radius: Float, look: Look, head: Float, tail: Float, strength: Float) {
        paint.style = Paint.Style.FILL
        for (i in 0 until BLOCKS) {
            val at = i / BLOCKS.toFloat()
            // The last one is up as the head arrives.
            val up = min((head * (1f + 1f / BLOCK_POP) - at) * BLOCK_POP, (at - tail) * BLOCK_POP + 1f).coerceIn(0f, 1f)
            if (up <= 0f || tail >= 1f) continue
            val half = BLOCK_DP * density * up / 2f
            paint.color = withAlpha(if (i % 2 == 0) look.fill else look.behind, 255 * strength)
            canvas.save()
            canvas.rotate(at * 360f, cx, cy)
            canvas.drawRoundRect(cx - half, cy + radius - half, cx + half, cy + radius + half, half * BLOCK_CORNER, half * BLOCK_CORNER, paint)
            canvas.restore()
        }
    }

    /** Broken rings closing in on the icon one after another, each turning against the last; [u] how far it has all come. */
    private fun field(canvas: Canvas, cx: Float, cy: Float, inner: Float, look: Look, u: Float, t: Float, strength: Float) {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = FIELD_DP * density
        for (ring in 0 until FIELD_RINGS) {
            val p = (u - ring * FIELD_LAG) / (1f - (FIELD_RINGS - 1) * FIELD_LAG)
            if (p <= 0f || p >= 1f) continue
            val radius = inner + lerp(REACH_DP - FIELD_DP / 2f, 0f, p) * density
            val turn = t * FIELD_SPEED * (if (ring % 2 == 0) 1f else -1f) + ring * 40f
            paint.color = withAlpha(if (ring % 2 == 0) look.fill else look.behind, 255 * sin(PI.toFloat() * p) * strength)
            for (arc in 0 until FIELD_ARCS) {
                canvas.drawArc(cx - radius, cy - radius, cx + radius, cy + radius, turn + arc * 360f / FIELD_ARCS, FIELD_ARC_DEG, false, paint)
            }
        }
    }

    private fun withAlpha(colour: Int, alpha: Float): Int = VisualizerPainter.withAlpha(colour, alpha / 255f)

    private companion object {
        /** Points round a shape: enough that a burst's rays read as curves at the size of the icon. */
        const val POINTS = 180
        val STEP = Moments.TURN / POINTS

        /**
         * How far past the icon's circle anything reaches, strokes aside, and where the shape rests. MEASURED on a
         * Pixel 8 Pro: Now Playing's chip stands 32 dp below the circle, the nearest anything comes.
         */
        const val REACH_DP = 20f
        const val CORE_DP = 17f

        /** The size of the shape hidden behind the icon, against the icon's circle. */
        const val HIDDEN = 0.9f
        const val CORE_FADE = 4f
        const val SHAPE_MS = 120f
        const val SHAKE_DP = 3f

        /** A circle's radius, against the shapes', that a shape morphs out of. */
        const val ROUND = 0.9f

        const val OUTLINE_DP = 2f
        const val RIM_DP = 3.5f

        /** Enough to show above the bottom edge just past the limit. */
        const val LEAST_OVER = 0.12f

        const val WAVE_DP = 6f
        const val WAVES = 1.4f
        const val WAVE_STEPS = 32
        const val WAVE_SPEED = 0.0042f
        const val BACK_WAVE_SPEED = -0.0031f

        /** Where the lines and blocks run, past the icon's circle. */
        const val LANE_DP = 10f

        const val LINE_DP = 4f
        const val LINE_WAVE_DP = 2.5f
        const val LINE_WAVES = 14
        const val LINE_SPEED = 0.012f
        const val PINCH_DP = 10f

        const val BLOCKS = 20
        const val BLOCK_DP = 9f
        const val BLOCK_CORNER = 0.55f
        const val BLOCK_POP = 5f

        const val FIELD_RINGS = 3
        const val FIELD_LAG = 0.2f
        const val FIELD_SPEED = 0.09f
        const val FIELD_ARCS = 3
        const val FIELD_ARC_DEG = 78f
        const val FIELD_DP = 3f

        const val REST_DP = 1.5f
        const val REST_ALPHA = 130
        const val REST_FILL_ALPHA = 60
    }
}
