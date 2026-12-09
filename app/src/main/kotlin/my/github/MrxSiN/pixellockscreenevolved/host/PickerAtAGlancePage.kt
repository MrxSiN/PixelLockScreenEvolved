package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.ContentResolver
import android.content.Context

/**
 * Wallpaper & style's At a Glance page, under a pinned preview of the lock screen or, as chosen over it, the
 * always-on display, with a sample card ([PickerGlancePreview]) that shows each choice as it is made: whether SystemUI's At a Glance card stays under this module's large clocks
 * on the lock screen ([HideGlanceOnLockSetting]) and on the always-on display ([HideGlanceOnAodSetting]). Beside
 * Google's clocks, and beside small clocks, the card is as SystemUI shows it.
 */
internal class PickerAtAGlancePage(private val rows: PickerRows) {

    /** Opens the page; [unavailable] says why SystemUI cannot place the card now, or is null when it can. */
    fun show(context: Context, unavailable: String?, onClosed: () -> Unit) {
        val resolver = context.contentResolver
        val page = PickerPage(context, rows, TITLE, onClosed)
        val preview = PickerGlancePreview(context)
        val shownOn = PickerPreviewTabs(context, rows, listOf(LOCK, AOD)) { preview.dozing = it == 1 }
        page.pinPreview(preview, shownOn.view)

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
        var shown = false
        var lockWas = false
        var aodWas = false
        fun render() {
            val lockHidden = HideGlanceOnLockSetting.isOn(resolver)
            val aodHidden = HideGlanceOnAodSetting.isOn(resolver)
            if (lockSwitch.isChecked != lockHidden) lockSwitch.isChecked = lockHidden
            if (aodSwitch.isChecked != aodHidden) aodSwitch.isChecked = aodHidden
            // The preview turns to the screen whose choice was just made, so the change is seen.
            if (shown) {
                if (lockHidden != lockWas) shownOn.select(0)
                if (aodHidden != aodWas) shownOn.select(1)
            }
            lockWas = lockHidden
            aodWas = aodHidden
            preview.show(lockHidden, aodHidden, animate = shown)
            shown = true
        }
        listOf(HideGlanceOnLockSetting, HideGlanceOnAodSetting).forEach { page.keep(it.observe(resolver, ::render)) }
        page.resetRow(TITLE, listOf(HideGlanceOnLockSetting, HideGlanceOnAodSetting))
        page.show()
    }

    companion object {
        const val TITLE = "At a Glance"
        private const val HEADING = "With large clocks"
        private const val LOCK = "Lock screen"
        private const val AOD = "Always-on display"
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
