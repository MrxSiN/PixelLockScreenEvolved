package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.ContentResolver
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.Shader
import android.graphics.SweepGradient

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

import my.github.MrxSiN.pixellockscreenevolved.motion.SystemMotion

/**
 * Draws the music visualizer: the one drawing SystemUI's lock screen shows ([VisualizerRing]) and Wallpaper &
 * style previews ([PickerVisualizerPreview]), so the preview is what the lock screen will show.
 *
 * It follows Material 3 Expressive: one flat tonal colour (or the wallpaper's colours, one into the next), pill
 * shapes, and the wavy line of Material's progress indicators, the squiggle of Pixel's own media player. Everything
 * stands around the lock icon, which SystemUI centres on the fingerprint sensor:
 *
 * - **Circular**: pill bars standing out round the sensor, a wavy ring round it, or flat rings that swell.
 * - **Horizontal**: pill bars, a wavy line or flat lines either side of it, fading in from it ([rowShader]) and
 *   narrowing at the screen's edge.
 *
 * The bass stands nearest the top of the sensor (or nearest it, in rows). Arriving, the music rises from the top
 * down both sides; leaving, it sinks the same way ([presence] in [draw]). Unlock steps play over it: a scalloped
 * ring that breathes while a finger or a face is checked ([pulse]), a burst on success ([ripple], [burst]), a shake
 * in the error colour on failure ([shake]). Nothing is allocated per frame: a gradient only when the geometry it
 * spans moves.
 */
internal class VisualizerPainter(context: Context) {

    var layout = VisualizerLayout.CIRCULAR
    var style = VisualizerStyle.BARS
    var color = VisualizerColor.WALLPAPER
    var size = MIDDLE
    var thickness = MIDDLE
    var spacing = MIDDLE

    /** How far through each unlock step it is, 0 to 1; outside that, the step is not playing. */
    var pulse = OFF
    var ripple = OFF
    var shake = OFF

    private val density = context.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val lines = FloatArray(MAX_BARS * 4)
    private val path = Path()
    private val accent = context.getColor(android.R.color.system_accent1_200)
    private val second = context.getColor(android.R.color.system_accent2_200)
    private val third = context.getColor(android.R.color.system_accent3_200)
    private val error = context.getColor(android.R.color.system_error_200)

    private var spectrum: Shader? = null

    /** The horizontal rows' colour: clear by the disc, full a little out from it. */
    private var rowShader: Shader? = null
    private var shaderKey = 0L

    // What one draw stands on, set at its start so the parts below need no long lists of arguments.
    private var cx = 0f
    private var cy = 0f
    private var inner = 0f
    private var reach = 0f
    private var stroke = 0f
    private var pitch = 0f
    private var presence = 0f
    private var fade = 0f
    private var ambient = 0f
    private val blendedLevels = FloatArray(BANDS)
    private var wavePhase = 0f
    private lateinit var source: FloatArray

    /** Seconds into the success burst this frame, or below 0 when none plays. */
    private var burstSeconds = -1f

    /** Takes the look chosen in Wallpaper & style. */
    fun read(resolver: ContentResolver) {
        layout = VisualizerLayout.get(resolver)
        style = VisualizerStyle.get(resolver)
        color = VisualizerColor.get(resolver)
        size = VisualizerStep.SIZE.get(resolver)
        thickness = VisualizerStep.THICKNESS.get(resolver)
        spacing = VisualizerStep.SPACING.get(resolver)
    }

