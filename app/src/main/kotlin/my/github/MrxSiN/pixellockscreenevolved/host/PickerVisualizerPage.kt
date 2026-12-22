package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.ContentResolver
import android.view.View
import android.view.ViewGroup

/**
 * The Music visualizer page, opened from the Visualizer page ([PickerLockIconPage]), under a pinned live preview ([PickerVisualizerPreview]) that stays in
 * view as the page scrolls, so each change shows without scrolling back: the switch ([VisualizerSetting]), then,
 * while it is on, where it runs ([VisualizerLayout]), how it draws ([VisualizerStyle]) and its shape beside that
 * (size and, where the style has them, thickness and spacing), its colour ([VisualizerColor]), how it responds
 * to the music (sensitivity and smoothing: [VisualizerStep]), and the lock icon's display ([VisualizerMinimalIcon],
 * [VisualizerAodSetting]). Each group of sliders is one card, as the picker groups its rows. The preview and SystemUI
 * both follow each change at once.
 */
internal class PickerVisualizerPage(private val rows: PickerRows) {

    /** Opens the page; [unavailable] says why SystemUI cannot take the visualizer now, or is null when it can. */
    fun show(parent: PickerPage, unavailable: String?, onClosed: () -> Unit) {
        val context = parent.content.context
        val resolver = context.contentResolver
        val page = parent.subpage(TITLE, onClosed)

        val preview = PickerVisualizerPreview(context)
        // Already small: it stays whole as the page scrolls.
        page.pinPreview(preview, height = PickerRows.dp(context, PREVIEW_HEIGHT_DP), collapsing = false)

        val main = rows.group(context)
        val switchRow = rows.row(main, SWITCH_TITLE, unavailable ?: DESCRIPTION) ?: return
        main.addView(switchRow.view)
        rows.shape(main)
        page.content.addView(main)
        val toggle = rows.switchAtEnd(switchRow, VisualizerSetting.isOn(resolver)) { VisualizerSetting.set(resolver, it) }
        rows.setEnabled(switchRow, unavailable == null)

        /** One card of [steps]' sliders, each named with the stop it is on. */
        fun sliders(title: String, steps: List<VisualizerStep>): Pair<PickerPage.Section, Map<VisualizerStep, View>> {
            val group = rows.group(context)
            val views = steps.associateWith { step ->
                val card = StepSliderCard(rows, context, step.title, step.labels, null, null, step.get(resolver))
                // The name follows every stop the finger crosses; the setting, and so the preview and the lock screen, the one let go on.
                card.slider.onStop = card::show
                card.slider.onChosen = { step.put(resolver, it) }
                page.keep(step.observe(resolver) {
                    val stored = step.get(resolver)
                    if (!card.slider.isDragging && stored != card.slider.stop) {
                        card.slider.moveTo(stored, animate = true)
                        card.show(stored)
                    }
                    preview.read(resolver)
                })
                group.addView(card.view)
                card.view
            }
            rows.shape(group)
            return page.section(title, group) to views
        }

        val layouts = page.choices(LAYOUT_TITLE, VisualizerLayout.entries, { it.title }, { it.description }) { VisualizerLayout.put(resolver, it) }
        val styles = page.choices(STYLE_TITLE, VisualizerStyle.entries, { it.title }, { it.description }) { VisualizerStyle.put(resolver, it) }
        val (shape, shapeSliders) = sliders(SHAPE_TITLE, listOf(VisualizerStep.SIZE, VisualizerStep.THICKNESS, VisualizerStep.SPACING))
        val colors = page.choices(COLOR_TITLE, VisualizerColor.entries, { it.title }, { it.description }) { VisualizerColor.put(resolver, it) }
        val (response, _) = sliders(RESPONSE_TITLE, listOf(VisualizerStep.SENSITIVITY, VisualizerStep.SMOOTHING))

        val iconGroup = rows.group(context)
        val minimalRow = rows.row(iconGroup, MINIMAL_TITLE, MINIMAL_DESCRIPTION) ?: return
        val aodRow = rows.row(iconGroup, AOD_TITLE, AOD_DESCRIPTION) ?: return
        iconGroup.addView(minimalRow.view)
        iconGroup.addView(aodRow.view)
        rows.shape(iconGroup)
        val icon = page.section(ICON_TITLE, iconGroup)
        val minimalSwitch = rows.switchAtEnd(minimalRow, VisualizerMinimalIcon.isOn(resolver)) { VisualizerMinimalIcon.set(resolver, it) }
        val aodSwitch = rows.switchAtEnd(aodRow, VisualizerAodSetting.isOn(resolver)) { VisualizerAodSetting.set(resolver, it) }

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
            icon.shown = shown == View.VISIBLE
            shape.shown = shown == View.VISIBLE
            response.shown = shown == View.VISIBLE
            // Bloom's filled shapes have no line to thicken; the wave is one line, with nothing to set apart.
            val style = VisualizerStyle.get(resolver)
            shapeSliders.getValue(VisualizerStep.THICKNESS).visibility = if (style != VisualizerStyle.BLOOM) View.VISIBLE else View.GONE
            shapeSliders.getValue(VisualizerStep.SPACING).visibility = if (style != VisualizerStyle.WAVE) View.VISIBLE else View.GONE
            rows.shape(shapeSliders.values.first().parent as ViewGroup)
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
        private const val ICON_TITLE = "Display"
        private const val MINIMAL_TITLE = "Minimal icon while playing"
        private const val MINIMAL_DESCRIPTION = "The circle fades and the lock shrinks. Both come back for fingerprint and face unlock"
        private const val AOD_TITLE = "On always-on display"
        private const val AOD_DESCRIPTION = "A dim, still visualizer while music plays"
        private const val SHAPE_TITLE = "Shape"
        private const val RESPONSE_TITLE = "Response"
        private const val PREVIEW_HEIGHT_DP = 220f

        /** What the Lock screen list says of the visualizer: "Circular · Bars · Wallpaper", or that it is off. */
        fun summary(resolver: ContentResolver): String = if (VisualizerSetting.isOn(resolver)) {
            "${VisualizerLayout.get(resolver).title} · ${VisualizerStyle.get(resolver).title} · ${VisualizerColor.get(resolver).title}"
        } else {
            "Off"
        }
    }
}
