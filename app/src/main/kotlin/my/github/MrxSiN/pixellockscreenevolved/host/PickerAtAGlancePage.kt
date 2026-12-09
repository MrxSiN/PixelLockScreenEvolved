package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.ContentResolver
import android.content.Context

/**
 * Wallpaper & style's At a Glance page, under a pinned preview of the lock screen and the always-on display as
 * SystemUI draws them ([PickerScreenPreviews]): whether SystemUI's At a Glance card stays under this module's large clocks
 * on the lock screen ([HideGlanceOnLockSetting]) and on the always-on display ([HideGlanceOnAodSetting]). Beside
 * Google's clocks, and beside small clocks, the card is as SystemUI shows it.
 */
internal class PickerAtAGlancePage(private val rows: PickerRows) {

    /** Opens the page; [unavailable] says why SystemUI cannot place the card now, or is null when it can. */
    fun show(context: Context, unavailable: String?, onClosed: () -> Unit) {
        val resolver = context.contentResolver
        val page = PickerPage(context, rows, TITLE, onClosed)
        val preview = PickerScreenPreviews(context, rows, PREVIEW_DESCRIPTION)
        preview.pin(page)

        page.content.addView(rows.sectionTitle(context, HEADING))
        val group = rows.group(context)
        val lock = rows.row(group, LOCK_TITLE, unavailable ?: LOCK_DESCRIPTION) ?: return
        val aod = rows.row(group, AOD_TITLE, unavailable ?: AOD_DESCRIPTION) ?: return
        group.addView(lock.view)
        group.addView(aod.view)
        rows.shape(group)
        page.content.addView(group)

        val lockSwitch = rows.switchAtEnd(lock, HideGlanceOnLockSetting.isOn(resolver)) { HideGlanceOnLockSetting.set(resolver, it) }
        val aodSwitch = rows.switchAtEnd(aod, HideGlanceOnAodSetting.isOn(resolver)) { HideGlanceOnAodSetting.set(resolver, it) }
        rows.setEnabled(lock, unavailable == null)
        rows.setEnabled(aod, unavailable == null)
        fun render() {
            HideGlanceOnLockSetting.isOn(resolver).let { if (lockSwitch.isChecked != it) lockSwitch.isChecked = it }
            HideGlanceOnAodSetting.isOn(resolver).let { if (aodSwitch.isChecked != it) aodSwitch.isChecked = it }
        }
        listOf(HideGlanceOnLockSetting, HideGlanceOnAodSetting).forEach {
            page.keep(it.observe(resolver) {
                render()
                preview.reload()
            })
        }
        page.resetRow(TITLE, listOf(HideGlanceOnLockSetting, HideGlanceOnAodSetting))
        page.show()
    }

    companion object {
        const val TITLE = "At a Glance"
        private const val HEADING = "With large clocks"
        private const val PREVIEW_DESCRIPTION = "At a Glance preview"
        private const val LOCK_TITLE = "Hide on lock screen"
        private const val LOCK_DESCRIPTION = "The large clock stands alone, and notifications move up under it"
        private const val AOD_TITLE = "Hide on always-on display"
        private const val AOD_DESCRIPTION = "Only the clock while the screen is off"

        /** What the Lock screen list says of the card beside large clocks. */
        fun summary(resolver: ContentResolver): String {
            val lock = HideGlanceOnLockSetting.isOn(resolver)
            val aod = HideGlanceOnAodSetting.isOn(resolver)
            return when {
                lock && aod -> "Hidden with large clocks"
                lock -> "Hidden on lock screen with large clocks"
                aod -> "Hidden on always-on display with large clocks"
                else -> "Shown with large clocks"
            }
        }
    }
}
