package my.github.MrxSiN.pixellockscreenevolved.host

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.PathInterpolator
import android.widget.LinearLayout
import android.widget.TextView

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A slider of a few stops, in Material 3's expressive shape: a thick rounded track, filled to a
 * slim upright handle with a gap either side, a mark at each stop. Dragging moves the handle with
 * the finger and ticks as it crosses a stop; letting go, or a tap, settles it on the nearest.
 * Read by TalkBack as a range, and moved by its scroll actions and the arrow keys.
 */
@SuppressLint("ViewConstructor")
internal class StepSlider(context: Context, private val stops: Int, initial: Int) : View(context) {
    var onStop: (Int) -> Unit = {}
    var onChosen: (Int) -> Unit = {}

    var active = Color.WHITE
        set(value) { field = value; invalidate() }
    var inactive = Color.DKGRAY
        set(value) { field = value; invalidate() }
    var onActive = Color.BLACK
        set(value) { field = value; invalidate() }
    var onInactive = Color.GRAY
        set(value) { field = value; invalidate() }

    /** The stop the handle is on, or nearest while dragged. */
    var stop = initial.coerceIn(0, stops - 1)
        private set

    var isDragging = false
        private set

    private val density = resources.displayMetrics.density
    private var position = stop.toFloat()
    private var pressed = 0f
    private var settling: ValueAnimator? = null
    private var pressing: ValueAnimator? = null
    private val ease = PathInterpolator(0.2f, 0f, 0f, 1f)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bar = RectF()

    init {
        isFocusable = true
        isClickable = true
    }

    private val start get() = paddingStart + HANDLE_ROOM_DP * density
    private val end get() = width - paddingEnd - HANDLE_ROOM_DP * density
    private val isRtl get() = layoutDirection == LAYOUT_DIRECTION_RTL

    /** Where [at], a position from 0 to the last stop, lies across the view. */
    private fun xOf(at: Float): Float {
        val share = at / (stops - 1)
        return if (isRtl) end - (end - start) * share else start + (end - start) * share
    }

    private fun positionAt(x: Float): Float {
        val share = ((x - start) / (end - start)).coerceIn(0f, 1f)
        return (if (isRtl) 1f - share else share) * (stops - 1)
    }

