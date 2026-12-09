package my.github.MrxSiN.pixellockscreenevolved.host

import android.annotation.SuppressLint
import android.content.ContentResolver
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import android.view.ViewOutlineProvider

import kotlin.math.exp
import kotlin.math.sin

import my.github.MrxSiN.pixellockscreenevolved.host.VisualizerLevels.Companion.ease
import my.github.MrxSiN.pixellockscreenevolved.host.VisualizerPainter.Companion.lerp

/**
 * The Music visualizer page's live preview: a lock icon, as SystemUI draws it, with the visualizer around it drawn
 * by the lock screen's own [VisualizerPainter] in the look chosen, played by a made-up beat rather than the phone's
 * audio (nothing is captured in Wallpaper & style), at the sensitivity and smoothing chosen, and shrinking the icon
 * as the lock screen will when the minimal icon is on. It plays a few seconds and pauses a moment, over and over, so
 * the way the visualizer comes out of the sensor's circle and goes back into it can be seen. A tap plays an unlock's ripple and a long press a failure's
 * shake, both as the lock screen plays them. It runs only while shown.
 */
@SuppressLint("ViewConstructor")
internal class PickerVisualizerPreview(context: Context) : View(context) {

    private val painter = VisualizerPainter(context)
    private val levels = VisualizerLevels()
    private val steps = UnlockSteps()
    private val density = resources.displayMetrics.density
    private val started = SystemClock.uptimeMillis()
    private var sensitivity = VisualizerStep.STOPS / 2
    private var smoothing = VisualizerStep.STOPS / 2
    private var minimalIcon = false
    private var minimal = 0f
    private var presence = 0f
    private var lastFrame = 0L

    private val icon = PreviewLockIcon()

    init {
        setBackgroundColor(BACKGROUND)
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, CORNER_DP * density)
        }
        contentDescription = DESCRIPTION
        setOnClickListener {
            steps.hear(UnlockStep.SUCCEEDED, SystemClock.uptimeMillis())
            invalidate()
        }
        setOnLongClickListener {
            steps.hear(UnlockStep.FAILED, SystemClock.uptimeMillis())
            invalidate()
            true
        }
    }

    /** Takes the settings as they stand now. */
    fun read(resolver: ContentResolver) {
        painter.read(resolver)
        sensitivity = VisualizerStep.SENSITIVITY.get(resolver)
        smoothing = VisualizerStep.SMOOTHING.get(resolver)
        minimalIcon = VisualizerMinimalIcon.isOn(resolver)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        val dt = VisualizerLevels.frameStep(now, lastFrame)
        lastFrame = now
        beat((now - started) / 1000f)
        val playing = (now - started) % CYCLE_MS < PLAY_MS
        if (!playing) levels.targets.fill(0f)
        val target = if (playing) 1f else 0f
        presence = VisualizerLevels.arrive(presence, target, dt)
        val duck = steps.duck(now)
        levels.step(dt, smoothing, duck)
        val wantMinimal = if (minimalIcon) target * (1f - duck) else 0f
        minimal = if (duck > 0f) wantMinimal else ease(minimal, wantMinimal, dt, VisualizerPainter.MORPH_MS)

        val cx = width / 2f
        val cy = height / 2f
        val radius = ICON_RADIUS_DP * density
        steps.apply(painter, now)
        painter.draw(canvas, cx, cy, radius, width / 2f - EDGE_DP * density, levels, presence, minimal * presence)
        icon.draw(canvas, cx, cy, radius, minimal * presence)
        if (!isShown) return
        val still = !playing && presence < STILL && minimal < STILL && painter.pulse !in 0f..1f &&
            painter.ripple !in 0f..1f && painter.shake !in 0f..1f
        // Between plays nothing moves: wait for the next one (a tap invalidates at once) rather than redraw the page each frame.
        if (still) postInvalidateDelayed(CYCLE_MS - (now - started) % CYCLE_MS) else postInvalidateOnAnimation()
    }

    /** A made-up beat at 120 a minute: the bass thumping on it, the rest drifting, as the sensitivity scales it. */
    private fun beat(seconds: Float) {
        val gain = VisualizerLevels.GAINS[sensitivity]
        val thump = exp(-((seconds % BEAT_S) / THUMP_S))
        for (b in levels.targets.indices) {
            val along = b.toFloat() / (levels.targets.size - 1)
            val drift = 0.5f + 0.5f * sin(seconds * (2.1f + 5f * along) + b * 1.7f)
            levels.targets[b] = (gain * (0.12f + 0.55f * thump * (1f - along * 0.6f) + 0.3f * drift * (0.4f + 0.6f * along))).coerceIn(0f, 1f)
        }
    }

    private companion object {
        const val DESCRIPTION = "Music visualizer preview. Tap to see an unlock, touch and hold to see a failed one."
        const val BACKGROUND = PreviewLockIcon.BACKGROUND
        const val CORNER_DP = 24f
        const val EDGE_DP = 12f
        const val ICON_RADIUS_DP = PreviewLockIcon.RADIUS_DP
        const val BEAT_S = 0.5f
        const val THUMP_S = 0.11f
        const val PLAY_MS = 6000L
        const val CYCLE_MS = 7600L
        const val STILL = 0.002f
    }
}

/** The lock screen's icon as the previews draw it: a dark circle with an open padlock, the circle fading and the lock shrinking as it goes [minimal]. */
internal class PreviewLockIcon {
    private val circle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = CIRCLE }
    private val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        strokeCap = Paint.Cap.ROUND
    }
    private val body = RectF()
    private val shackle = RectF()

    /** Draws the icon at ([cx], [cy]), its circle [radius] wide; [minimal] 0 as SystemUI draws it, 1 shrunk, [withCircle] false as on the always-on display. */
    fun draw(canvas: Canvas, cx: Float, cy: Float, radius: Float, minimal: Float = 0f, withCircle: Boolean = true) {
        if (withCircle) {
            circle.alpha = (255 * (1f - minimal)).toInt()
            canvas.drawCircle(cx, cy, radius, circle)
        }
        val r = radius * lerp(1f, VisualizerPainter.GLYPH_SCALE, minimal) * LOCK_SHARE
        mark.strokeWidth = r * STROKE_SHARE
        body.set(cx - r * 0.6f, cy - r * 0.1f, cx + r * 0.6f, cy + r * 0.85f)
        canvas.drawRoundRect(body, r * 0.18f, r * 0.18f, mark)
        // The shackle stands open, to the right, as SystemUI's unlocked glyph.
        shackle.set(cx + r * 0.05f, cy - r * 0.85f, cx + r * 0.75f, cy - r * 0.15f)
        canvas.drawArc(shackle, 180f, 180f, false, mark)
        canvas.drawLine(cx + r * 0.75f, cy - r * 0.5f, cx + r * 0.75f, cy - r * 0.3f, mark)
        canvas.drawCircle(cx, cy + r * 0.38f, r * 0.06f, mark)
    }

    companion object {
        const val BACKGROUND = 0xFF0E0E12.toInt()
        const val CIRCLE = 0xFF1F1F1F.toInt()
        const val RADIUS_DP = 36f
        private const val LOCK_SHARE = 0.42f
        private const val STROKE_SHARE = 0.16f
    }
}
