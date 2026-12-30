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
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

import my.github.MrxSiN.pixellockscreenevolved.motion.SystemMotion

/**
 * Draws the music visualizer: the one drawing SystemUI's lock screen shows ([VisualizerRing]) and Wallpaper &
 * style previews ([PickerVisualizerPreview]), so the preview is what the lock screen will show.
 *
 * It follows Material 3 Expressive: flat tonal colour (or the wallpaper's colours, one into the next), pill
 * shapes, soft cookie scallops, and the wavy line of Material's progress indicators, the squiggle of Pixel's own media
 * player. Everything stands around the lock icon, which SystemUI centres on the fingerprint sensor:
 *
 * - **Circular**: pill bars standing out round the sensor, a wavy ring round it, three translucent cookies layered
 *   behind it that bloom with the bass, mids and treble, or an analyser's columns of pill segments under peak dots.
 * - **Horizontal**: pill bars or a wavy line either side of it, layered soft hills growing out of its sides, or the
 *   analyser's columns across the width under peak caps; narrowing at the screen's edge.
 *
 * On the always-on display only lines are drawn: Bloom its back shape's outline, Spectrum its floor and its skyline.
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

    /** How far the music has made way for the charge round the icon, 0 to 1, which then takes all up to [taken] from the centre. */
    var room = 0f
    var taken = 0f

    private val density = context.resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val lines = FloatArray(MAX_BARS * 4)
    private val path = Path().apply { fillType = Path.FillType.EVEN_ODD }

    /** The analyser's columns this frame: the segments each has lit, and how many segments up its peak stands. */
    private val litRows = IntArray(MAX_COLUMNS)
    private val caps = FloatArray(MAX_COLUMNS)
    private val accent = context.getColor(android.R.color.system_accent1_200)
    private val second = context.getColor(android.R.color.system_accent2_200)
    private val third = context.getColor(android.R.color.system_accent3_200)
    private val error = context.getColor(android.R.color.system_error_200)

    private var gradient: Shader? = null

    /** The horizontal rows' colour: clear by the disc, full a little out from it. */
    private var rowShader: Shader? = null
    private var shaderKey = 0L

    // What one draw stands on, set at its start so the parts below need no long lists of arguments.
    private var cx = 0f
    private var cy = 0f
    private var inner = 0f
    private var disc = 0f
    private var thrown = 0f
    private var reach = 0f

    /** Where the music would start and how far it would reach with nothing to make way for: what counts are taken from, so none changes on the way. */
    private var ownInner = 0f
    private var ownReach = 0f
    private var stroke = 0f
    private var pitch = 0f
    private var presence = 0f
    private var fade = 0f
    private var ambient = 0f
    private val blendedLevels = FloatArray(BANDS)
    private val blendedPeaks = FloatArray(BANDS)
    private var wavePhase = 0f
    private var drift = 0f
    private lateinit var source: FloatArray
    private lateinit var peaks: FloatArray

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
     * the icon has shrunk to its glyph. [ambient] blends from the live spectrum at 0 to the still, dim outline at 1;
     * the levels stay the outline's until the music is [heard].
     */
    fun draw(
        canvas: Canvas, centreX: Float, centreY: Float, radius: Float, halfWidth: Float,
        levels: VisualizerLevels, presence: Float, minimal: Float, ambient: Float = 0f, heard: Float = 1f,
    ) {
        if (presence <= 0f || radius <= 0f) return
        val outlined = 1f - (1f - ambient) * heard
        source = still(levels.levels, blendedLevels, outlined)
        peaks = still(levels.peaks, blendedPeaks, outlined)
        disc = radius
        cx = centreX
        cy = centreY
        this.ambient = ambient
        this.presence = presence
        fade = min(1f, presence * FADE_LEAD)
        val base = if (layout == VisualizerLayout.CIRCULAR) radius else lerp(radius, radius * GLYPH_SHARE, minimal)
        ownInner = base + GAP_DP * density
        ownReach = radius * REACH[size] * lerp(1f, AOD_REACH, ambient)
        val pushed = room * max(0f, taken - base)
        inner = ownInner + pushed
        // Round the icon it gets shorter by as much, down to the smallest size, so it takes little more room than on its own.
        reach = if (layout == VisualizerLayout.CIRCULAR) max(min(ownReach, radius * REACH[0]), ownReach - pushed) else ownReach
        stroke = THICKNESS_DP[thickness] * density * lerp(1f, AOD_STROKE, ambient)
        pitch = stroke + (SPACING_DP[spacing] + AOD_SPACING_DP * ambient) * density
        wavePhase = levels.phase
        drift = levels.drift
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
                VisualizerStyle.BLOOM -> ringBloom(canvas)
                VisualizerStyle.SPECTRUM -> ringSpectrum(canvas)
            }
            VisualizerLayout.HORIZONTAL -> if (span > rowStart()) {
                when (style) {
                    VisualizerStyle.BARS -> rowBars(canvas, span)
                    VisualizerStyle.WAVE -> rowWave(canvas, span)
                    VisualizerStyle.BLOOM -> rowBloom(canvas, span)
                    VisualizerStyle.SPECTRUM -> rowSpectrum(canvas, span)
                }
            }
        }
        if (ambient == 0f) unlockSteps(canvas, radius)
        canvas.restore()
    }

    /** [live] blended toward the still outline by [by], into [blended] where it is between the two. */
    private fun still(live: FloatArray, blended: FloatArray, by: Float): FloatArray = when (by) {
        0f -> live
        1f -> AOD_LEVELS
        else -> blended.apply { for (b in indices) this[b] = lerp(live[b], AOD_LEVELS[b], by) }
    }

    /** How far the music has risen at [along] the bands: the top of the circle, or the sensor, first. */
    private fun reveal(along: Float): Float {
        val t = ((presence - along * SWEEP) / (1f - SWEEP)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** Pill bars standing out round the sensor, mirrored about its top: the bass meets itself there, the treble below. */
    private fun ringBars(canvas: Canvas) {
        val n = barCount(2 * PI.toFloat() * ownInner, pitch)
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
        lit(1f, gradientOrNull())
        paint.strokeWidth = stroke
        canvas.drawLines(lines, 0, j, paint)
    }

    /** Material's circular wavy indicator round the sensor: a ripple running round it, taller where its band is louder. */
    private fun ringWave(canvas: Canvas) {
        val quiet = QUIET_DP * density
        val swing = reach * WAVE_SWING
        val middle = inner + quiet + swing
        val waves = max(MIN_WAVES, (2 * PI.toFloat() * (ownInner + quiet + ownReach * WAVE_SWING) / (WAVELENGTH_DP * density)).roundToInt())
        lit(1f, gradientOrNull())
        paint.strokeWidth = stroke
        // By quarters, each within what the GPU takes (see [quarters]); translucent, their ends would show where they meet.
        val pieces = if (paint.alpha == 255) 4 else 1
        val sweep = Moments.TURN / pieces
        for (piece in 0 until pieces) {
            val start = sweep * piece
            path.wavyArc(cx, cy, middle, waves, wavePhase, start, sweep) { run ->
                // Mirrored about the top, as the bars are.
                val from = ((start + run) / PI.toFloat()).let { if (it <= 1f) it else 2f - it }
                (quiet + swing * sample(source, from)) * reveal(from)
            }
            canvas.drawPath(path, paint)
        }
    }

    /**
     * Three cookies layered behind the icon, back to front: the bass a big slow one of few scallops, the mids, the
     * treble a small quick one, each swelling and deepening with its own bands and turning against its neighbour. Each
     * is open in the middle, so only the icon stands there, minimal or not.
     */
    private fun ringBloom(canvas: Canvas) {
        val hole = inner - GAP_DP * density - 1f
        val pieces = if (quarters()) 4 else 1
        for (k in BLOOM_LOBES.indices) {
            val level = bandPeak(source, BLOOM_BANDS[k], BLOOM_BANDS[k + 1])
            val rest = BLOOM_REST + (BLOOM_LOBES.size - 1 - k) * BLOOM_SPREAD[spacing]
            val crest = inner + disc * BLOOM_ROOM + reach * (rest + BLOOM_SWELL * level)
            val depth = reach * (BLOOM_LOBE_DEPTH + BLOOM_LOBE_DEEPEN * level) * BLOOM_DEPTH[k]
            val lobes = BLOOM_LOBES[k]
            val steps = lobes * LOBE_STEPS
            for (piece in 0 until pieces) {
                val first = steps * piece / pieces
                path.rewind()
                for (i in first..first + steps / pieces) {
                    val angle = Moments.TURN * i / steps
                    val along = min(angle, Moments.TURN - angle) / PI.toFloat()
                    val full = crest - depth * (1f - softLobe(lobes * (angle - BLOOM_TURNS[k] * drift)))
                    val r = lerp(hole, full, reveal(along))
                    val x = cx + r * sin(angle)
                    val y = cy - r * cos(angle)
                    if (i == first) path.moveTo(x, y) else path.lineTo(x, y)
                }
                if (pieces > 1) path.arcTo(cx - hole, cy - hole, cx + hole, cy + hole, 90f * piece, -90f, false)
                path.close()
                outline(canvas, k)
                if (pieces == 1 && ambient < 1f) path.addCircle(cx, cy, hole, Path.Direction.CW)
                fill(canvas, k)
            }
        }
    }

    /**
     * Whether Bloom's fills are drawn in pieces cut through the icon's middle. The GPU takes a path of up to 1024 px a
     * side and 256 x 256 px in all (Skia's path atlas); a larger one is drawn on the CPU and uploaded, every frame
     * (MEASURED: a tenth of SystemUI's CPU time while music plays). Translucent pieces join unseen only where the cut
     * falls between two pixels, so not on the way to the always-on display, which turns and scales the drawing.
     */
    private fun quarters() = ambient == 0f && cx % 1f == 0f && cy % 1f == 0f

    /** On the way to the always-on display, Bloom's back shape, as [path] stands, drawn as the one thin line left there. */
    private fun outline(canvas: Canvas, layer: Int) {
        if (layer != 0 || ambient == 0f) return
        lit(ambient, null)
        paint.strokeWidth = AOD_LINE_DP * density
        canvas.drawPath(path, paint)
    }

    /** Fills [path] as Bloom's [layer], translucent so the layers build tones where they overlap. */
    private fun fill(canvas: Canvas, layer: Int) {
        if (ambient == 1f) return
        val ink = if (color != VisualizerColor.MULTICOLOR) accent else when (layer) {
            0 -> third
            1 -> second
            else -> accent
        }
        lit((if (color == VisualizerColor.WHITE) BLOOM_WHITE_ALPHA else BLOOM_ALPHA)[layer] * (1f - ambient), null, ink)
        paint.style = Paint.Style.FILL
        canvas.drawPath(path, paint)
        paint.style = Paint.Style.STROKE
    }

    /** The analyser round the sensor: columns of pill segments stacking outward, a peak dot over each, the bass at the top. */
    private fun ringSpectrum(canvas: Canvas) {
        val wide = THICKNESS_DP[thickness] * COLUMN_SHARE * density
        val tall = max(SEGMENT_MIN_DP * density, wide * SEGMENT_SHARE)
        val gap = max(SEGMENT_GAP_DP * density, tall * SEGMENT_SHARE)
        // Counted from the lock screen's look, so nothing jumps on the way to the always-on display.
        val rows = segmentCount(disc * (RING_BASE + REACH[size]) + gap, tall + gap)
        val base = disc * RING_BASE * lerp(1f, AOD_REACH, ambient)
        val step = (base + reach) / rows
        // Flatter where the columns have less room to stand in.
        val flat = tall * (base + reach) / (base + ownReach)
        val pitch = wide + SPACING_DP[spacing] * density
        val n = min(MAX_RING_COLUMNS, barCount(2 * PI.toFloat() * (disc + GAP_DP * density), pitch))
        val half = n / 2
        for (i in 0 until n) column(i, (if (i < half) i else n - 1 - i).toFloat() / (half - 1), rows)

        fun segment(up: Float, i: Int, width: Float, from: Int): Int {
            val angle = (-PI / 2 + (i + 0.5) * 2 * PI / n).toFloat()
            val c = cos(angle)
            val s = sin(angle)
            val r = inner + (up + 0.5f) * step
            // Segments widen as they stand further out, as the columns fan apart.
            val side = max(DOT_PX, width * r / inner)
            var j = from
            lines[j++] = cx + c * r - s * side
            lines[j++] = cy + s * r + c * side
            lines[j++] = cx + c * r + s * side
            lines[j++] = cy + s * r - c * side
            return j
        }
        val across = max(0f, wide - flat) / 2
        for (row in 0 until if (ambient < 1f) rows else 1) {
            var j = 0
            for (i in 0 until n) if (row < litRows[i]) j = segment(row.toFloat(), i, across, j)
            segments(canvas, row, rows, flat, j)
        }
        var j = 0
        for (i in 0 until n) if (litRows[i] > 0) j = segment(caps[i], i, across * ambient, j)
        peakCaps(canvas, flat * DOT_SHARE, j)
    }

    /** The analyser across the width: columns of pill segments standing on one floor, a peak cap over each, the bass by the centre. */
    private fun rowSpectrum(canvas: Canvas, span: Float) {
        val start = rowStart()
        val want = THICKNESS_DP[thickness] * COLUMN_SHARE * density
        val tall = max(SEGMENT_MIN_DP * density, want * SEGMENT_SHARE)
        val gap = max(SEGMENT_GAP_DP * density, tall * SEGMENT_SHARE)
        val rows = segmentCount(disc * (1f + REACH[size] * ROW_SPECTRUM_REACH) + gap, tall + gap)
        val extent = disc * lerp(1f, AOD_REACH, ambient) + reach * ROW_SPECTRUM_REACH
        val step = extent / rows
        val floor = cy + extent / 2
        val n = ((span - ownStart()) / (want + SPACING_DP[spacing] * density)).toInt().coerceIn(MIN_SIDE_BARS, MAX_COLUMNS / 2)
        val pitch = (span - start) / n
        val wide = min(want, pitch - density)
        for (k in 0 until n) column(k, k.toFloat() / (n - 1), rows)

        fun segment(k: Int, up: Float, half: Float, from: Int): Int {
            val y = floor - (up + 0.5f) * step
            var j = from
            for (side in SIDES) {
                val x = cx + side * (start + (k + 0.5f) * pitch)
                lines[j++] = x - half
                lines[j++] = y
                lines[j++] = x + half
                lines[j++] = y
            }
            return j
        }
        for (row in 0 until if (ambient < 1f) rows else 1) {
            var j = 0
            for (k in 0 until n) if (row < litRows[k]) j = segment(k, row.toFloat(), max(DOT_PX, (wide - tall) / 2), j)
            segments(canvas, row, rows, tall, j)
        }
        var j = 0
        for (k in 0 until n) if (litRows[k] > 0) j = segment(k, caps[k], max(DOT_PX, (wide - tall * CAP_SHARE) / 2), j)
        peakCaps(canvas, tall * CAP_SHARE, j)
    }

    /** Reads column [i], [along] the bands, into [litRows] and [caps]: a floor segment at least, once it has risen at all. */
    private fun column(i: Int, along: Float, rows: Int) {
        val shown = reveal(along)
        litRows[i] = (litSegments(sample(source, along), rows) * shown).roundToInt()
        caps[i] = max(litRows[i].toFloat(), min(1f, sample(peaks, along)) * rows * shown)
    }

    /** Draws one [row] of the analyser's segments, brighter the higher; the floor row thins to stay on the always-on display. */
    private fun segments(canvas: Canvas, row: Int, rows: Int, tall: Float, count: Int) {
        if (count == 0) return
        val bright = SEGMENT_ALPHA + (1f - SEGMENT_ALPHA) * row / rows
        lit(if (row == 0) lerp(bright, 1f, ambient) else bright * (1f - ambient), analyserShader())
        paint.strokeWidth = if (row == 0) lerp(tall, AOD_LINE_DP * density, ambient) else tall
        canvas.drawLines(lines, 0, count, paint)
    }

    /** Draws the peak caps, or dots, always lit in full. */
    private fun peakCaps(canvas: Canvas, tall: Float, count: Int) {
        if (count == 0) return
        lit(1f, analyserShader())
        paint.strokeWidth = lerp(tall, AOD_LINE_DP * density, ambient)
        canvas.drawLines(lines, 0, count, paint)
    }

    private fun analyserShader(): Shader? = if (layout == VisualizerLayout.HORIZONTAL) rowShader else gradientOrNull()

    /** Where a horizontal row begins, out from the centre. */
    private fun rowStart() = inner + ROW_GAP_DP * density
    private fun ownStart() = ownInner + ROW_GAP_DP * density

    /** Pill bars either side of the sensor, up and down from its middle, the bass nearest it. */
    private fun rowBars(canvas: Canvas, span: Float) {
        val start = rowStart()
        val n = ((span - ownStart()) / pitch).toInt().coerceIn(MIN_SIDE_BARS, MAX_BARS / 2)
        // As many bars closer together where the row starts further out.
        val pitch = pitch * (span - start) / (span - ownStart())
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
        val steps = (length / (WAVE_STEP_DP * density)).toInt().coerceIn(2, lines.size - 1)
        for (k in 0..steps) {
            val along = k.toFloat() / steps
            val amplitude = (quiet + tall * sample(source, along)) * taper(along) * reveal(along)
            lines[k] = cy + amplitude * sin(2 * PI.toFloat() * length * along / wavelength - wavePhase)
        }
        lit(1f, rowShader)
        paint.strokeWidth = stroke
        // A path a side: one as wide as the screen is more than the GPU takes, and was drawn on the CPU every frame.
        for (side in SIDES) {
            path.rewind()
            path.moveTo(cx + side * start, lines[0])
            for (k in 1..steps) path.lineTo(cx + side * (start + length * k / steps), lines[k])
            canvas.drawPath(path, paint)
        }
    }

    /**
     * Bloom's layers as soft hills growing out of both sides of the icon, mirrored about its middle and tapering to the
     * row's end: long slow hills for the bass at the back, short quick ones for the treble in front, drifting against
     * each other.
     */
    private fun rowBloom(canvas: Canvas, span: Float) {
        // Behind the icon's circle, or just clear of the glyph; clear of the whole icon on the always-on display.
        val tip = lerp(disc * ROW_TIP + thrown, inner, max(ambient, room))
        val length = span - tip
        val tall = (disc * HILL_ROOM + reach) * lerp(1f, AOD_HILL, ambient)
        val steps = (length / (HILL_STEP_DP * density)).toInt().coerceIn(2, lines.size - 1)
        // Each side in two, cut on a whole pixel.
        val pieces = if (quarters()) 2 else 1
        fun out(step: Int): Float = (tip + length * step / steps).let { if (pieces == 2 && step == steps / 2) it.roundToInt().toFloat() else it }
        for (k in BLOOM_LOBES.indices) {
            val from = BLOOM_BANDS[k]
            val until = BLOOM_BANDS[k + 1]
            val level = bandPeak(source, from, until)
            val rest = HILL_REST + (BLOOM_LOBES.size - 1 - k) * BLOOM_SPREAD[spacing]
            val wavelength = BLOOM_WAVELENGTH_DP[k] * density
            val phase = BLOOM_TURNS[k] * drift * HILL_DRIFT + k * HILL_OFFSET

            fun height(step: Int): Float {
                val along = step.toFloat() / steps
                val out = length * along
                val local = (level + sample(source, (from + along * (until - 1 - from)) / (BANDS - 1))) / 2
                val valley = (1f - cos(Moments.TURN * out / wavelength - phase)) / 2
                return tall * (rest + HILL_SWELL * local) * (1f - (HILL_DEPTH + HILL_DEEPEN * local) * valley) *
                    smooth(out / (disc * HILL_RISE)) * taper(along) * reveal(along)
            }
            for (i in 0..steps) lines[i] = height(i)
            for (side in SIDES) for (piece in 0 until pieces) {
                val first = steps * piece / pieces
                val last = steps * (piece + 1) / pieces
                path.rewind()
                path.moveTo(cx + side * out(first), cy - lines[first])
                for (i in first + 1..last) path.lineTo(cx + side * out(i), cy - lines[i])
                for (i in last downTo first) path.lineTo(cx + side * out(i), cy + lines[i])
                path.close()
                outline(canvas, k)
                fill(canvas, k)
            }
        }
    }

    /**
     * Success: the music eases out a little from the icon as it fades, then grows back out of it. Moves the whole
     * drawing, so every layout and style does the same. A larger burst, a thrown spring with a bloom and scalloped
     * rings round it, read as too big and cheap on the phone; this is all of it now.
     */
    private fun burst(radius: Float) {
        thrown = 0f
        burstSeconds = if (ambient == 0f) burstSeconds(ripple) else -1f
        val s = burstSeconds
        if (s < 0f) return
        thrown = radius * burstThrow(s)
        inner += thrown
        val left = burstLeft(s)
        fade *= left
        if (s >= RETURN_S) reach *= left
    }

    /**
     * The unlock steps' shapes alone ([unlockSteps]) round a ring at [ring] about ([centreX], [centreY]), an icon
     * [radius] across: for the charge, which bursts the same way ([burstThrow], [burstLeft]).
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

    /** Sets the paint's [ink], [shader] and alpha, [share] of the visualizer's; white and still on the always-on display. */
    private fun lit(share: Float, shader: Shader?, ink: Int = accent) {
        paint.shader = if (ambient == 1f) null else shader
        paint.color = if (color == VisualizerColor.WHITE) Color.WHITE else ambientInk(ink)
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

    private fun gradientOrNull(): Shader? = if (color == VisualizerColor.MULTICOLOR) gradient else null

    /**
     * Makes the gradients for this geometry, when it has moved by whole pixels: the colours across the visualizer,
     * and for rows, their colour fading in from the disc. On the way to or from the always-on display everything moves
     * with every frame, and they are made in [SHADER_STEPS] steps: one each frame had SystemUI collect garbage as it woke.
     */
    private fun shaders(span: Float) {
        var key = layout.ordinal * 31L + color.ordinal
        key = key * 8191 + cx.roundToInt()
        key = key * 8191 + cy.roundToInt()
        key = key * 8191 + if (ambient > 0f) 0 else inner.roundToInt()
        key = key * 8191 + if (ambient > 0f) 0 else span.roundToInt()
        key = key * 256 + ceil(ambient * SHADER_STEPS).toInt()
        if (key == shaderKey && gradient != null) return
        shaderKey = key
        val firstInk = ambientInk(accent)
        val secondInk = ambientInk(second)
        val thirdInk = ambientInk(third)
        val base = if (color == VisualizerColor.WHITE) Color.WHITE else firstInk
        gradient = when (layout) {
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
            rowShader = if (color == VisualizerColor.MULTICOLOR) ComposeShader(gradient!!, fadeIn, PorterDuff.Mode.DST_IN) else fadeIn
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

        private const val SHADER_STEPS = 16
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
        private const val TAPER = 0.35f
        private const val GAP_DP = 5f
        private const val AOD_ALPHA = 120
        private const val AOD_STROKE = 0.6f
        private const val AOD_REACH = 0.72f
        private const val AOD_SPACING_DP = 1.75f
        private const val AOD_LINE_DP = 1.25f

        /** Bloom's layers, back to front: scallops each, the bands each follows, and turns per turn of the drift (whole, so it wraps unseen). */
        private val BLOOM_LOBES = intArrayOf(6, 9, 12)
        private val BLOOM_BANDS = intArrayOf(0, 8, 20, BANDS)
        private val BLOOM_TURNS = floatArrayOf(1f, -1f, 2f)
        private val BLOOM_DEPTH = floatArrayOf(1f, 0.85f, 0.65f)
        private val BLOOM_ALPHA = floatArrayOf(0.28f, 0.4f, 0.66f)
        private val BLOOM_WHITE_ALPHA = floatArrayOf(0.14f, 0.2f, 0.38f)

        /** How far apart the layers stand, one share of the reach per stop of [VisualizerStep]. */
        private val BLOOM_SPREAD = floatArrayOf(0.07f, 0.11f, 0.16f, 0.21f, 0.26f)

        /** A cookie: room past the icon (of its radius); its rest, swell and scallop depth, at rest and deepening (of the reach). */
        private const val BLOOM_ROOM = 0.08f
        private const val BLOOM_REST = 0.08f
        private const val BLOOM_SWELL = 0.7f
        private const val BLOOM_LOBE_DEPTH = 0.2f
        private const val BLOOM_LOBE_DEEPEN = 0.24f
        private const val LOBE_STEPS = 16
        private const val LOBE_ROUNDING = 0.12f

        /** The hills: wavelengths, where they start and how fast they rise (of the icon's radius), and their shape. */
        private val BLOOM_WAVELENGTH_DP = floatArrayOf(104f, 70f, 46f)
        private const val ROW_TIP = 0.3f
        private const val HILL_RISE = 0.9f
        private const val HILL_ROOM = 0.45f
        private const val HILL_REST = 0.1f
        private const val HILL_SWELL = 0.5f
        private const val HILL_DEPTH = 0.4f
        private const val HILL_DEEPEN = 0.3f
        private const val HILL_DRIFT = 3f
        private const val HILL_OFFSET = 1.9f
        private const val HILL_STEP_DP = 3f
        private const val AOD_HILL = 0.8f

        /** The analyser: column width (of the thickness), segment height and gap, and its peak caps and dots. */
        private const val COLUMN_SHARE = 2.2f
        private const val SEGMENT_SHARE = 0.45f
        private const val SEGMENT_MIN_DP = 2f
        private const val SEGMENT_GAP_DP = 1.5f
        private const val SEGMENT_ALPHA = 0.55f
        private const val MIN_SEGMENTS = 3
        private const val MAX_SEGMENTS = 16
        private const val MAX_COLUMNS = 80
        private const val MAX_RING_COLUMNS = 72
        private const val RING_BASE = 0.25f
        private const val ROW_SPECTRUM_REACH = 1.1f
        private const val CAP_SHARE = 0.7f
        private const val DOT_SHARE = 1.25f

        /** Half a line short enough to read as a dot under its round caps, long enough to be drawn at all. */
        private const val DOT_PX = 0.05f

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

        /** Segments in a column [length] tall, [pitch] apart. */
        fun segmentCount(length: Float, pitch: Float): Int = (length / pitch).toInt().coerceIn(MIN_SEGMENTS, MAX_SEGMENTS)

        /** Of [count] segments, those [level] lights: the floor one at least. */
        fun litSegments(level: Float, count: Int): Int = (level * count).roundToInt().coerceIn(1, count)

        /** A cookie's edge at [angle] through one scallop, 1 on its crown and 0 in the valley: broad crowns, soft narrow valleys. */
        fun softLobe(angle: Float): Float {
            val low = sqrt(LOBE_ROUNDING)
            return (sqrt((1f + cos(angle)) / 2 + LOBE_ROUNDING) - low) / (sqrt(1f + LOBE_ROUNDING) - low)
        }

        /** How much of a row stands at [along] it: all of it by the sensor, narrowing to a point at the row's end. */
        private fun taper(along: Float): Float = cos(PI.toFloat() / 2 * along).coerceAtLeast(0f).pow(TAPER)

        /** The loudest of bands [from] until [until]. */
        private fun bandPeak(levels: FloatArray, from: Int, until: Int): Float {
            var peak = 0f
            for (b in from until until) peak = max(peak, levels[b])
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
 * Shared by the music's wavy ring and the charge's wavy lines.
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
 * smooth as chosen, and ducked out of the way of an unlock step; each band's peak ([peaks]), held a moment and then
 * falling; and how far the wavy lines' ripple has run ([phase]) and Bloom's shapes have turned ([drift]), steadily and
 * faster as the music grows. With animations off the peaks sit on their levels and nothing runs.
 */
internal class VisualizerLevels(
    /** Whether animations are off, so everything stands at once where it is going; asked once per step. */
    private val reduced: () -> Boolean = { SystemMotion.isReduced },
) {
    val targets = FloatArray(VisualizerPainter.BANDS)
    val levels = FloatArray(VisualizerPainter.BANDS)
    val peaks = FloatArray(VisualizerPainter.BANDS)
    private val held = FloatArray(VisualizerPainter.BANDS)
    private val falling = FloatArray(VisualizerPainter.BANDS)

    /** Radians the wavy lines' ripple has run. */
    var phase = 0f
        private set

    /** Radians Bloom's slow turn has run. */
    var drift = 0f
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
            if (instant || next >= peaks[b]) {
                peaks[b] = next
                held[b] = PEAK_HOLD_MS
                falling[b] = 0f
                continue
            }
            moving = true
            if (held[b] > 0f) {
                held[b] -= dt
            } else {
                falling[b] += PEAK_GRAVITY * dt / 1000f
                peaks[b] = max(next, peaks[b] - falling[b] * dt / 1000f)
            }
        }
        if (!instant) {
            phase = (phase + dt / 1000f * (RIPPLE_REST + RIPPLE_ENERGY * energy / levels.size)) % Moments.TURN
            drift = (drift + dt / 1000f * (DRIFT_REST + DRIFT_ENERGY * energy / levels.size)) % Moments.TURN
        }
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
        private const val DRIFT_REST = 0.2f
        private const val DRIFT_ENERGY = 0.6f

        /** A peak holds this long, then falls this much faster each second, in levels. */
        private const val PEAK_HOLD_MS = 350f
        private const val PEAK_GRAVITY = 2.5f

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
