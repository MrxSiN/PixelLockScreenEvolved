package my.github.MrxSiN.pixellockscreenevolved.host

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.view.Display
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.widget.SeekBar

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

import my.github.MrxSiN.pixellockscreenevolved.motion.ExpressiveSpring
import my.github.MrxSiN.pixellockscreenevolved.motion.SystemMotion

/**
 * The seek bar: a [SeekBar], for its range and adjustable accessibility actions, drawn as the player's own, wavy
 * while playing, with the elapsed and total times under it where there is room. Dragged, its track thickens and
 * flattens, its thumb grows and the elapsed time follows it in a pill. A drag on it belongs to it alone: neither the
 * carousel nor the lock screen's swipe takes it over. Frames run only while something moves on a lit, shown screen.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
internal class WavySeekBar(context: Context, private val onFault: (Throwable) -> Unit) : SeekBar(context) {

    private val density = resources.displayMetrics.density
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val solid = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val textSize = TEXT * resources.displayMetrics.scaledDensity
    private val wave = Path()
    private val thumbShape = RectF()
    private val pill = RectF()
    private val grab = Springy(ExpressiveSpring.FAST_SPATIAL)

    /** How far the thumb still stands from where a jump in the media put it. */
    private val glide = Springy(ExpressiveSpring.DEFAULT_SPATIAL)
    private var state: PlayerSeek? = null
    private var primary = Color.WHITE
    private var onPrimary = Color.BLACK
    private var dragging = false
    private var fraction = 0f
    private var ticked = 0
    private var downX = 0f
    private var downY = 0f
    private var amplitude = 0f
    private var phase = 0f
    private var lastFrame = 0L

    /** Holds the wave flat, while the screen wakes. */
    var held = false
        set(value) {
            field = value
            if (value) amplitude = 0f
            invalidate()
        }

    var times = true
        set(value) {
            if (field != value) invalidate()
            field = value
        }

    init {
        max = STEPS
        background = null
        thumb = null
        progressDrawable = null
        setPadding(0, 0, 0, 0)
        setOnSeekBarChangeListener(object : OnSeekBarChangeListener {
            // A finger is followed by onTouchEvent; these are the keyboard's and accessibility's steps.
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser || dragging) return
                runCatching {
                    state?.onChange?.invoke(progress / STEPS.toFloat())
                    state?.onFinished?.invoke(1f, 0f, true)
                }.onFailure(onFault)
            }

            override fun onStartTrackingTouch(bar: SeekBar) = Unit
            override fun onStopTrackingTouch(bar: SeekBar) = Unit
        })
    }

    fun show(seek: PlayerSeek, primary: Int, onPrimary: Int) {
        val first = state == null
        state = seek
        this.primary = primary
        this.onPrimary = onPrimary
        isEnabled = seek.onChange != null && seek.onFinished != null
        // A drag the media stopped taking half way is over: its end will not be heard.
        if (!isEnabled && dragging) release()
        if (!dragging) {
            val was = progress / STEPS.toFloat() + glide.value()
            progress = (seek.progress * STEPS).roundToInt()
            // A second's progress is taken as it is; a seek or another track is glided to.
            if (!first && abs(seek.progress - was) > JUMP) glide.from(was - seek.progress)
        }
        contentDescription = seek.description
        stateDescription = "${seek.elapsed} / ${seek.total}"
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        runCatching { follow(event) }.onFailure(onFault)
        return true
    }

    private fun follow(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(true)
                dragging = true
                grab.to(1f)
                glide.snap(0f)
                downX = event.x
                downY = event.y
                scrub(event.x)
                ticked = (fraction * TICKS).toInt()
            }
            MotionEvent.ACTION_MOVE -> {
                scrub(event.x)
                val tick = (fraction * TICKS).toInt()
                if (tick != ticked) {
                    ticked = tick
                    performHapticFeedback(HapticFeedbackConstants.SEGMENT_TICK)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val taken = event.actionMasked == MotionEvent.ACTION_UP
                if (taken) progress = (fraction * STEPS).roundToInt()
                release()
                state?.onFinished?.invoke(abs(event.x - downX), abs(event.y - downY), taken)
            }
        }
    }

    private fun release() {
        dragging = false
        grab.to(0f)
        invalidate()
    }

    private fun scrub(x: Float) {
        val inset = INSET * density
        fraction = ((x - inset) / (width - 2 * inset)).coerceIn(0f, 1f)
        state?.onChange?.invoke(fraction)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        runCatching { paint(canvas) }.onFailure(onFault)
    }

    private fun paint(canvas: Canvas) {
        val seek = state ?: return
        val inset = INSET * density
        val y = if (times) TOUCH * density / 2 else height / 2f
        val end = width - inset
        val shown = if (dragging) fraction else (progress / STEPS.toFloat() + glide.value()).coerceIn(0f, 1f)
        val at = inset + (end - inset) * shown
        val gripped = grab.value()
        val still = SystemMotion.isReduced
        val wavy = seek.squiggly && !dragging && !held
        val target = if (wavy) AMPLITUDE * density else 0f
        val now = SystemClock.uptimeMillis()
        val dt = if (lastFrame == 0L) 0f else ((now - lastFrame) / 1000f).coerceAtMost(MAX_STEP_S)
        lastFrame = now
        amplitude = if (still || abs(target - amplitude) < 0.5f) target else amplitude + (target - amplitude) * EASE
        val length = WAVELENGTH * density
        if (!still && wavy) phase = (phase + SystemMotion.scaled(dt) * SPEED * density) % length

        val thick = (TRACK + (TRACK_DRAGGED - TRACK) * gripped) * density
        line.strokeWidth = thick
        line.color = INACTIVE
        // The round caps grow with the track: the gap stays what it was.
        val gap = THUMB_GAP * density + (thick - TRACK * density) / 2
        if (at + gap < end) {
            canvas.drawLine(at + gap, y, end, y, line)
            solid.color = Color.WHITE
            if (at + gap + thick < end) canvas.drawCircle(end, y, DOT * density, solid)
        }
        line.color = Color.WHITE
        val stop = at - gap
        if (stop > inset) {
            if (amplitude == 0f) {
                canvas.drawLine(inset, y, stop, y, line)
            } else {
                wave.rewind()
                var x = inset
                var from = x
                wave.moveTo(x, y + amplitude * sin((x - phase) * TWO_PI / length))
                while (x < stop) {
                    x = minOf(x + STEP * density, stop)
                    val up = y + amplitude * sin((x - phase) * TWO_PI / length)
                    wave.lineTo(x, up)
                    if (x - from > WIDEST_PX && x < stop) {
                        canvas.drawPath(wave, line)
                        wave.rewind()
                        wave.moveTo(x, up)
                        from = x
                    }
                }
                canvas.drawPath(wave, line)
            }
        }
        val half = THUMB_WIDTH * density / 2
        val tall = (THUMB_HEIGHT + (THUMB_DRAGGED - THUMB_HEIGHT) * gripped) * density / 2
        thumbShape.set(at - half, y - tall, at + half, y + tall)
        solid.color = Color.WHITE
        canvas.drawRoundRect(thumbShape, half, half, solid)
        if (times) times(canvas, seek, at, gripped.coerceIn(0f, 1f))
        val moving = wavy || amplitude != target || grab.moving || glide.moving
        if (!still && moving && isShown && display?.state == Display.STATE_ON) {
            postInvalidateOnAnimation()
        } else {
            lastFrame = 0L
        }
    }

    /** The times under the track; [held], the elapsed one leaves its corner for a pill under the thumb. */
    private fun times(canvas: Canvas, seek: PlayerSeek, thumbAt: Float, held: Float) {
        val inset = INSET * density
        val end = width - inset
        label.textSize = textSize * (1f + PILL_GROWTH * held)
        val text = label.measureText(seek.elapsed)
        val half = text / 2 + PILL_SIDE * density
        val tall = PILL_HEIGHT * density / 2
        val resting = height - label.descent()
        val x = inset + text / 2 + (thumbAt.coerceIn(half, width - half) - inset - text / 2) * held
        val centre = height - tall
        val baseline = resting + (centre - (label.ascent() + label.descent()) / 2 - resting) * held
        if (held > 0f) {
            solid.color = primary
            solid.alpha = (held * 255).toInt()
            pill.set(x - half * held, centre - tall * held, x + half * held, centre + tall * held)
            canvas.drawRoundRect(pill, tall, tall, solid)
        }
        label.textAlign = Paint.Align.CENTER
        label.color = if (held > 0.5f) onPrimary else Color.WHITE
        canvas.drawText(seek.elapsed, x, baseline, label)
        label.textSize = textSize
        label.textAlign = Paint.Align.RIGHT
        label.color = Color.WHITE
        // The total gives way as the pill comes over it.
        if (x + half > end - label.measureText(seek.total)) label.alpha = ((1f - held) * 255).toInt()
        canvas.drawText(seek.total, end, resting, label)
    }

    override fun onScreenStateChanged(screenState: Int) {
        super.onScreenStateChanged(screenState)
        invalidate()
    }

    private companion object {
        const val STEPS = 1000
        const val TOUCH = 48f
        const val INSET = 20f
        const val TRACK = 5f
        const val TRACK_DRAGGED = 12f
        const val DOT = 2f
        const val THUMB_WIDTH = 5f
        const val THUMB_HEIGHT = 20f
        const val THUMB_DRAGGED = 32f
        const val THUMB_GAP = 7f
        /** The longest piece the wave is drawn in: a path over 1024 px wide is more than the GPU takes, and is drawn on the CPU every frame. */
        const val WIDEST_PX = 900f
        const val AMPLITUDE = 3f
        const val WAVELENGTH = 28f
        const val SPEED = 18f
        const val STEP = 2f
        const val TEXT = 12f
        const val PILL_GROWTH = 0.17f
        const val PILL_SIDE = 10f
        const val PILL_HEIGHT = 22f
        const val EASE = 0.2f
        const val MAX_STEP_S = 0.1f
        const val INACTIVE = 0x4DFFFFFF
        const val TWO_PI = (2 * PI).toFloat()

        /** A haptic tick at every twentieth of the track. */
        const val TICKS = 20

        /** A move of more than this share of the track at once is a jump, not playback. */
        const val JUMP = 0.03f
    }
}
