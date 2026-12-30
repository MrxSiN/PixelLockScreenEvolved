package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.ContentResolver
import android.view.View

/**
 * The Album art page, opened from the Visualizer page ([PickerLockIconPage]), under a pinned preview of the lock
 * screen with the chosen style ([PickerAlbumArtPreview]): the switch ([NowPlayingArtSetting]) and, while it is on, how
 * the art fills the lock screen ([NowPlayingArtStyle]) and, with the large player, whether it has large controls
 * ([NowPlayingArtControlsSetting]) and what a tap on the notification icons does ([NowPlayingArtShelfSetting]). The preview and SystemUI follow each change at once.
 */
internal class PickerAlbumArtPage(private val rows: PickerRows) {

    fun show(parent: PickerPage, onClosed: () -> Unit) {
        val context = parent.content.context
        val resolver = context.contentResolver
        val page = parent.subpage(TITLE, onClosed)
        page.pinPreview(PickerAlbumArtPreview(context))

        val main = rows.group(context)
        val switchRow = rows.row(main, SWITCH_TITLE, DESCRIPTION) ?: return
        main.addView(switchRow.view)
        rows.shape(main)
        page.content.addView(main)
        val toggle = rows.switchAtEnd(switchRow, NowPlayingArtSetting.isOn(resolver)) { NowPlayingArtSetting.set(resolver, it) }
        val styles = page.choices(STYLE_TITLE, NowPlayingArtStyle.entries, { it.title }, { it.description }) {
            NowPlayingArtStyleSetting.put(resolver, it)
        }

        val controls = rows.group(context)
        val controlsRow = rows.row(controls, CONTROLS_TITLE, CONTROLS_DESCRIPTION) ?: return
        controls.addView(controlsRow.view)
        val shelfRow = rows.row(controls, SHELF_TITLE, SHELF_DESCRIPTION) ?: return
        controls.addView(shelfRow.view)
        rows.shape(controls)
        val player = page.section(PLAYER_TITLE, controls)
        val large = rows.switchAtEnd(controlsRow, NowPlayingArtControlsSetting.isOn(resolver)) { NowPlayingArtControlsSetting.set(resolver, it) }
        val shelf = rows.switchAtEnd(shelfRow, NowPlayingArtShelfSetting.isOn(resolver)) { NowPlayingArtShelfSetting.set(resolver, it) }

        fun render() {
            val on = NowPlayingArtSetting.isOn(resolver)
            if (toggle.isChecked != on) toggle.isChecked = on
            styles.render(NowPlayingArtStyleSetting.get(resolver), if (on) View.VISIBLE else View.GONE)
            val controlled = NowPlayingArtControlsSetting.isOn(resolver)
            if (large.isChecked != controlled) large.isChecked = controlled
            val shrinks = NowPlayingArtShelfSetting.isOn(resolver)
            if (shelf.isChecked != shrinks) shelf.isChecked = shrinks
            player.shown = on && NowPlayingArtStyleSetting.get(resolver).largePlayer
        }
        page.keep(NowPlayingArtSetting.observe(resolver, ::render))
        page.keep(NowPlayingArtStyleSetting.observe(resolver, ::render))
        page.keep(NowPlayingArtControlsSetting.observe(resolver, ::render))
        page.keep(NowPlayingArtShelfSetting.observe(resolver, ::render))
        page.show()
    }

    companion object {
        const val TITLE = "Album art"
        private const val SWITCH_TITLE = "Show album art on the lock screen"
        private const val DESCRIPTION = "Fills the lock screen with the art of what plays"
        private const val STYLE_TITLE = "Style"
        private const val PLAYER_TITLE = "Player"
        private const val CONTROLS_TITLE = "Large controls"
        private const val CONTROLS_DESCRIPTION = "Bigger buttons and seek bar on the large player. Turn off for Android's own layout."
        private const val SHELF_TITLE = "Tap notification icons to shrink the player"
        private const val SHELF_DESCRIPTION = "Makes room to read notifications on the lock screen. Turn off to open the notification shade instead."

        /** What the Visualizer page says of the album art: its style, or that it is off. */
        fun summary(resolver: ContentResolver): String =
            if (NowPlayingArtSetting.isOn(resolver)) NowPlayingArtStyleSetting.get(resolver).title else "Off"
    }
}
