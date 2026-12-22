package my.github.MrxSiN.pixellockscreenevolved.host

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup

import kotlin.math.roundToInt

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
    /** Whether the card composes SystemUI's play button by the title, the additional actions' place. */
    val playSlot: Boolean,
    val seek: PlayerSeek?,
    val primary: Int,
    val onPrimary: Int,
    /** The card's long-press menu is over the controls. */
    val blocked: Boolean,
)

/**
 * The large lock screen player's controls in Material 3 Expressive shapes, in place of SystemUI's own row: a
 * full-width seek bar over a large morphing play button, with previous and next well apart on either side
 * ([LargePlayerLayout]). The player's additional actions stand by the title ([titleActions]), or in this row where
 * the card has no place for them there. It takes the sizes the room it is given allows, and takes no touch outside
 * its controls and the gaps between previous, play and next, so the card's own tap and long press still work.
 *
 * Anything it throws is handed to [onFault].
 */
@SuppressLint("ViewConstructor")
internal class LargePlayerControlsView(context: Context, private val onFault: (Throwable) -> Unit) : ViewGroup(context) {

    /** The additional actions' row by the title, updated along with this one whichever of the two is composed. */
    val titleActions = LargePlayerTitleActions(context, onFault)

    private val density = resources.displayMetrics.density
    private val seek = WavySeekBar(context, onFault)
    private val previous = SkipButtonView(context, onFault, direction = -1)
    private val play = PlayButtonView(context, onFault)
    private val next = SkipButtonView(context, onFault, direction = 1)
    private val extras = ArrayList<ExtraButtonView>()
    private var tier = LargePlayerLayout.TIERS.first()
    private var row = LargePlayerLayout.Row(null, null, null, emptyList())
    private var transport = true
    private var blocked = false

    /** Between previous and next, where a tap that misses a button is swallowed. */
    private val between = RectF()
    private var swallowing = false
    private val stir = Runnable { hold(false) }

    init {
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        // SystemUI keeps its transport controls left to right in every language.
        layoutDirection = LAYOUT_DIRECTION_LTR
        clipChildren = false
        previous.after = play
        play.before = previous
        play.after = next
        next.before = play
        previous.onSkip = { play.kick(-1) }
        next.onSkip = { play.kick(1) }
        for (child in listOf(seek, previous, play, next)) addView(child)
    }

