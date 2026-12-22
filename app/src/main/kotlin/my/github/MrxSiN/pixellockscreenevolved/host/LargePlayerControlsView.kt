package my.github.MrxSiN.pixellockscreenevolved.host

import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.SystemClock
import android.view.Display
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.SeekBar

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

import my.github.MrxSiN.pixellockscreenevolved.motion.ExpressiveSpring
import my.github.MrxSiN.pixellockscreenevolved.motion.SystemMotion

/** A button as SystemUI's player describes it; [icon] tells one picture from another, [onClick] null when disabled. */
internal class PlayerButton(
    val icon: Any,
    val drawable: (Context) -> Drawable?,
    val description: (Context) -> CharSequence?,
    val onClick: (() -> Unit)?,
)

/** The seek bar as SystemUI's player describes it; the callbacks are null where the media cannot be scrubbed. */
internal class PlayerSeek(
    val progress: Float,
    val squiggly: Boolean,
    val elapsed: String,
    val total: String,
    val description: String?,
    val onChange: ((Float) -> Unit)?,
    /** The drag's distances, and whether it is to be taken rather than dropped. */
    val onFinished: ((Float, Float, Boolean) -> Unit)?,
)

/** Everything the large controls show: the card's own transport, seek bar, additional actions and colours. */
internal class PlayerModel(
    val play: PlayerButton?,
    val playing: Boolean,
    val buffering: Boolean,
    val previous: PlayerButton?,
    val next: PlayerButton?,
    /** Whether the card has transport controls at all, so play keeps the middle. */
    val transport: Boolean,
    val extras: List<PlayerButton>,
    val seek: PlayerSeek?,
    val primary: Int,
    val onPrimary: Int,
    /** The card's long-press menu is over the controls. */
    val blocked: Boolean,
)

/**
 * The large lock screen player's controls in Material 3 Expressive shapes, in place of SystemUI's own row: a
 * full-width seek bar over a large play button, previous and next on either side of it and the player's additional
 * actions at the ends ([LargePlayerLayout]). It takes the sizes the room it is given allows, and takes no touch
 * outside its controls, so the card's own tap and long press still work.
 *
 * Anything it throws is handed to [onFault].
 */
@SuppressLint("ViewConstructor")
internal class LargePlayerControlsView(context: Context, private val onFault: (Throwable) -> Unit) : ViewGroup(context) {

    private val density = resources.displayMetrics.density
    private val seek = WavySeekBar(context, onFault)
    private val previous = ControlButton(context)
    private val play = ControlButton(context)
    private val next = ControlButton(context)
    private val extras = ArrayList<ControlButton>()
    private var tier = LargePlayerLayout.TIERS.first()
    private var row = LargePlayerLayout.Row(null, null, null, emptyList())
    private var transport = true
    private var blocked = false
    private var playing = false
    private var playIcon: Any? = null
    private val glyph = PlayPauseGlyph()

    /** Whether the play button's picture is SystemUI's own play or pause, not one an app brought, such as a stop. */
    private var standard = false
    private val spinner by lazy(LazyThreadSafetyMode.NONE) { ProgressBar(context).indeterminateDrawable }

    init {
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        // SystemUI keeps its transport controls left to right in every language.
        layoutDirection = LAYOUT_DIRECTION_LTR
        clipChildren = false
        for (child in listOf(seek, previous, play, next)) addView(child)
    }

    fun show(model: PlayerModel) {
        // The buttons' places change with it, though no child of ours may have.
        if (transport != model.transport) requestLayout()
        transport = model.transport
        blocked = model.blocked
        importantForAccessibility =
            if (blocked) IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else IMPORTANT_FOR_ACCESSIBILITY_AUTO
        seek.visibility = if (model.seek != null) VISIBLE else GONE
        model.seek?.let(seek::show)
        previous.show(model.previous, FILL_TONAL, Color.WHITE)
        next.show(model.next, FILL_TONAL, Color.WHITE)
        val button = model.play
        if (button != null && button.icon != playIcon) {
            playIcon = button.icon
            // SystemUI's are animated vectors, which stay on their first frame, the other picture, in a plain view.
            standard = button.drawable(context) is Animatable
        }
        play.show(button, model.primary, model.onPrimary, if (model.buffering) spinner else glyph.takeIf { standard })
        glyph.show(model.playing, animate = play.isShown)
        if (playing != model.playing) {
            playing = model.playing
            play.round(playCorner(), animate = true)
        }
        while (extras.size < model.extras.size) extras.add(ControlButton(context).also(::addView))
        while (extras.size > model.extras.size) removeView(extras.removeAt(extras.lastIndex))
        model.extras.forEachIndexed { i, extra -> extras[i].show(extra, Color.TRANSPARENT, Color.WHITE) }
    }