    /**
     * Draws around an icon centred on ([centreX], [centreY]) whose circle is [radius] across, with [halfWidth] either
     * side for the horizontal layout. [presence] is how far the visualizer has come out of the icon, [minimal] how far
     * the icon has shrunk to its glyph. [ambient] blends from the live spectrum at 0 to the still, dim outline at 1.
     */
    fun draw(
        canvas: Canvas, centreX: Float, centreY: Float, radius: Float, halfWidth: Float,
        levels: VisualizerLevels, presence: Float, minimal: Float, ambient: Float = 0f,
    ) {
        if (presence <= 0f || radius <= 0f) return
        source = when (ambient) {
            0f -> levels.levels
            1f -> AOD_LEVELS
            else -> blendedLevels.apply {
                for (b in indices) this[b] = lerp(levels.levels[b], AOD_LEVELS[b], ambient)
            }
        }
        cx = centreX
        cy = centreY
        this.ambient = ambient
        this.presence = presence
        fade = min(1f, presence * FADE_LEAD)
        val base = if (layout == VisualizerLayout.CIRCULAR) radius else lerp(radius, radius * GLYPH_SHARE, minimal)
        inner = base + GAP_DP * density
        reach = radius * REACH[size] * lerp(1f, AOD_REACH, ambient)
        stroke = THICKNESS_DP[thickness] * density * lerp(1f, AOD_STROKE, ambient)
        pitch = stroke + (SPACING_DP[spacing] + AOD_SPACING_DP * ambient) * density
        wavePhase = levels.phase
        val edge = halfWidth - stroke
        val span = if (layout == VisualizerLayout.HORIZONTAL) lerp(edge, min(edge, rowStart() + radius + reach), ambient) else edge
        if (ambient < 1f) shaders(span)
        burst(radius)

        canvas.save()
        if (ambient == 0f && shake in 0f..1f && !SystemMotion.isReduced) {
            canvas.translate(sin(shake * SHAKE_TURNS * 2 * PI.toFloat()) * (1f - shake) * SHAKE_DP * density, 0f)
        }
        when (layout) {
            VisualizerLayout.CIRCULAR -> when (style) {
                VisualizerStyle.BARS -> ringBars(canvas)
                VisualizerStyle.WAVE -> ringWave(canvas)
                VisualizerStyle.HALO -> ringHalo(canvas)
            }
            VisualizerLayout.HORIZONTAL -> if (span > rowStart()) {
                when (style) {
                    VisualizerStyle.BARS -> rowBars(canvas, span)
                    VisualizerStyle.WAVE -> rowWave(canvas, span)
                    VisualizerStyle.HALO -> rowHalo(canvas, span)
                }
            }
        }
        if (ambient == 0f) unlockSteps(canvas, radius)
        canvas.restore()
    }