    /** Come into view, as on waking, the wave and the turning cookie stand still until the rest has settled. */
    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        removeCallbacks(stir)
        hold(true)
        if (isVisible) postDelayed(stir, WAKE_MS)
    }

    private fun hold(still: Boolean) {
        play.held = still
        seek.held = still
    }

    fun show(model: PlayerModel) {
        // The buttons' places change with it, though no child of ours may have.
        if (transport != model.transport) requestLayout()
        transport = model.transport
        seek.visibility = if (model.seek != null) VISIBLE else GONE
        model.seek?.let { seek.show(it, model.primary, model.onPrimary) }
        previous.show(model.previous)
        next.show(model.next)
        play.show(model.play, model.playing, model.buffering, model.primary, model.onPrimary)
        showActions(model.extras, model.playSlot, model.blocked)
    }

    /** The additional actions, by the title or in this row, never both; all the title's own composing knows of. */
    fun showActions(actions: List<PlayerButton>, playSlot: Boolean, blocked: Boolean) {
        this.blocked = blocked
        importantForAccessibility =
            if (blocked) IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else IMPORTANT_FOR_ACCESSIBILITY_AUTO
        val byTitle = LargePlayerLayout.extrasByTitle(transport, playSlot)
        titleActions.show(if (byTitle) actions else emptyList(), blocked)
        showExtras(extras, if (byTitle) emptyList() else actions, onFault)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val available = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) Float.MAX_VALUE
        else MeasureSpec.getSize(heightMeasureSpec) / density
        runCatching { arrange(width, available) }.onFailure(onFault)
        setMeasuredDimension(width, resolveSize(px(tier.height(seek.visibility == VISIBLE)), heightMeasureSpec))
    }

    private fun arrange(width: Int, available: Float) {
        val seekShown = seek.visibility == VISIBLE
        tier = LargePlayerLayout.tier(available, seekShown)
        row = LargePlayerLayout.row(width / density - 2 * LargePlayerLayout.SIDE, tier, transport, extras.size)
        seek.times = tier.times
        if (seekShown) exactly(seek, width, px(tier.seek))
        row.previous?.let { exactly(previous, px(it.width), px(tier.skip)) }
        row.play?.let { exactly(play, px(it.width), px(tier.play)) }
        row.next?.let { exactly(next, px(it.width), px(tier.skip)) }
        row.extras.forEachIndexed { i, slot -> exactly(extras[i], px(slot.width), px(EXTRA_HEIGHT)) }
    }

    private fun exactly(child: View, width: Int, height: Int) {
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
        val first = row.previous
        val last = row.next
        if (first == null || last == null) between.setEmpty()
        else between.set(
            px(LargePlayerLayout.SIDE + first.left).toFloat(), down.toFloat(),
            px(LargePlayerLayout.SIDE + last.left + last.width).toFloat(), (down + px(tier.play)).toFloat(),
        )
    }

    private fun place(child: View, slot: LargePlayerLayout.Slot?, middle: Int) {
        if (slot == null) return child.layout(0, 0, 0, 0)
        val start = px(LargePlayerLayout.SIDE + slot.left)
        val top = middle - child.measuredHeight / 2
        child.layout(start, top, start + child.measuredWidth, top + child.measuredHeight)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean = !blocked && super.dispatchTouchEvent(event)

    /** A near miss neither opens the app nor starts the carousel's or the lock screen's swipe. */
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            swallowing = between.contains(event.x, event.y)
            if (swallowing) parent.requestDisallowInterceptTouchEvent(true)
        }
        return swallowing
    }

    /** Pressed looks start as the finger lands, not after a scrolling container's delay. */
    override fun shouldDelayChildPressedState(): Boolean = false

    private fun px(dp: Float): Int = (dp * density).roundToInt()

    private companion object {
        const val EXTRA_HEIGHT = 48f

        /** As long as the lock screen takes to light up and lay itself out, which leaves no time for more. */
        const val WAKE_MS = 500L
    }
}

/** The additional actions as they stand by the title: 48 dp targets in a row, [LargePlayerLayout.titleWidth] wide. */
@SuppressLint("ViewConstructor")
internal class LargePlayerTitleActions(context: Context, private val onFault: (Throwable) -> Unit) : ViewGroup(context) {

    private val density = resources.displayMetrics.density
    private val buttons = ArrayList<ExtraButtonView>()
    private var blocked = false

    /** How wide the row wants to be, in dp. */
    val widthDp: Float get() = LargePlayerLayout.titleWidth(buttons.size)

    init {
        layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        layoutDirection = LAYOUT_DIRECTION_LTR
        clipChildren = false
    }

    fun show(actions: List<PlayerButton>, blocked: Boolean) {
        this.blocked = blocked
        importantForAccessibility =
            if (blocked) IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else IMPORTANT_FOR_ACCESSIBILITY_AUTO
        showExtras(buttons, actions, onFault)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val side = MeasureSpec.makeMeasureSpec(px(SIZE), MeasureSpec.EXACTLY)
        for (button in buttons) button.measure(side, side)
        setMeasuredDimension(resolveSize(px(widthDp), widthMeasureSpec), resolveSize(px(SIZE), heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val step = if (buttons.size < 2) 0f else (LargePlayerLayout.titleWidth(buttons.size) - SIZE) / (buttons.size - 1)
        buttons.forEachIndexed { i, button ->
            val start = px(i * step)
            button.layout(start, 0, start + button.measuredWidth, button.measuredHeight)
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean = !blocked && super.dispatchTouchEvent(event)

    override fun shouldDelayChildPressedState(): Boolean = false

    private fun px(dp: Float): Int = (dp * density).roundToInt()

    private companion object {
        const val SIZE = 48f
    }
}

/** Makes [buttons], children of this group, show [actions]: as many of them as there are. */
private fun ViewGroup.showExtras(buttons: ArrayList<ExtraButtonView>, actions: List<PlayerButton>, onFault: (Throwable) -> Unit) {
    while (buttons.size < actions.size) {
        buttons.add(ExtraButtonView(context, onFault).also(::addView))
    }
    while (buttons.size > actions.size) removeView(buttons.removeAt(buttons.lastIndex))
    actions.forEachIndexed { i, action -> buttons[i].show(action) }
}
