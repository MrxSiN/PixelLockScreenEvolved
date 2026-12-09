package my.github.MrxSiN.pixellockscreenevolved.host

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout

import my.github.MrxSiN.pixellockscreenevolved.clock.ClockStyle

/**
 * The content of the clock sheet's Position tab ([PickerSheetTabs]):
 *
 * - "Adaptive position", the sheet's own switch row ([PickerSwitchRow]). On, the clock stands where it hides least
 *   of the wallpaper's subject; off, it stands where it is dragged in the preview ([PickerClockDrag]), which
 *   [PickerDragHint] says beside the preview. The preview is the only place a height is chosen, so no row repeats it.
 *   Chosen with the size, it previews on the clock at once and is kept until Apply ([PickerClockState]).
 * - For a clock whose style chooses its own place on the always-on display ([ClockStyle.choosesAodPlace], the iOS
 *   clock): where it stands there ([IosAodLayout.CLOCK]) and, in the middle, where At a Glance stands beside it
 *   ([IosAodLayout.GLANCE]). They belong to that clock, so they are chosen with it, here, and apply at once, as the
 *   always-on display has no preview in the sheet to hold them for.
 */
internal class PickerPositionRows(
    sheet: View,
    private val state: PickerClockState,
    colors: PickerThemeColors.InFragment?,
) {

    private val resolver = sheet.context.contentResolver

    /** Told when rows come or go, so the slot is measured again ([PickerSizeTab.invalidateHeight]). */
    var onResized: () -> Unit = {}

    private var aodShown = false

    private val aodPlace = PickerSwitchRow.chooser(
        sheet, AOD_PLACE_TITLE, AodClockPlace.entries.map { it.title }, { IosAodLayout.CLOCK.get(resolver).ordinal },
    ) { IosAodLayout.CLOCK.put(resolver, AodClockPlace.entries[it]) }

    private val glancePlace = PickerSwitchRow.chooser(
        sheet, GLANCE_PLACE_TITLE, AodGlancePlace.entries.map { it.title }, { IosAodLayout.GLANCE.get(resolver).ordinal },
    ) { IosAodLayout.GLANCE.put(resolver, AodGlancePlace.entries[it]) }

    /** The tab's content, or null where the sheet's layouts are gone. */
    val view: ViewGroup? = PickerSwitchRow.inflate(sheet, TITLE, DESCRIPTION)?.let { (row, toggle) ->
        toggle.isChecked = state.shownPosition().adaptive
        val recolour = colors?.let { runCatching { it.follow(toggle) }.getOrNull() }
        toggle.setOnCheckedChangeListener { _, checked ->
            recolour?.invoke(checked)
            state.choosePosition(state.shownPosition().copy(adaptive = checked))
        }
        LinearLayout(sheet.context).apply {
            orientation = LinearLayout.VERTICAL
            addView(row)
            listOfNotNull(aodPlace, glancePlace).forEach { addView(it.view) }
        }
    }

    init {
        // Followed while the sheet's activity lives, however the setting changes; a handful of rows, so never let go.
        observeSecureSettings(resolver, arrayOf(IosAodLayout.CLOCK.setting.key, IosAodLayout.GLANCE.setting.key)) { show() }
    }

    /** Shows the always-on rows for [style], the clock previewed, where it chooses its own place there. */
    fun showFor(style: ClockStyle?) {
        aodShown = style?.choosesAodPlace == true
        show()
    }

    private fun show() {
        val clock = IosAodLayout.CLOCK.get(resolver)
        val glance = IosAodLayout.GLANCE.get(resolver)
        aodPlace?.description?.text = clock.title
        glancePlace?.description?.text = glance.title
        aodPlace?.view?.visibility = if (aodShown) View.VISIBLE else View.GONE
        val glanceVisibility = if (aodShown && clock == AodClockPlace.MIDDLE) View.VISIBLE else View.GONE
        if (glancePlace != null && glancePlace.view.visibility != glanceVisibility) {
            glancePlace.view.visibility = glanceVisibility
            onResized()
        }
    }

    private companion object {
        const val TITLE = "Adaptive position"
        const val DESCRIPTION = "Keep the clock clear of your wallpaper's subject"
        const val AOD_PLACE_TITLE = "On always-on display"
        const val GLANCE_PLACE_TITLE = "At a Glance on always-on display"
    }
}