    override fun onDraw(canvas: Canvas) {
        val cy = height / 2f
        val track = TRACK_DP * density
        val radius = track / 2f
        val gap = GAP_DP * density
        val handleX = xOf(position)
        val left = start - radius
        val right = end + radius
        // Plain values rather than pairs: this draws every frame of a drag, and a pair of floats boxes both.
        val filledFrom = if (isRtl) handleX + gap else left
        val filledTo = if (isRtl) right else handleX - gap
        val emptyFrom = if (isRtl) left else handleX + gap
        val emptyTo = if (isRtl) handleX - gap else right

        paint.color = inactive
        if (emptyTo > emptyFrom) {
            bar.set(emptyFrom, cy - radius, emptyTo, cy + radius)
            canvas.drawRoundRect(bar, radius, radius, paint)
        }
        paint.color = active
        if (filledTo > filledFrom) {
            bar.set(filledFrom, cy - radius, filledTo, cy + radius)
            canvas.drawRoundRect(bar, radius, radius, paint)
        }
        // A mark at each stop, but none under or beside the handle.
        val mark = MARK_DP * density / 2f
        for (i in 0 until stops) {
            val x = xOf(i.toFloat())
            if (abs(x - handleX) < gap + mark * 2) continue
            val filled = if (isRtl) x > handleX else x < handleX
            paint.color = if (filled) onActive else onInactive
            canvas.drawCircle(x, cy, mark, paint)
        }
        // The handle narrows while held, as Material's expressive slider does.
        val handleWidth = (HANDLE_WIDTH_DP - (HANDLE_WIDTH_DP - HANDLE_PRESSED_WIDTH_DP) * pressed) * density
        val handleHeight = HANDLE_HEIGHT_DP * density
        paint.color = active
        bar.set(handleX - handleWidth / 2f, cy - handleHeight / 2f, handleX + handleWidth / 2f, cy + handleHeight / 2f)
        canvas.drawRoundRect(bar, handleWidth / 2f, handleWidth / 2f, paint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                settling?.cancel()
                isDragging = true
                press(true)
                follow(event.x)
            }
            MotionEvent.ACTION_MOVE -> follow(event.x)
            MotionEvent.ACTION_UP -> {
                follow(event.x)
                release()
                performClick()
            }
            MotionEvent.ACTION_CANCEL -> release()
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    private fun follow(x: Float) {
        position = positionAt(x)
        reach(position.roundToInt())
        invalidate()
    }

    private fun release() {
        isDragging = false
        press(false)
        settleTo(stop)
        onChosen(stop)
    }

    /** Tells of [next] as the nearest stop, with a tick, when it is a new one. */
    private fun reach(next: Int) {
        if (next == stop) return
        stop = next
        performHapticFeedback(HapticFeedbackConstants.SEGMENT_TICK)
        onStop(stop)
    }

    /** Puts the handle on [target], as the stored setting changed elsewhere. */
    fun moveTo(target: Int, animate: Boolean) {
        stop = target.coerceIn(0, stops - 1)
        if (animate) settleTo(stop) else {
            position = stop.toFloat()
            invalidate()
        }
    }

    private fun settleTo(target: Int) {
        settling?.cancel()
        settling = ValueAnimator.ofFloat(position, target.toFloat()).apply {
            duration = SETTLE_MS
            interpolator = ease
            addUpdateListener {
                position = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    private fun press(down: Boolean) {
        pressing?.cancel()
        pressing = ValueAnimator.ofFloat(pressed, if (down) 1f else 0f).apply {
            duration = PRESS_MS
            addUpdateListener {
                pressed = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    /** Steps by [delta] stops and keeps it, as a key or TalkBack asks. */
    private fun step(delta: Int): Boolean {
        val next = (stop + delta).coerceIn(0, stops - 1)
        if (next == stop) return false
        reach(next)
        settleTo(next)
        onChosen(next)
        return true
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val forward = if (isRtl) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
        val back = if (isRtl) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
        return when (keyCode) {
            forward -> step(1)
            back -> step(-1)
            else -> super.onKeyDown(keyCode, event)
        }
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.SeekBar"
        info.rangeInfo = AccessibilityNodeInfo.RangeInfo.obtain(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT, 0f, (stops - 1).toFloat(), stop.toFloat())
        if (stop < stops - 1) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        if (stop > 0) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS)
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean = when (action) {
        AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> step(1)
        AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> step(-1)
        android.R.id.accessibilityActionSetProgress -> {
            val target = arguments?.getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE)?.roundToInt()
            target != null && step(target - stop)
        }
        else -> super.performAccessibilityAction(action, arguments)
    }

    private companion object {
        const val TRACK_DP = 16f
        const val GAP_DP = 6f
        const val MARK_DP = 4f
        const val HANDLE_WIDTH_DP = 4f
        const val HANDLE_PRESSED_WIDTH_DP = 2f
        const val HANDLE_HEIGHT_DP = 44f

        /** Room kept at each end so the handle and the track's round ends stay inside the view. */
        const val HANDLE_ROOM_DP = 10f
        const val SETTLE_MS = 240L
        const val PRESS_MS = 120L
    }
}

/**
 * A stepped setting in a card of the picker's own: its title, and the name of the stop it is on, over a
 * [StepSlider], with what each end means under it where [low] and [high] are given, and [top], such as a preview,
 * above everything.
 */
internal class StepSliderCard(
    rows: PickerRows,
    context: Context,
    title: String,
    private val labels: List<String>,
    low: String?,
    high: String?,
    initial: Int,
    top: View? = null,
) {
    val slider = StepSlider(context, labels.size, initial).apply { contentDescription = title }
    private val value = text(context, "", VALUE_SP, MEDIUM).apply { gravity = android.view.Gravity.END }

    val view: LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        val padding = PickerRows.dp(context, PADDING_DP)
        setPadding(padding, padding, padding, PickerRows.dp(context, PADDING_DP - 4))
        val name = text(context, title, TITLE_SP, MEDIUM)
        val heading = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(name, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(value)
        }
        val ends = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            if (low != null && high != null) {
                addView(text(context, low, END_SP, REGULAR), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(text(context, high, END_SP, REGULAR).apply { gravity = android.view.Gravity.END })
            }
        }
        if (top != null) addView(top)
        addView(heading, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            if (top != null) topMargin = PickerRows.dp(context, 18f)
            marginStart = PickerRows.dp(context, 4f)
            marginEnd = PickerRows.dp(context, 4f)
        })
        addView(slider, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, PickerRows.dp(context, SLIDER_HEIGHT_DP)).apply {
            topMargin = PickerRows.dp(context, 6f)
        })
        addView(ends, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = PickerRows.dp(context, 4f)
            marginEnd = PickerRows.dp(context, 4f)
        })
        rows.setEntryBackground(this, SINGLE_BACKGROUND)
        rows.paint(name, "colorOnSurface", name::setTextColor)
        for (i in 0 until ends.childCount) (ends.getChildAt(i) as TextView).let { end -> rows.paint(end, "colorOnSurfaceVariant", end::setTextColor) }
    }

    init {
        rows.paint(value, "colorPrimary", value::setTextColor)
        rows.paint(slider, "colorPrimary") { slider.active = it }
        rows.paint(slider, "colorSecondaryContainer") { slider.inactive = it }
        rows.paint(slider, "colorOnPrimary") { slider.onActive = it }
        rows.paint(slider, "colorOnSecondaryContainer") { slider.onInactive = it }
        show(slider.stop)
    }

    /** Names [stop] beside the title, as the handle reaches it. */
    fun show(stop: Int) {
        value.text = labels[stop]
        slider.stateDescription = labels[stop]
    }

    private companion object {
        const val SINGLE_BACKGROUND = "customization_option_entry_singleton_background"
        const val FONT = "google-sans-text"
        const val MEDIUM = 500
        const val REGULAR = 400
        const val TITLE_SP = 16f
        const val VALUE_SP = 14f
        const val END_SP = 12f
        const val PADDING_DP = 16f
        const val SLIDER_HEIGHT_DP = 52f

        fun text(context: Context, value: String, sp: Float, weight: Int) = TextView(context).apply {
            text = value
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            typeface = Typeface.create(Typeface.create(FONT, Typeface.NORMAL), weight, false)
        }
    }
}