    /** A squircle while playing, a full pill while paused. */
    private fun playCorner(): Float = tier.play * density * if (playing) SQUIRCLE else 0.5f

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val available = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) Float.MAX_VALUE
        else MeasureSpec.getSize(heightMeasureSpec) / density
        runCatching { arrange(width, available) }.onFailure(onFault)
        setMeasuredDimension(width, resolveSize(px(tier.height(seek.visibility == VISIBLE)), heightMeasureSpec))
    }

    private fun arrange(width: Int, available: Float) {
        val seekShown = seek.visibility == VISIBLE
        val next = LargePlayerLayout.tier(available, seekShown)
        val resized = next !== tier || play.unshaped
        tier = next
        if (resized) play.round(playCorner(), animate = false)
        row = LargePlayerLayout.row(width / density - 2 * LargePlayerLayout.SIDE, tier, transport, extras.size)
        seek.times = tier.times
        if (seekShown) exactly(seek, width, px(tier.seek))
        row.previous?.let { exactly(previous, px(it.width), px(tier.skip)) }
        row.play?.let { exactly(play, px(it.width), px(tier.play), px(PLAY_ICON)) }
        row.next?.let { exactly(this.next, px(it.width), px(tier.skip)) }
        row.extras.forEachIndexed { i, slot -> exactly(extras[i], px(slot.width), px(EXTRA_HEIGHT), px(EXTRA_ICON)) }
    }

    private fun exactly(child: View, width: Int, height: Int, icon: Int = px(SKIP_ICON)) {
        if (child is ControlButton) {
            val across = ((width - icon) / 2).coerceAtLeast(0)
            val down = ((height - icon) / 2).coerceAtLeast(0)
            child.setPadding(across, down, across, down)
        }
        child.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        var down = 0
        if (seek.visibility == VISIBLE) {
            seek.layout(0, 0, right - left, seek.measuredHeight)
            down = px(tier.seek + tier.gap)
        }
        val middle = down + px(tier.play) / 2
        place(previous, row.previous, middle)
        place(play, row.play, middle)
        place(next, row.next, middle)
        row.extras.forEachIndexed { i, slot -> place(extras[i], slot, middle) }
    }

    private fun place(child: View, slot: LargePlayerLayout.Slot?, middle: Int) {
        if (slot == null) return child.layout(0, 0, 0, 0)
        val start = px(LargePlayerLayout.SIDE + slot.left)
        val top = middle - child.measuredHeight / 2
        child.layout(start, top, start + child.measuredWidth, top + child.measuredHeight)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean = !blocked && super.dispatchTouchEvent(event)

    private fun px(dp: Float): Int = (dp * density).roundToInt()

    /** A round or pill-shaped button that gives under the finger and springs back. */
    private inner class ControlButton(context: Context) : ImageButton(context) {
        private val shape = GradientDrawable()
        private val mask = GradientDrawable().apply { setColor(Color.WHITE) }
        private var icon: Any? = null
        private var picture: Drawable? = null
        private var tint = 0
        private var fill = 0
        private var corners = Float.MAX_VALUE
        private var morph: ValueAnimator? = null

        init {
            shape.setColor(Color.TRANSPARENT)
            shape.cornerRadius = corners
            mask.cornerRadius = corners
            background = RippleDrawable(ColorStateList.valueOf(RIPPLE), shape, mask)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }

        /** Shows [button], or nothing; [instead] stands in for its picture while the media buffers. */
        fun show(button: PlayerButton?, fillColour: Int, iconColour: Int, instead: Drawable? = null) {
            visibility = if (button == null) INVISIBLE else VISIBLE
            if (button == null) return
            if (fill != fillColour) {
                fill = fillColour
                shape.setColor(fill)
            }
            val wanted: Any = instead ?: button.icon
            if (wanted != icon) {
                icon = wanted
                // A copy, so tinting it leaves SystemUI's own picture alone.
                picture = instead ?: button.drawable(context)?.let { it.constantState?.newDrawable(resources)?.mutate() ?: it }
                tint = 0
                setImageDrawable(picture)
                (picture as? Animatable)?.start()
            }
            if (tint != iconColour) {
                tint = iconColour
                picture?.setTint(iconColour)
            }
            contentDescription = button.description(context)
            val click = button.onClick
            setOnClickListener { click?.let { run -> runCatching(run).onFailure(onFault) } }
            isEnabled = click != null
            alpha = if (click != null) 1f else DISABLED
        }

        /** Whether no corner radius has been set yet: round, until [round] gives it one. */
        val unshaped get() = corners == Float.MAX_VALUE

        fun round(radius: Float, animate: Boolean) {
            morph?.cancel()
            if (!animate || unshaped) return corner(radius)
            morph = ValueAnimator.ofFloat(corners, radius).apply {
                duration = SPRING.settleMillis
                interpolator = SPRING_CURVE
                addUpdateListener { corner(it.animatedValue as Float) }
                start()
            }
        }

        private fun corner(radius: Float) {
            corners = radius
            shape.cornerRadius = radius
            mask.cornerRadius = radius
            invalidate()
        }

        override fun setPressed(pressed: Boolean) {
            val changed = pressed != isPressed
            super.setPressed(pressed)
            if (!changed) return
            val scale = if (pressed) PRESSED else 1f
            animate().scaleX(scale).scaleY(scale).setDuration(SPRING.settleMillis).setInterpolator(SPRING_CURVE).start()
        }
    }

    private companion object {
        const val PLAY_ICON = 40f
        const val SKIP_ICON = 24f
        const val EXTRA_ICON = 24f
        const val EXTRA_HEIGHT = 48f
        const val SQUIRCLE = 0.3f
        const val PRESSED = 0.9f
        const val DISABLED = 0.38f
        const val FILL_TONAL = 0x33FFFFFF
        const val RIPPLE = 0x40FFFFFF
        val SPRING = ExpressiveSpring.FAST_SPATIAL
        val SPRING_CURVE = TimeInterpolator { SPRING.valueAt(it * SPRING.settleMillis / 1000f) }
    }
}

