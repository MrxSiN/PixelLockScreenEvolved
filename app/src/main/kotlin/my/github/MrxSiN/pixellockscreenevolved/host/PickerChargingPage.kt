package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.ContentResolver

/**
 * The Charging effects page, opened from the Visualizer page ([PickerLockIconPage]), under a pinned live preview ([PickerChargingPreview]) of the lock screen
 * or, as chosen beside it, the always-on display: the switch ([ChargingEffectsSetting]), then, while it is on, whether
 * the always-on display shows the charge too ([ChargingAodSetting]) and whether a line above SystemUI's charging line
 * tells details ([ChargingDetailsSetting]), and which ([ChargeDetail]): power now, its peak, the charger's limit, current, battery temperature and the
 * USB connection, each its own switch, greyed while the line is off. Kept to these on purpose: the look follows the
 * music visualizer's colour.
 */
internal class PickerChargingPage(private val rows: PickerRows) {

    /** Opens the page; [unavailable] says why SystemUI cannot take the effects now, or is null when it can. */
    fun show(parent: PickerPage, unavailable: String?, onClosed: () -> Unit) {
        val context = parent.content.context
        val resolver = context.contentResolver
        val page = parent.subpage(TITLE, onClosed)
        val preview = PickerChargingPreview(context)
        val shownOn = PickerSegmented(context, rows, listOf(LOCK, AOD)) { preview.dozing = it == 1 }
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
        val aod = rows.row(options, AOD_TITLE, AOD_DESCRIPTION) ?: return
        options.addView(aod.view)
        rows.shape(options)
        val section = page.section(SHOW_TITLE, options)
        val aodSwitch = rows.switchAtEnd(aod, ChargingAodSetting.isOn(resolver)) { ChargingAodSetting.set(resolver, it) }

        val detailGroup = rows.group(context)
        val details = rows.row(detailGroup, DETAILS_TITLE, DETAILS_DESCRIPTION) ?: return
        detailGroup.addView(details.view)
        val detailsSwitch = rows.switchAtEnd(details, ChargingDetailsSetting.isOn(resolver)) { ChargingDetailsSetting.set(resolver, it) }
        val each = ChargeDetail.entries.associateWith { detail ->
            val row = rows.row(detailGroup, detail.title, detail.example) ?: return
            detailGroup.addView(row.view)
            row to rows.switchAtEnd(row, detail.setting.isOn(resolver)) { detail.setting.set(resolver, it) }
        }
        rows.shape(detailGroup)
        val detailSection = page.section(DETAILS_SECTION, detailGroup)
        page.resetRow(TITLE, listOf(ChargingDetailsSetting, ChargingAodSetting) + ChargeDetail.entries.map { it.setting })

        fun render() {
            val on = ChargingEffectsSetting.isOn(resolver)
            if (toggle.isChecked != on) toggle.isChecked = on
            ChargingDetailsSetting.isOn(resolver).let { if (detailsSwitch.isChecked != it) detailsSwitch.isChecked = it }
            ChargingAodSetting.isOn(resolver).let { if (aodSwitch.isChecked != it) aodSwitch.isChecked = it }
            val lineOn = ChargingDetailsSetting.isOn(resolver)
            each.forEach { (detail, pair) ->
                val (row, switch) = pair
                detail.setting.isOn(resolver).let { if (switch.isChecked != it) switch.isChecked = it }
                rows.setEnabled(row, lineOn)
            }
            val shown = if (on && unavailable == null) android.view.View.VISIBLE else android.view.View.GONE
            section.shown = shown == android.view.View.VISIBLE
            detailSection.shown = section.shown
            preview.read(resolver)
        }
        (listOf(ChargingEffectsSetting, ChargingDetailsSetting, ChargingAodSetting) + ChargeDetail.entries.map { it.setting })
            .forEach { page.keep(it.observe(resolver, ::render)) }
        page.show()
    }

    companion object {
        const val TITLE = "Charging effects"
        const val DESCRIPTION = "Energy flows into the lock icon as you plug in, with its own look for a charger, USB and wireless. At an 80% limit, 80% is full"
        private const val SWITCH_TITLE = "Show charging on the lock icon"
        private const val SHOW_TITLE = "Display"
        private const val LOCK = "Lock screen"
        private const val AOD = "Always-on"
        private const val PREVIEW_HEIGHT_DP = 220f
        private const val DETAILS_SECTION = "Details"
        private const val DETAILS_TITLE = "Show charging details"
        private const val DETAILS_DESCRIPTION = "A line above the charging line with the details chosen below. Your lock screen already shows the percentage and time to full"
        private const val AOD_TITLE = "On always-on display"
        private const val AOD_DESCRIPTION = "A dim outline filled to the battery's level"

        /** What the Lock screen list says of the effects. */
        fun summary(resolver: ContentResolver): String = when {
            !ChargingEffectsSetting.isOn(resolver) -> "Off"
            ChargeDetail.shown(resolver).isNotEmpty() -> "Detailed"
            else -> "On"
        }
    }
}
