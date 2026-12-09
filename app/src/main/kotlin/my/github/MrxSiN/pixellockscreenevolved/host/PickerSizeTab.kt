package my.github.MrxSiN.pixellockscreenevolved.host

import android.animation.ValueAnimator
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton

import kotlin.math.roundToInt

import my.github.MrxSiN.pixellockscreenevolved.clock.ClockStyle
import my.github.MrxSiN.pixellockscreenevolved.core.Logger
import my.github.MrxSiN.pixellockscreenevolved.motion.ExpressiveSpring
import my.github.MrxSiN.pixellockscreenevolved.motion.SystemMotion
import my.github.MrxSiN.pixellockscreenevolved.host.ConstraintParams.constrain
import my.github.MrxSiN.pixellockscreenevolved.host.ConstraintParams.validate

/**
 * The content slot of the Size tab of Wallpaper & style's clock sheet, with
 * the rows this module adds: "Clock size", and, while one of this module's
 * tabs rides on this slot ([PickerSheetTabs]), that tab's controls ([tabRows]:
 * [PickerPositionRows], [PickerClockTypeRows]) in place of everything else.
 *
 * For Google's clocks the Size tab is as the picker made it: its "Large"
 * switch, and none of these rows. For this module's clocks the slider is what
 * sizes the clock, so the rows show in place of the switch and its text, and
 * the switch is left on (the large clock whenever notifications allow). Which
 * clock is previewed is asked whenever the sheet is laid out, which it is as
 * its tabs change, so the slot always matches the clock tapped last, and the
 * this module's own tabs are offered for every one of its clocks.
 *
 * The height is recorded again whenever the rows shown change it, because the
 * picker animates its sheet to each tab's height, measured once, and holds the
 * tab's content to it. It is measured only when what the slot shows changes
 * ([invalidateHeight] for a change within a tab's rows): measured on every
 * layout of the window, it was measured on every frame the sheet animated.
 *
 * When a tab of ours closes because Style or Color was chosen, the picker is
 * fading this slot out. Swapping its rows then, and recording the size rows'
 * height under the picker's own animation, cut that fade short: the sheet
 * jumped straight to the other tab. The swap waits until the slot is hidden.
 *
 * The picker fades the old tab's slot out as the sheet resizes, then shows the
 * new one at once (`FloatingSheetHeightAnimationBinder`), so the new tab's
 * content popped in. A slot the picker shows is faded in ([fadeInShownSlots]).
 */