    /** How far the music has risen at [along] the bands: the top of the circle, or the sensor, first. */
    private fun reveal(along: Float): Float {
        val t = ((presence - along * SWEEP) / (1f - SWEEP)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** Pill bars standing out round the sensor, mirrored about its top: the bass meets itself there, the treble below. */
    private fun ringBars(canvas: Canvas) {
        val n = barCount(2 * PI.toFloat() * inner, pitch)
        val half = n / 2
        val shortest = stroke / 2
        var j = 0
        for (i in 0 until n) {
            val along = (if (i < half) i else n - 1 - i).toFloat() / (half - 1)
            val shown = reveal(along)
            if (shown <= 0f) continue
            val angle = (-PI / 2 + (i + 0.5) * 2 * PI / n).toFloat()
            val c = cos(angle)
            val s = sin(angle)
            val length = max(shortest, reach * sample(source, along)) * shown
            lines[j++] = cx + c * inner
            lines[j++] = cy + s * inner
            lines[j++] = cx + c * (inner + length)
            lines[j++] = cy + s * (inner + length)
        }
        if (j == 0) return
        lit(1f, spectrumOrNull())
        paint.strokeWidth = stroke
        canvas.drawLines(lines, 0, j, paint)
    }

    /** Material's circular wavy indicator round the sensor: a ripple running round it, taller where its band is louder. */
    private fun ringWave(canvas: Canvas) {
        val quiet = QUIET_DP * density
        val swing = reach * WAVE_SWING
        val middle = inner + quiet + swing
        val waves = max(MIN_WAVES, (2 * PI.toFloat() * middle / (WAVELENGTH_DP * density)).roundToInt())
        path.wavyArc(cx, cy, middle, waves, wavePhase, 0f, 2 * PI.toFloat()) { turn ->
            // Mirrored about the top, as the bars are.
            val from = (turn / PI.toFloat()).let { if (it <= 1f) it else 2f - it }
            (quiet + swing * sample(source, from)) * reveal(from)
        }
        lit(1f, spectrumOrNull())
        paint.strokeWidth = stroke
        canvas.drawPath(path, paint)
    }

    /** Flat rings that stand further out with the bass, each fainter than the one inside it. */
    private fun ringHalo(canvas: Canvas) {
        val bass = bassPeak(source)
        for (k in 1..HALO_RINGS) {
            lit(1f / k, spectrumOrNull())
            paint.strokeWidth = stroke
            canvas.drawCircle(cx, cy, inner + reach * reveal(0f) * (HALO_REST + (1f - HALO_REST) * bass) * k / HALO_RINGS, paint)
        }
    }

    /** Where a horizontal row begins, out from the centre. */
    private fun rowStart() = inner + ROW_GAP_DP * density

    /** Pill bars either side of the sensor, up and down from its middle, the bass nearest it. */
    private fun rowBars(canvas: Canvas, span: Float) {
        val start = rowStart()
        val n = ((span - start) / pitch).toInt().coerceIn(MIN_SIDE_BARS, MAX_BARS / 2)
        val tall = reach * lerp(ROW_REACH, AOD_ROW_REACH, ambient)
        val shortest = stroke / 2
        var j = 0
        for (side in SIDES) {
            for (k in 0 until n) {
                val along = k.toFloat() / (n - 1)
                val shown = reveal(along)
                if (shown <= 0f) continue
                val x = cx + side * (start + k * pitch + stroke / 2)
                val half = max(shortest, tall * sample(source, along) * taper(along)) * shown
                lines[j++] = x
                lines[j++] = cy - half
                lines[j++] = x
                lines[j++] = cy + half
            }
        }
        if (j == 0) return
        lit(1f, rowShader)
        paint.strokeWidth = stroke
        canvas.drawLines(lines, 0, j, paint)
    }

    /** The wavy line either side of the sensor: a ripple running outward, a gentle wiggle in quiet passages. */
    private fun rowWave(canvas: Canvas, span: Float) {
        val start = rowStart()
        val length = span - start
        val tall = reach * lerp(ROW_REACH, AOD_ROW_REACH, ambient)
        val quiet = QUIET_DP * density
        val wavelength = WAVELENGTH_DP * density
        val steps = (length / (WAVE_STEP_DP * density)).toInt().coerceAtLeast(2)
        path.rewind()
        for (side in SIDES) {
            for (k in 0..steps) {
                val along = k.toFloat() / steps
                val out = length * along
                val amplitude = (quiet + tall * sample(source, along)) * taper(along) * reveal(along)
                val x = cx + side * (start + out)
                val y = cy + amplitude * sin(2 * PI.toFloat() * out / wavelength - wavePhase)
                if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
        }
        lit(1f, rowShader)
        paint.strokeWidth = stroke
        canvas.drawPath(path, paint)
    }

    /** Flat lines out from either side of the sensor that run further with the bass. */
    private fun rowHalo(canvas: Canvas, span: Float) {
        val start = rowStart()
        val bass = bassPeak(source)
        for (k in 1..HALO_RINGS) {
            lit(1f / k, rowShader)
            paint.strokeWidth = stroke
            val length = (span - start) * reveal(0f) * (HALO_REST + (1f - HALO_REST) * bass) * k / HALO_RINGS
            val y = cy + (k - 1 - (HALO_RINGS - 1) / 2f) * pitch
            for (side in SIDES) canvas.drawLine(cx + side * start, y, cx + side * (start + length), y, paint)
        }
    }

    /**
     * Success: the music eases out a little from the icon as it fades, then grows back out of it. Moves the whole
     * drawing, so every layout and style does the same. A larger burst, a thrown spring with a bloom and scalloped
     * rings round it, read as too big and cheap on the phone; this is all of it now.
     */
    private fun burst(radius: Float) {
        burstSeconds = if (ambient == 0f) burstSeconds(ripple) else -1f
        val s = burstSeconds
        if (s < 0f) return
        inner += radius * burstThrow(s)
        val left = burstLeft(s)
        fade *= left
        if (s >= RETURN_S) reach *= left
    }

    /**
     * The unlock steps' shapes alone ([unlockSteps]) round a ring at [ring] about ([centreX], [centreY]), an icon
     * [radius] across: for the charging ring, which bursts the same way ([burstThrow], [burstLeft]).
     */
    fun drawSteps(canvas: Canvas, centreX: Float, centreY: Float, radius: Float, ring: Float) {
        cx = centreX
        cy = centreY
        inner = ring
        presence = 1f
        ambient = 0f
        burstSeconds = burstSeconds(ripple)
        canvas.save()
        if (shake in 0f..1f && !SystemMotion.isReduced) {
            canvas.translate(sin(shake * SHAKE_TURNS * 2 * PI.toFloat()) * (1f - shake) * SHAKE_DP * density, 0f)
        }
        unlockSteps(canvas, radius)
        canvas.restore()
    }

    /**
     * A finger or a face being checked: a ring of soft scallops round the sensor, Material's cookie shape, that
     * breathes out of a circle and back and turns a little. Success: a tonal bloom swells out on a spring while two
     * scalloped rings, one inside the other, open out and turn opposite ways as they fade. Failure: an error ring as
     * it shakes.
     */
    private fun unlockSteps(canvas: Canvas, radius: Float) {
        paint.shader = null
        if (pulse in 0f..1f) {
            val breath = sin(PI.toFloat() * pulse)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = PULSE_DP * density
            paint.color = accent
            paint.alpha = (255 * presence * min(1f, pulse * 6f) * (1f - pulse * pulse)).toInt().coerceIn(0, 255)
            scallops(inner * (1f + PULSE_SWELL * breath), COOKIE_DEPTH * breath, PULSE_TURN * pulse)
            canvas.drawPath(path, paint)
        }
        if (shake in 0f..1f) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = PULSE_DP * density
            paint.color = error
            paint.alpha = (255 * presence * (1f - shake)).toInt()
            canvas.drawCircle(cx, cy, inner, paint)
        }
        paint.style = Paint.Style.STROKE
    }

    /** Writes into [path] a closed ring of [lobes] soft scallops [radius] round the centre, [depth] of it deep, turned [turn] radians. */
    private fun scallops(radius: Float, depth: Float, turn: Float, lobes: Int = COOKIE_LOBES) {
        path.wavyArc(cx, cy, radius, lobes, -lobes * turn, 0f, 2 * PI.toFloat()) { radius * depth }
        path.close()
    }

    /** Sets the paint's colour, [shader] and alpha, [share] of the visualizer's; white and still on the always-on display. */
    private fun lit(share: Float, shader: Shader?) {
        paint.shader = if (ambient == 1f) null else shader
        paint.color = if (color == VisualizerColor.WHITE) Color.WHITE else ambientInk(accent)
        paint.alpha = (lerp(255f, AOD_ALPHA.toFloat(), ambient) * fade * share).toInt()
    }

    private fun ambientInk(color: Int): Int {
        if (ambient == 0f) return color
        return Color.rgb(
            lerp(Color.red(color).toFloat(), 255f, ambient).roundToInt(),
            lerp(Color.green(color).toFloat(), 255f, ambient).roundToInt(),
            lerp(Color.blue(color).toFloat(), 255f, ambient).roundToInt(),
        )
    }

    private fun spectrumOrNull(): Shader? = if (color == VisualizerColor.SPECTRUM) spectrum else null

    /**
     * Makes the gradients for this geometry, when it has moved by whole pixels: the spectrum across the visualizer,
     * and for rows, their colour fading in from the disc.
     */
    private fun shaders(span: Float) {
        var key = layout.ordinal * 31L + color.ordinal
        key = key * 8191 + cx.roundToInt()
        key = key * 8191 + cy.roundToInt()
        key = key * 8191 + inner.roundToInt()
        key = key * 8191 + span.roundToInt()
        key = key * 256 + (ambient * 255).roundToInt()
        if (key == shaderKey && spectrum != null) return
        shaderKey = key
        val firstInk = ambientInk(accent)
        val secondInk = ambientInk(second)
        val thirdInk = ambientInk(third)
        val base = if (color == VisualizerColor.WHITE) Color.WHITE else firstInk
        spectrum = when (layout) {
            VisualizerLayout.CIRCULAR -> SweepGradient(cx, cy, intArrayOf(firstInk, secondInk, thirdInk, secondInk, firstInk), null)
            VisualizerLayout.HORIZONTAL -> LinearGradient(
                cx - span, cy, cx + span, cy, intArrayOf(thirdInk, secondInk, firstInk, secondInk, thirdInk), null, Shader.TileMode.CLAMP,
            )
        }
        if (layout == VisualizerLayout.HORIZONTAL && span > rowStart()) {
            val solid = withAlpha(base, 1f)
            val clear = withAlpha(base, ambient)
            val near = rowStart() / span / 2
            val far = min(0.5f, (rowStart() + ROW_FADE_DP * density) / span / 2)
            val fadeIn = LinearGradient(
                cx - span, cy, cx + span, cy,
                intArrayOf(solid, solid, clear, clear, solid, solid),
                floatArrayOf(0f, 0.5f - far, 0.5f - near, 0.5f + near, 0.5f + far, 1f),
                Shader.TileMode.CLAMP,
            )
            rowShader = if (color == VisualizerColor.SPECTRUM) ComposeShader(spectrum!!, fadeIn, PorterDuff.Mode.DST_IN) else fadeIn
        }
    }

    companion object {
        /** Levels the visualizer is drawn from, the bass first. */
        const val BANDS = 32

        /** No unlock step is playing. */
        const val OFF = 2f

        /** How small the icon's glyph gets as the icon goes minimal: still easily read. */
        const val GLYPH_SCALE = 0.72f

        /** Time constant of the icon going minimal, in ms. */
        const val MORPH_MS = 160f

        /** Material's wavy line: its wavelength and its wiggle in silence. */
        const val WAVELENGTH_DP = 28f
        const val QUIET_DP = 2.5f

        private const val MIDDLE = VisualizerStep.STOPS / 2
        private const val MAX_BARS = 160
        private const val MIN_BARS = 16
        private const val MIN_SIDE_BARS = 4
        private const val MIN_WAVES = 6
        private val SIDES = floatArrayOf(-1f, 1f)

        /** Size, thickness and spacing, one value per stop of [VisualizerStep]. */
        private val REACH = floatArrayOf(0.3f, 0.45f, 0.65f, 0.85f, 1.1f)
        private val THICKNESS_DP = floatArrayOf(1.25f, 2f, 3f, 4.25f, 6f)
        private val SPACING_DP = floatArrayOf(1f, 2.25f, 3.5f, 5.5f, 8f)

        /** How much of the arrival the sweep from the top takes; the rest, the last bars rising. */
        private const val SWEEP = 0.6f

        /** The visualizer is fully lit this much sooner than it has fully risen. */
        private const val FADE_LEAD = 1.6f

        private const val GLYPH_SHARE = 0.55f
        private const val ROW_REACH = 0.85f
        private const val AOD_ROW_REACH = 0.6f

        /** How far the wavy ring swings out and in at full level, as a share of the reach: Material keeps its waves low. */
        private const val WAVE_SWING = 0.3f
        private const val HALO_REST = 0.25f
        private const val TAPER = 0.35f
        private const val GAP_DP = 5f
        private const val HALO_RINGS = 3
        private const val BASS_BANDS = 8
        private const val AOD_ALPHA = 120
        private const val AOD_STROKE = 0.6f
        private const val AOD_REACH = 0.72f
        private const val AOD_SPACING_DP = 1.75f

        // Two crests taper to dots. The same still outline works in both layouts and all three styles.
        private val AOD_LEVELS = floatArrayOf(0.60f, 0.34f, 0.12f, 0.32f, 0.18f, 0.07f, 0.02f).let { outline ->
            FloatArray(BANDS) { band -> sample(outline, band.toFloat() / (BANDS - 1)) }
        }

        /** A row starts this far out from the disc and comes in to full colour over the next [ROW_FADE_DP]. */
        private const val ROW_GAP_DP = 6f
        private const val ROW_FADE_DP = 24f
        private const val WAVE_STEP_DP = 1.5f

        private const val PULSE_DP = 3f
        private const val PULSE_SWELL = 0.12f
        private const val PULSE_TURN = 0.5f

        /** Material's cookie: soft scallops round a circle, their depth as a share of its radius. */
        private const val COOKIE_LOBES = 9
        private const val COOKIE_DEPTH = 0.07f

        /** How long the success burst plays, in ms. */
        const val SUCCESS_MS = 1000L

        /** Seconds into the success burst at [ripple] (0 to 1 of [SUCCESS_MS]), or -1 where none plays. */
        fun burstSeconds(ripple: Float): Float = if (ripple in 0f..1f && !SystemMotion.isReduced) ripple * SUCCESS_MS / 1000f else -1f

        /** How far out what stands round the icon has eased at [s] seconds into success, as a share of the icon's radius. */
        fun burstThrow(s: Float): Float = if (s < 0f || s >= RETURN_S) 0f else OUT_REACH * decelerate(s / OUT_S)

        /** How much is left of what eased out at [s] seconds in: fading as it goes, grown back once home. */
        fun burstLeft(s: Float): Float = when {
            s < 0f -> 1f
            s >= RETURN_S -> smooth((s - RETURN_S) / (SUCCESS_MS / 1000f - RETURN_S))
            else -> 1f - decelerate(s / OUT_S)
        }

        /** Material's emphasized decelerate, near enough: quick to start, settling gently. */
        private fun decelerate(t: Float): Float = 1f - (1f - t.coerceIn(0f, 1f)).pow(3)

        /** Success: how far the music eases out, over how long, and when it grows back. */
        private const val OUT_REACH = 0.18f
        private const val OUT_S = 0.36f
        private const val RETURN_S = 0.55f

        /** Smoothstep of [t], clamped to 0..1. */
        private fun smooth(t: Float): Float = t.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
        private const val SHAKE_TURNS = 3f
        private const val SHAKE_DP = 5f

        /** Bars around a circle [length] round, [pitch] apart: an even number, so the two halves mirror. */
        fun barCount(length: Float, pitch: Float): Int =
            (((length / pitch).toInt() / 2) * 2).coerceIn(MIN_BARS, MAX_BARS)

        /** The level [along] the bands, 0 the bass and 1 the treble, read between the two nearest. */
        fun sample(levels: FloatArray, along: Float): Float {
            val at = along.coerceIn(0f, 1f) * (levels.size - 1)
            val i = floor(at).toInt().coerceAtMost(levels.size - 1)
            val next = min(i + 1, levels.size - 1)
            return levels[i] + (levels[next] - levels[i]) * (at - i)
        }

        /** How much of a row stands at [along] it: all of it by the sensor, narrowing to a point at the row's end. */
        private fun taper(along: Float): Float = cos(PI.toFloat() / 2 * along).coerceAtLeast(0f).pow(TAPER)

        private fun bassPeak(levels: FloatArray): Float {
            var peak = 0f
            for (b in 0 until BASS_BANDS) peak = max(peak, levels[b])
            return peak
        }

        fun withAlpha(color: Int, alpha: Float): Int = (color and 0xFFFFFF) or ((alpha * 255).roundToInt().coerceIn(0, 255) shl 24)

        fun lerp(from: Float, to: Float, t: Float): Float = from + (to - from) * t
    }
}

/**
 * Writes into this path Material's wavy line bent round a circle: [radius] from ([cx], [cy]), [waves] crests to a
 * full turn, starting [from] radians clockwise from the top and running [sweep] radians, each point standing
 * [amplitude] (of the radians run so far) out and in from the circle as the wave passes, the wave moved on by [phase].
 * Shared by the music's wavy ring and the charging ring.
 */
internal inline fun Path.wavyArc(
    cx: Float, cy: Float, radius: Float, waves: Int, phase: Float, from: Float, sweep: Float,
    amplitude: (Float) -> Float,
) {
    rewind()
    if (sweep <= 0f) return
    val steps = max(2, (sweep * radius / WAVY_STEP_PX).toInt())
    for (i in 0..steps) {
        val run = sweep * i / steps
        val angle = from + run
        val r = radius + amplitude(run) * sin(waves * angle - phase)
        val x = cx + r * sin(angle)
        val y = cy - r * cos(angle)
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
}

/** Length of one straight step of a [wavyArc], in pixels: short enough to read as a curve. */
@PublishedApi
internal const val WAVY_STEP_PX = 4f

/** Moments the lock icon's animations are timed from: shared by the music ([UnlockSteps]) and the charge ([ChargeEffects]). */
internal object Moments {
    /** No animation started then. */
    const val NEVER = Long.MIN_VALUE

    /** A full turn, in radians: what a running wave's phase wraps at. */
    const val TURN = (2 * PI).toFloat()

    /** How far through [duration] it is at [now] since [at], from 0 to 1 while it plays; [VisualizerPainter.OFF] if it never started. */
    fun since(now: Long, at: Long, duration: Long): Float = if (at == NEVER) VisualizerPainter.OFF else (now - at).toFloat() / duration
}

/** A step of fingerprint or face unlock. */
internal enum class UnlockStep { ACQUIRED, SUCCEEDED, FAILED }

/**
 * When each unlock step last happened, and so how far each one's animation is ([apply]) and how much the music
 * gives way to it ([duck]): fully as the step starts, back as it ends.
 */
internal class UnlockSteps {
    private var acquiredAt = Moments.NEVER
    private var succeededAt = Moments.NEVER
    private var failedAt = Moments.NEVER

    fun hear(step: UnlockStep, now: Long) {
        when (step) {
            UnlockStep.ACQUIRED -> acquiredAt = now
            UnlockStep.SUCCEEDED -> succeededAt = now
            UnlockStep.FAILED -> failedAt = now
        }
    }

    /** Hands [painter] how far through each step it is at [now]. */
    fun apply(painter: VisualizerPainter, now: Long) {
        painter.pulse = since(now, acquiredAt, PULSE_MS)
        painter.ripple = since(now, succeededAt, RIPPLE_MS)
        painter.shake = since(now, failedAt, SHAKE_MS)
    }

    /** How far the full icon is brought back for a step: fully as any starts, back as it ends. */
    fun duck(now: Long): Float = max(quiet(now), 1f - since(now, succeededAt, RIPPLE_MS).coerceIn(0f, 1f))

    /**
     * How far the music's levels give way to a step: to a check or a failure, which play on the icon itself, but not
     * to success, whose burst throws the music itself out ([VisualizerPainter]).
     */
    fun quiet(now: Long): Float = 1f - min(since(now, acquiredAt, PULSE_MS).coerceIn(0f, 1f), since(now, failedAt, SHAKE_MS).coerceIn(0f, 1f))

    fun active(now: Long): Boolean = duck(now) > 0f

    private fun since(now: Long, at: Long, duration: Long): Float = Moments.since(now, at, duration)

    private companion object {
        const val PULSE_MS = 520L
        const val RIPPLE_MS = VisualizerPainter.SUCCESS_MS
        const val SHAKE_MS = 520L
    }
}

/**
 * The levels the visualizer draws, eased toward what was last heard ([targets]): quickly up and slower down, as
 * smooth as chosen, and ducked out of the way of an unlock step; and how far the wavy lines' ripple has run
 * ([phase]), steadily and faster as the music grows.
 */
internal class VisualizerLevels(
    /** Whether animations are off, so everything stands at once where it is going; asked once per step. */
    private val reduced: () -> Boolean = { SystemMotion.isReduced },
) {
    val targets = FloatArray(VisualizerPainter.BANDS)
    val levels = FloatArray(VisualizerPainter.BANDS)

    /** Radians the wavy lines' ripple has run. */
    var phase = 0f
        private set

    /** Moves everything [dt] ms on; true while any level is still moving. */
    fun step(dt: Float, smoothing: Int, duck: Float): Boolean {
        var moving = false
        var energy = 0f
        val instant = reduced()
        for (b in levels.indices) {
            val goal = targets[b] * (1f - duck)
            val time = if (goal > levels[b]) ATTACK_MS[smoothing] else DECAY_MS[smoothing]
            val next = if (instant || time == 0f) goal else settle(levels[b], goal, dt, time)
            if (next != levels[b]) moving = true
            levels[b] = next
            energy += next
        }
        if (!instant) phase = (phase + dt / 1000f * (RIPPLE_REST + RIPPLE_ENERGY * energy / levels.size)) % Moments.TURN
        return moving
    }

    companion object {
        /** Sensitivity, one gain per stop of [VisualizerStep]. */
        val GAINS = floatArrayOf(0.6f, 0.85f, 1.1f, 1.45f, 1.9f)
        // At Balanced and below, a new hit reaches the display on the next frame.
        private val ATTACK_MS = floatArrayOf(0f, 0f, 0f, 18f, 34f)
        private val DECAY_MS = floatArrayOf(26f, 36f, 48f, 115f, 210f)
        private const val SETTLE = 0.002f
        private const val RIPPLE_REST = 4f
        private const val RIPPLE_ENERGY = 6f

        /** Moves [from] toward [to] over [dt] ms, as an exponential ease with time constant [tau] ms; at once with animations off. */
        fun ease(from: Float, to: Float, dt: Float, tau: Float): Float = if (SystemMotion.isReduced) to else settle(from, to, dt, tau)

        /**
         * Moves [presence] toward [to] at a steady rate over [ARRIVE_MS] coming and [LEAVE_MS] going, so the music
         * rising round the sensor reads as one even stroke; at once with animations off.
         */
        fun arrive(presence: Float, to: Float, dt: Float): Float = when {
            SystemMotion.isReduced -> to
            to > presence -> min(to, presence + dt / ARRIVE_MS)
            else -> max(to, presence - dt / LEAVE_MS)
        }

        /** The ms between two frames, [now] after [last]: one frame's worth after an idle stretch, not the whole of it. */
        fun frameStep(now: Long, last: Long): Float = (now - last).let { if (last == 0L || it > IDLE_MS) FRAME_MS else it.toFloat() }

        private const val ARRIVE_MS = 650f
        private const val LEAVE_MS = 450f
        private const val IDLE_MS = 100L
        private const val FRAME_MS = 16f

        private fun settle(from: Float, to: Float, dt: Float, tau: Float): Float {
            val next = to + (from - to) * exp(-dt / tau)
            return if (abs(next - to) < SETTLE) to else next
        }
    }
}
