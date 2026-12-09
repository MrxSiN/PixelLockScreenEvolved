package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.Context
import android.view.View
import android.widget.FrameLayout

/**
 * A page's preview of the lock screen and the always-on display, one at a time ([ScreenPreview] each), with a
 * choice beside it of which is shown ([PickerSegmented]); for options that differ between the two, such as whether
 * At a Glance stays under the clock. Pinned with [pin]; [reload] asks SystemUI to draw both again after a change it
 * reads only as it builds a preview.
 */
internal class PickerScreenPreviews(context: Context, rows: PickerRows, description: String) {

    private val lock = ScreenPreview(context, dozing = false).apply { contentDescription = "$description, lock screen" }
    private val aod = ScreenPreview(context, dozing = true).apply {
        contentDescription = "$description, always-on display"
        // Its surface is asked for only once it is first shown.
        visibility = View.GONE
    }
    private val frame = FrameLayout(context).apply {
        addView(lock)
        addView(aod)
    }
    private val choice = PickerSegmented(context, rows, listOf(LOCK, AOD), PickerPage.besideWidth(context)) { index ->
        lock.visibility = if (index == 0) View.VISIBLE else View.GONE
        aod.visibility = if (index == 1) View.VISIBLE else View.GONE
    }

    fun pin(page: PickerPage) = page.pinPreview(frame, choice.view)

    fun reload() {
        lock.reload()
        aod.reload()
    }

    private companion object {
        const val LOCK = "Lock screen"
        const val AOD = "Always-on"
    }
}