internal class PickerSizeTab(
    private val content: ViewGroup,
    private val rows: View,
    /** Each of this module's tabs' rows, where it could be built. */
    private val tabRows: Map<ClockSheetTab, View>,
    private val largeSwitch: CompoundButton?,
    private val sliders: PickerSliderApi,
    private val previewed: () -> ClockStyle?,
    private val state: PickerClockState,
    /** Whether the picker's Size tab, this slot's, is selected. */
    private val isSelected: () -> Boolean,
    /** Told of the clock the slot is shown for, every time it changes: one of this module's, or null for Google's. */
    private val onStyle: (ClockStyle?) -> Unit,
    private val logger: Logger,
) {

    private val originalRows = (0 until content.childCount).map(content::getChildAt)
    private var heightFailureReported = false

    /** Whether each of the sheet's slots (Style, Color, Size: [content]'s siblings) was shown at the last layout. */
    private val slotsShown = HashMap<View, Boolean>()
    private var shown: ClockStyle? = null
    private var shownTab: ClockSheetTab? = null
    private var shownOnce = false
    private var recordedHeight = -1
    private var heightGlide: ValueAnimator? = null

    /** What the slot was last measured showing, and its height then. */
    private var measuredFor: Any? = null
    private var measuredHeight = 0

    init {
        content.addView(rows, topParams())
        // A tab that sets its own height, as the Custom tab's scrolling band does, keeps it.
        tabRows.values.forEach { content.addView(it, topParams(it.layoutParams?.height?.takeIf { height -> height > 0 } ?: ViewGroup.LayoutParams.WRAP_CONTENT)) }
        state.onTabChanged { showFor(previewed()) }
        content.viewTreeObserver.addOnGlobalLayoutListener {
            showFor(previewed())
            keepHeight()
            fadeInShownSlots()
        }
        showFor(previewed())
    }

    /** Shows the tab for [style], one of this module's clocks, or for Google's where it is null. */
    private fun showFor(style: ClockStyle?) {
        val open = state.openTab?.takeIf { it in tabRows }
        if (shownOnce && style === shown && open == shownTab) return
        // Left for another tab: the picker is fading the slot out; it is swapped once hidden (a later layout).
        if (shownOnce && style === shown && shownTab != null && open == null && content.isShown && !isSelected()) return
        // Between the size rows and a tab of ours the picker keeps its Size tab, so it animates nothing itself.
        val swapping = shownOnce && style === shown && content.isShown && !SystemMotion.isReduced
        val leaving = shownTab?.let(tabRows::get) ?: rows
        val coming = open?.let(tabRows::get) ?: rows
        shownOnce = true
        shown = style
        shownTab = open
        val ours = style != null
        originalRows.forEach { it.visibility = if (ours || open != null) View.GONE else View.VISIBLE }
        rows.visibility = if (ours && open == null) View.VISIBLE else View.GONE
        tabRows.forEach { (tab, view) -> view.visibility = if (tab == open) View.VISIBLE else View.GONE }
        if (ours && largeSwitch?.isChecked == false) largeSwitch.isChecked = true
        onStyle(style)
        // Recorded now, before the picker selects the slot and animates the sheet to it: recorded at the
        // next layout, the sheet first grew to the old rows' height and then snapped to the new one.
        keepHeight(glide = swapping)
        if (swapping && leaving !== coming) crossfade(leaving, coming)
    }

    /** Measures the slot again, for a change within the rows it shows, and glides the sheet to its new height. */
    fun invalidateHeight() {
        measuredFor = null
        keepHeight(glide = content.isShown && !SystemMotion.isReduced)
    }

    /** Fades in each slot the picker has just shown, which it shows at full strength once the old one has faded. */
    private fun fadeInShownSlots() {
        val sheet = content.parent as? ViewGroup ?: return
        for (i in 0 until sheet.childCount) {
            val slot = sheet.getChildAt(i)
            val shownNow = slot.visibility == View.VISIBLE
            val was = slotsShown.put(slot, shownNow)
            if (was != false || !shownNow || !sheet.isShown || SystemMotion.isReduced) continue
            slot.animate().cancel()
            slot.alpha = 0f
            slot.animate().alpha(1f).setDuration(FADE_IN_MS).start()
        }
    }

    /** Fades [leaving] out where it stands and [coming] in, as the picker fades its own tabs' content. */
    private fun crossfade(leaving: View, coming: View) {
        leaving.animate().cancel()
        coming.animate().cancel()
        leaving.visibility = View.VISIBLE
        leaving.alpha = 1f
        leaving.animate().alpha(0f).setDuration(FADE_OUT_MS).withEndAction {
            leaving.visibility = View.GONE
            leaving.alpha = 1f
        }.start()
        coming.alpha = 0f
        coming.animate().alpha(1f).setStartDelay(FADE_OUT_MS).setDuration(FADE_IN_MS).start()
    }

    /** Parameters pinning an added view across the top of the slot. */
    private fun topParams(height: Int = ViewGroup.LayoutParams.WRAP_CONTENT): ViewGroup.LayoutParams = ConstraintParams.forChild(content, 0, height).apply {
        constrain("topToTop", ConstraintParams.PARENT)
        constrain("leftToLeft", ConstraintParams.PARENT)
        constrain("rightToRight", ConstraintParams.PARENT)
        validate()
    }

    /**
     * Records the slot's height for the rows now shown; with [glide], moves
     * the recorded height there on the spatial spring, a frame at a time, so
     * the sheet grows or shrinks with the rows rather than jumping.
     */
    private fun keepHeight(glide: Boolean = false) {
        if (!glide && heightGlide != null) return
        // The slot has no width of its own until it is first shown; it is as wide as the sheet's content.
        val width = content.width.takeIf { it > 0 } ?: (content.parent as? View)?.width ?: 0
        if (width <= 0) return
        val measuring = Triple(width, shown, shownTab)
        if (measuring != measuredFor) {
            content.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
            measuredFor = measuring
            measuredHeight = content.measuredHeight
        }
        val target = measuredHeight
        val from = recordedHeight
        heightGlide?.cancel()
        heightGlide = null
        if (!glide || from <= 0 || from == target) return record(target)
        heightGlide = RESIZE.animator(
            update = { seconds -> record((from + (target - from) * RESIZE.valueAt(seconds)).roundToInt()) },
            end = {
                if (heightGlide != null) {
                    heightGlide = null
                    record(target)
                }
            },
        ).apply { start() }
    }

    /**
     * Writes [height] into the picker's sheet heights, unless they already hold it. Compared with the
     * picker's own value, not with what this last wrote: the picker measures its tabs again as it binds
     * the sheet anew, and wrote the bare Large clock row's height over this one, which, never written
     * back, left the Size and Position tabs squashed (owner's report).
     */
    private fun record(height: Int) {
        recordedHeight = height
        runCatching { sliders.recordSizeTabHeight(height) }
            .onFailure { if (!heightFailureReported) logger.warn("Size tab height could not be recorded", it) }
            .onFailure { heightFailureReported = true }
    }

    private companion object {
        /** The picker's own sheet spring, as its tabs resize the sheet. */
        val RESIZE = ExpressiveSpring.DEFAULT_SPATIAL
        const val FADE_OUT_MS = 100L
        const val FADE_IN_MS = 200L
    }
}
