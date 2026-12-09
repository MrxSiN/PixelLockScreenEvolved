package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.ContentResolver

/**
 * The Charging effects page, opened from the Lock icon page ([PickerLockIconPage]), under a pinned live preview ([PickerChargingPreview]) of the lock screen
 * or, as chosen over it, the always-on display: the switch ([ChargingEffectsSetting]), then, while it is on, whether
 * the line above SystemUI's charging line tells the power, current, temperature and the USB link ([ChargingDetailsSetting]) and whether the always-on
 * display shows the ring too ([ChargingAodSetting]). Kept to these on purpose: the look follows the music visualizer's colour.
 */
internal class PickerChargingPage(private val rows: PickerRows) {

    /** Opens the page; [unavailable] says why SystemUI cannot take the effects now, or is null when it can. */
    fun show(parent: PickerPage, unavailable: String?, onClosed: () -> Unit) {
        val context = parent.content.context
        val resolver = context.contentResolver
        val page = parent.subpage(TITLE, onClosed)
        val preview = PickerChargingPreview(context)
        val shownOn = PickerPreviewTabs(context, rows, listOf(LOCK, AOD)) { preview.dozing = it == 1 }
        // Already small: it stays whole as the page scrolls.
        page.pinPreview(preview, shownOn.view, height = PickerRows.dp(context, PREVIEW_HEIGHT_DP), collapsing = false)

        val main = rows.group(context)
        val switchRow = rows.row(main, SWITCH_TITLE, unavailable ?: DESCRIPTION) ?: return
        main.addView(switchRow.view)
        rows.shape(main)
        page.content.addView(main)
        val toggle = rows.switchAtEnd(switchRow, ChargingEffectsSetting.isOn(resolver)) { ChargingEffectsSetting.set(resolver, it) }
        rows.setEnabled(switchRow, unavailable == null)

        val options = rows.group(context)
        val details = rows.row(options, DETAILS_TITLE, DETAILS_DESCRIPTION) ?: return
        val aod = rows.row(options, AOD_TITLE, AOD_DESCRIPTION) ?: return
        options.addView(details.view)
        options.addView(aod.view)
        rows.shape(options)
        val section = page.section(SHOW_TITLE, options)
        page.resetRow(TITLE, listOf(ChargingDetailsSetting, ChargingAodSetting))
        val detailsSwitch = rows.switchAtEnd(details, ChargingDetailsSetting.isOn(resolver)) { ChargingDetailsSetting.set(resolver, it) }
        val aodSwitch = rows.switchAtEnd(aod, ChargingAodSetting.isOn(resolver)) { ChargingAodSetting.set(resolver, it) }

        fun render() {
            val on = ChargingEffectsSetting.isOn(resolver)
            if (toggle.isChecked != on) toggle.isChecked = on
            ChargingDetailsSetting.isOn(resolver).let { if (detailsSwitch.isChecked != it) detailsSwitch.isChecked = it }
            ChargingAodSetting.isOn(resolver).let { if (aodSwitch.isChecked != it) aodSwitch.isChecked = it }
            val shown = if (on && unavailable == null) android.view.View.VISIBLE else android.view.View.GONE
            section.shown = shown == android.view.View.VISIBLE
            preview.read(resolver)
        }
        listOf(ChargingEffectsSetting, ChargingDetailsSetting, ChargingAodSetting).forEach { page.keep(it.observe(resolver, ::render)) }
        page.show()
    }

    companion object {
        const val TITLE = "Charging effects"
        const val DESCRIPTION = "A wavy ring round the fingerprint sensor, filled to the battery's level and to the 80% limit or Adaptive Charging where on"
        private const val SWITCH_TITLE = "Show charging on the lock icon"
        private const val SHOW_TITLE = "Display"
        private const val LOCK = "Lock screen"
        private const val AOD = "Always-on display"
        private const val PREVIEW_HEIGHT_DP = 220f
        private const val DETAILS_TITLE = "Detailed information"
        private const val DETAILS_DESCRIPTION = "Power, current, temperature and the USB mode and speed, above the charging line. Your lock screen already shows the percentage and time to full"
        private const val AOD_TITLE = "On always-on display"
        private const val AOD_DESCRIPTION = "A thin, still arc at the battery's level"

        /** What the Lock screen list says of the effects. */
        fun summary(resolver: ContentResolver): String = when {
            !ChargingEffectsSetting.isOn(resolver) -> "Off"
            ChargingDetailsSetting.isOn(resolver) -> "Detailed"
            else -> "Ring only"
        }
    }
}
