package my.github.MrxSiN.pixellockscreenevolved.host

import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton

import my.github.MrxSiN.pixellockscreenevolved.clock.ClockStyle
import my.github.MrxSiN.pixellockscreenevolved.core.Logger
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
 * ([invalidateHeight] for a change within a tab's rows) or a tab's content comes
 * or goes: measured on every layout of the window, it was measured on every
 * frame the sheet animated. The Color tab's height is kept here too
 * ([keepHeight]).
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
    /** The Color tab's content, or null where the sheet has none by that id. */
    private val colorContent: View?,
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
    /** What the slot was last measured showing, its height then, and the Color tab's. */
    private var measuredFor: Any? = null
    private var measuredHeight = 0
    private var colorHeight = 0

    init {
        content.addView(rows, topParams())
        // A tab that sets its own height, as the Custom tab's scrolling band does, keeps it.
        tabRows.values.forEach { content.addView(it, topParams(it.layoutParams?.height?.takeIf { height -> height > 0 } ?: ViewGroup.LayoutParams.WRAP_CONTENT)) }
        state.onTabChanged { showFor(previewed()) }
        content.viewTreeObserver.addOnGlobalLayoutListener {
            showFor(previewed())
            fadeInShownSlots()
            keepHeight()
        }
        showFor(previewed())
    }

    /** Shows the tab for [style], one of this module's clocks, or for Google's where it is null. */
    private fun showFor(style: ClockStyle?) {
        val open = state.openTab?.takeIf { it in tabRows }
        if (shownOnce && style === shown && open == shownTab) return
        // Left for another tab: the picker is fading the slot out; it is swapped once hidden (a later layout).
        if (shownOnce && style === shown && shownTab != null && open == null && content.isShown && !isSelected()) return
        // Between the size rows and a tab of ours the picker keeps its Size tab, so it fades nothing itself.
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
        keepHeight()
        if (swapping && leaving !== coming) crossfade(leaving, coming)
    }

    /** Measures the slot again, for a change within the rows it shows; the picker animates its sheet there. */
    fun invalidateHeight() {
        measuredFor = null
        keepHeight()
    }

    /** Fades in each slot the picker has just shown, which it shows at full strength once the old one has faded. */
    private fun fadeInShownSlots() {
        val sheet = content.parent as? ViewGroup ?: return
        for (i in 0 until sheet.childCount) {
            val slot = sheet.getChildAt(i)
            val shownNow = slot.visibility == View.VISIBLE
            val was = slotsShown.put(slot, shownNow)
            if (was != shownNow) measuredFor = null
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
        // A view's animator keeps the delay it was last given: rows that had faded in would wait before fading
        // out, and the two sets of rows showed through each other.
        leaving.animate().alpha(0f).setStartDelay(0).setDuration(FADE_OUT_MS).withEndAction {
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
     * Records the slot's height for the rows now shown, once, at its final
     * value, and the Color tab's where the picker holds it short. The picker
     * starts a new animation of its sheet at every height written, leaving the
     * ones before running, and shows and hides its tabs' content as it does:
     * written a frame at a time, as this module once glided it, the sheet
     * restarted its own animation on every frame and stuttered.
     *
     * The picker records Color's height from its content as laid out inside
     * the sheet, and then stops listening: laid out while the sheet was still
     * short, Color stayed cut off. It is measured here with nothing holding it
     * in, and only ever raised ([sheetHeightsWith]).
     *
     * Compared with the picker's own values, not with what this last wrote: the
     * picker measures its tabs again as it binds the sheet anew, and wrote the
     * bare Large clock row's height over this one, which, never written back,
     * left the Size and Position tabs squashed (owner's report).
     */
    private fun keepHeight() {
        // A sheet bound anew leaves the old slot listening for tabs; it must not write over the new one's height.
        if (!content.isAttachedToWindow) return
        // The slot has no width of its own until it is first shown; it is as wide as the sheet's content.
        val width = content.width.takeIf { it > 0 } ?: (content.parent as? View)?.width ?: 0
        if (width <= 0) return
        val measuring = Triple(width, shown, shownTab)
        if (measuring != measuredFor) {
            measuredFor = measuring
            measuredHeight = unheldHeight(content, width)
            colorHeight = colorContent?.let { unheldHeight(it, width) } ?: 0
        }
        runCatching { sliders.recordSheetHeights(measuredHeight, colorHeight) }
            .onFailure { if (!heightFailureReported) logger.warn("The sheet's tab heights could not be recorded", it) }
            .onFailure { heightFailureReported = true }
    }

    /** How tall [view] is at [width] with nothing holding its height in. */
    private fun unheldHeight(view: View, width: Int): Int {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        return view.measuredHeight
    }

    private companion object {
        const val FADE_OUT_MS = 100L
        const val FADE_IN_MS = 200L
    }
}
