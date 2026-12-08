package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.ContentResolver
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout

/**
 * Wallpaper & style's Music visualizer page: the switch ([VisualizerSetting]), then, while it is on, a live preview
 * ([PickerVisualizerPreview]) above where it runs ([VisualizerLayout]), how it draws ([VisualizerStyle]), its colour
 * ([VisualizerColor]), whether the icon goes minimal ([VisualizerMinimalIcon]) and its size, thickness, spacing,
 * sensitivity and smoothing ([VisualizerStep]). The preview and SystemUI both follow each change at once.
 */
internal class PickerVisualizerPage(private val rows: PickerRows) {

    /** Opens the page; [unavailable] says why SystemUI cannot take the visualizer now, or is null when it can. */
    fun show(context: Context, unavailable: String?, onClosed: () -> Unit) {
        val resolver = context.contentResolver
        val page = PickerPage(context, rows, TITLE, onClosed)
        fun matchWidth(bottom: Float) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = PickerRows.dp(context, bottom)
        }

        val main = rows.group(context)
        val switchRow = rows.row(main, SWITCH_TITLE, unavailable ?: DESCRIPTION) ?: return
        main.addView(switchRow.view)
        rows.shape(main)
        page.content.addView(main)
        val toggle = rows.switchAtEnd(switchRow, VisualizerSetting.isOn(resolver)) { VisualizerSetting.set(resolver, it) }
        rows.setEnabled(switchRow, unavailable == null)

        val preview = PickerVisualizerPreview(context)
        page.content.addView(preview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, PickerRows.dp(context, PREVIEW_HEIGHT_DP)).apply {
            topMargin = PickerRows.dp(context, PREVIEW_GAP_DP)
        })
        val layouts = page.choices(LAYOUT_TITLE, VisualizerLayout.entries, { it.title }, { it.description }) { VisualizerLayout.put(resolver, it) }
        val styles = page.choices(STYLE_TITLE, VisualizerStyle.entries, { it.title }, { it.description }) { VisualizerStyle.put(resolver, it) }
        val colors = page.choices(COLOR_TITLE, VisualizerColor.entries, { it.title }, { it.description }) { VisualizerColor.put(resolver, it) }

        val iconGroup = rows.group(context)
        val minimalRow = rows.row(iconGroup, MINIMAL_TITLE, MINIMAL_DESCRIPTION) ?: return
        val aodRow = rows.row(iconGroup, AOD_TITLE, AOD_DESCRIPTION) ?: return
        iconGroup.addView(minimalRow.view)
        iconGroup.addView(aodRow.view)
        rows.shape(iconGroup)
        val icon = page.section(ICON_TITLE, iconGroup)
        val minimalSwitch = rows.switchAtEnd(minimalRow, VisualizerMinimalIcon.isOn(resolver)) { VisualizerMinimalIcon.set(resolver, it) }
        val aodSwitch = rows.switchAtEnd(aodRow, VisualizerAodSetting.isOn(resolver)) { VisualizerAodSetting.set(resolver, it) }

        val cards = VisualizerStep.all.map { step ->
            StepSliderCard(rows, context, step.title, step.labels, step.low, step.high, step.get(resolver)).also { card ->
                // The name follows every stop the finger crosses; the setting, and so the preview and the lock screen, the one let go on.
                card.slider.onStop = card::show
                card.slider.onChosen = { step.put(resolver, it) }
                card.view.layoutParams = matchWidth(CARD_GAP_DP)
                page.keep(step.observe(resolver) {
                    val stored = step.get(resolver)
                    if (!card.slider.isDragging && stored != card.slider.stop) {
                        card.slider.moveTo(stored, animate = true)
                        card.show(stored)
                    }
                    preview.read(resolver)
                })
            }
        }
        // Fine tuning is folded away at first: the look is chosen above it.
        val tuning = page.section(TUNING_TITLE, *cards.map { it.view }.toTypedArray(), collapsed = true)
        page.resetRow(TITLE, listOf(
            VisualizerLayout.setting, VisualizerStyle.setting, VisualizerColor.setting, VisualizerMinimalIcon, VisualizerAodSetting,
        ) + VisualizerStep.all.map { it.setting })

        fun render() {
            val on = VisualizerSetting.isOn(resolver)
            if (toggle.isChecked != on) toggle.isChecked = on
            val minimal = VisualizerMinimalIcon.isOn(resolver)
            if (minimalSwitch.isChecked != minimal) minimalSwitch.isChecked = minimal
            VisualizerAodSetting.isOn(resolver).let { if (aodSwitch.isChecked != it) aodSwitch.isChecked = it }
            val shown = if (on && unavailable == null) View.VISIBLE else View.GONE
            layouts.render(VisualizerLayout.get(resolver), shown)
            styles.render(VisualizerStyle.get(resolver), shown)
            colors.render(VisualizerColor.get(resolver), shown)
            preview.visibility = shown
            icon.shown = shown == View.VISIBLE
            tuning.shown = shown == View.VISIBLE
            preview.read(resolver)
        }
        listOf(VisualizerSetting, VisualizerMinimalIcon, VisualizerAodSetting).forEach { page.keep(it.observe(resolver, ::render)) }
        page.keep(VisualizerLayout.observe(resolver, ::render))
        page.keep(VisualizerStyle.observe(resolver, ::render))
        page.keep(VisualizerColor.observe(resolver, ::render))
        page.show()
    }

    companion object {
        const val TITLE = "Music visualizer"
        const val DESCRIPTION = "The lock icon moves with the music while it plays"
        private const val SWITCH_TITLE = "Visualize music on the lock icon"
        private const val LAYOUT_TITLE = "Layout"
        private const val STYLE_TITLE = "Style"
        private const val COLOR_TITLE = "Color"
        private const val ICON_TITLE = "Lock icon"
        private const val MINIMAL_TITLE = "Minimal icon while playing"
        private const val MINIMAL_DESCRIPTION = "The circle fades and the lock shrinks. Both come back for fingerprint and face unlock"
        private const val AOD_TITLE = "On always-on display"
        private const val AOD_DESCRIPTION = "A dim, still visualizer while music plays"
        private const val TUNING_TITLE = "Tuning"
        private const val PREVIEW_HEIGHT_DP = 220f
        private const val PREVIEW_GAP_DP = 16f
        private const val CARD_GAP_DP = 2f

        /** What the Lock screen list says of the visualizer: "Circular · Bars · Wallpaper", or that it is off. */
        fun summary(resolver: ContentResolver): String = if (VisualizerSetting.isOn(resolver)) {
            "${VisualizerLayout.get(resolver).title} · ${VisualizerStyle.get(resolver).title} · ${VisualizerColor.get(resolver).title}"
        } else {
            "Off"
        }
    }
}
