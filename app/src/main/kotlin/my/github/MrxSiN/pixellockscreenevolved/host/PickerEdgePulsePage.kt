package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.Context

/** The Notification pulse page, from the Lock screen list: its switch ([EdgePulseSetting]) under a pinned preview. */
internal class PickerEdgePulsePage(private val rows: PickerRows) {

    fun show(context: Context, unavailable: String?, onClosed: () -> Unit) {
        val resolver = context.contentResolver
        val page = PickerPage(context, rows, TITLE, onClosed)
        page.pinPreview(PickerEdgePulsePreview(context))
        val group = rows.group(context)
        val row = rows.row(group, SWITCH_TITLE, unavailable ?: DESCRIPTION) ?: return
        group.addView(row.view)
        rows.shape(group)
        page.content.addView(group)
        val toggle = rows.switchAtEnd(row, EdgePulseSetting.isOn(resolver)) { EdgePulseSetting.set(resolver, it) }
        rows.setEnabled(row, unavailable == null)
        page.keep(EdgePulseSetting.watch(resolver) { if (toggle.isChecked != it) toggle.isChecked = it })
        page.show()
    }

    companion object {
        const val TITLE = "Notification pulse"
        const val DESCRIPTION = "The screen's edge glows in your colours as a notification arrives"
        private const val SWITCH_TITLE = "Light up for notifications"
    }
}
