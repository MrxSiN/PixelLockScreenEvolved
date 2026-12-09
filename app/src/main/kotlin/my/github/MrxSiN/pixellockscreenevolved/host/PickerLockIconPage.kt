package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.ContentResolver
import android.content.Context

/**
 * Wallpaper & style's Visualizer page: what the lock icon on the fingerprint sensor shows beyond the stock icon, one
 * row each with its switch, opening its own page: the Music visualizer ([PickerVisualizerPage]) and Charging effects
 * ([PickerChargingPage]). Both draw on the same icon and share its look, so they sit together, one entry in the
 * Lock screen list.
 */
internal class PickerLockIconPage(private val rows: PickerRows) {

    /** Opens the page; [unavailable] says why SystemUI cannot draw on the lock icon now, or is null when it can. */
    fun show(context: Context, unavailable: String?, onClosed: () -> Unit) {
        val resolver = context.contentResolver
        val page = PickerPage(context, rows, TITLE, onClosed)
        val group = rows.group(context)
        val music = rows.row(group, PickerVisualizerPage.TITLE, "") ?: return
        val charging = rows.row(group, PickerChargingPage.TITLE, "") ?: return
        group.addView(music.view)
        group.addView(charging.view)
        rows.shape(group)
        page.content.addView(group)

        val musicSwitch = rows.switchAtEnd(music, VisualizerSetting.isOn(resolver), opensPage = true) { VisualizerSetting.set(resolver, it) }
        val chargingSwitch = rows.switchAtEnd(charging, ChargingEffectsSetting.isOn(resolver), opensPage = true) { ChargingEffectsSetting.set(resolver, it) }
        fun render() {
            VisualizerSetting.isOn(resolver).let { if (musicSwitch.isChecked != it) musicSwitch.isChecked = it }
            ChargingEffectsSetting.isOn(resolver).let { if (chargingSwitch.isChecked != it) chargingSwitch.isChecked = it }
            rows.describe(music, unavailable ?: PickerVisualizerPage.summary(resolver))
            rows.describe(charging, unavailable ?: PickerChargingPage.summary(resolver))
        }
        listOf(music, charging).forEach { rows.setEnabled(it, unavailable == null) }
        music.view.setOnClickListener { if (music.view.isEnabled) PickerVisualizerPage(rows).show(page, unavailable, ::render) }
        charging.view.setOnClickListener { if (charging.view.isEnabled) PickerChargingPage(rows).show(page, unavailable, ::render) }
        listOf(VisualizerSetting, ChargingEffectsSetting).forEach { page.keep(it.observe(resolver, ::render)) }
        page.show()
    }

    companion object {
        const val TITLE = "Visualizer"

        /** What the Lock screen list says of the lock icon: which of its effects are on. */
        fun summary(resolver: ContentResolver): String {
            val on = listOfNotNull(
                PickerVisualizerPage.TITLE.takeIf { VisualizerSetting.isOn(resolver) },
                PickerChargingPage.TITLE.takeIf { ChargingEffectsSetting.isOn(resolver) },
            )
            return if (on.isEmpty()) "Off" else on.joinToString(" · ")
        }
    }
}