/** Material's rounded play triangle, which parts into the two bars of pause. */
internal class PlayPauseGlyph : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL_AND_STROKE
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()
    private var playing = false
    private var pause = 0f
    private var morph: ValueAnimator? = null

    fun show(playing: Boolean, animate: Boolean) {
        if (this.playing == playing) return
        this.playing = playing
        morph?.cancel()
        val to = if (playing) 1f else 0f
        if (!animate) return stand(to)
        morph = ValueAnimator.ofFloat(pause, to).apply {
            duration = MORPH_MS
            addUpdateListener { stand(it.animatedValue as Float) }
            start()
        }
    }

    private fun stand(at: Float) {
        pause = at
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        val unit = bounds.width() / GRID
        paint.strokeWidth = 2f * unit
        path.rewind()
        for (half in 0 until PLAY.size / HALF) {
            for (i in 0 until HALF step 2) {
                val at = half * HALF + i
                val x = bounds.left + unit * (PLAY[at] + (PAUSE[at] - PLAY[at]) * pause)
                val y = bounds.top + unit * (PLAY[at + 1] + (PAUSE[at + 1] - PLAY[at + 1]) * pause)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
        }
        canvas.drawPath(path, paint)
    }

    override fun setTint(tint: Int) {
        paint.color = tint
        invalidateSelf()
    }

    override fun getIntrinsicWidth(): Int = GRID.toInt()
    override fun getIntrinsicHeight(): Int = GRID.toInt()
    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(filter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private companion object {
        const val MORPH_MS = 200L

        /** Both pictures on a 24 grid, as two four-cornered halves, x then y. */
        const val GRID = 24f
        const val HALF = 8
        val PLAY = floatArrayOf(8f, 5.5f, 13.5f, 8.75f, 13.5f, 15.25f, 8f, 18.5f, 13.5f, 8.75f, 19f, 12f, 19f, 12f, 13.5f, 15.25f)
        val PAUSE = floatArrayOf(7f, 6f, 9.5f, 6f, 9.5f, 18f, 7f, 18f, 14.5f, 6f, 17f, 6f, 17f, 18f, 14.5f, 18f)
    }
}

/**
 * The seek bar: a [SeekBar], for its range and adjustable accessibility actions, drawn as the player's own, wavy
 * while playing, with the elapsed and total times under it where there is room. A drag on it belongs to it alone:
 * neither the carousel nor the lock screen's swipe takes it over. Frames run only while the wave moves on a lit,
 * shown screen.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
internal class WavySeekBar(context: Context, private val onFault: (Throwable) -> Unit) : SeekBar(context) {

    private val density = resources.displayMetrics.density
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = TRACK * density
    }
    private val solid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = TEXT * resources.displayMetrics.scaledDensity
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val wave = Path()
    private val thumbShape = RectF()
    private var state: PlayerSeek? = null
    private var dragging = false
    private var fraction = 0f
    private var downX = 0f
    private var downY = 0f
    private var amplitude = 0f
    private var phase = 0f
    private var lastFrame = 0L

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

    fun show(seek: PlayerSeek) {
        state = seek
        isEnabled = seek.onChange != null && seek.onFinished != null
        // A drag the media stopped taking half way is over: its end will not be heard.
        if (!isEnabled) dragging = false
        if (!dragging) progress = (seek.progress * STEPS).roundToInt()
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
                downX = event.x
                downY = event.y
                scrub(event.x)
            }
            MotionEvent.ACTION_MOVE -> scrub(event.x)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val taken = event.actionMasked == MotionEvent.ACTION_UP
                dragging = false
                if (taken) progress = (fraction * STEPS).roundToInt()
                state?.onFinished?.invoke(abs(event.x - downX), abs(event.y - downY), taken)
                invalidate()
            }
        }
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
        val at = inset + (end - inset) * if (dragging) fraction else progress / STEPS.toFloat()
        val still = SystemMotion.isReduced
        val wavy = seek.squiggly && !dragging
        val target = if (wavy) AMPLITUDE * density else 0f
        val now = SystemClock.uptimeMillis()
        val dt = if (lastFrame == 0L) 0f else ((now - lastFrame) / 1000f).coerceAtMost(MAX_STEP_S)
        lastFrame = now
        amplitude = if (still || abs(target - amplitude) < 0.5f) target else amplitude + (target - amplitude) * EASE
        val length = WAVELENGTH * density
        if (!still && wavy) phase = (phase + SystemMotion.scaled(dt) * SPEED * density) % length

        line.color = INACTIVE
        val gap = THUMB_GAP * density
        if (at + gap < end) canvas.drawLine(at + gap, y, end, y, line)
        line.color = Color.WHITE
        val stop = at - gap
        if (stop > inset) {
            if (amplitude == 0f) {
                canvas.drawLine(inset, y, stop, y, line)
            } else {
                wave.rewind()
                var x = inset
                wave.moveTo(x, y + amplitude * sin((x - phase) * TWO_PI / length))
                while (x < stop) {
                    x = minOf(x + STEP * density, stop)
                    wave.lineTo(x, y + amplitude * sin((x - phase) * TWO_PI / length))
                }
                canvas.drawPath(wave, line)
            }
        }
        val half = THUMB_WIDTH * density / 2
        val tall = (if (dragging) THUMB_DRAGGED else THUMB_HEIGHT) * density / 2
        thumbShape.set(at - half, y - tall, at + half, y + tall)
        canvas.drawRoundRect(thumbShape, half, half, solid)
        if (times) {
            val baseline = height - label.descent()
            label.textAlign = Paint.Align.LEFT
            canvas.drawText(seek.elapsed, inset, baseline, label)
            label.textAlign = Paint.Align.RIGHT
            canvas.drawText(seek.total, end, baseline, label)
        }
        if (!still && (wavy || amplitude != target) && isShown && display?.state == Display.STATE_ON) {
            postInvalidateOnAnimation()
        } else {
            lastFrame = 0L
        }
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
        const val THUMB_WIDTH = 5f
        const val THUMB_HEIGHT = 20f
        const val THUMB_DRAGGED = 28f
        const val THUMB_GAP = 7f
        const val AMPLITUDE = 3f
        const val WAVELENGTH = 28f
        const val SPEED = 18f
        const val STEP = 2f
        const val TEXT = 12f
        const val EASE = 0.2f
        const val MAX_STEP_S = 0.1f
        const val INACTIVE = 0x4DFFFFFF
        const val TWO_PI = (2 * PI).toFloat()
    }
}
