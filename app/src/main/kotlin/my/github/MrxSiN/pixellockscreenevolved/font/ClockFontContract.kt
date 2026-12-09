package my.github.MrxSiN.pixellockscreenevolved.font

import android.net.Uri

/**
 * How SystemUI and Wallpaper & style reach the clock font imported in the module's own app ([ClockFontImport]):
 * [ClockFontProvider] serves it under [uri], read-only, to them alone. A query answers one row, [NAME] and [STAMP],
 * or none while no font is imported; [STAMP] tells one imported font from another, so a host copies it only as it
 * changes; [CLEAR] forgets it.
 */
object ClockFontContract {

    const val NAME = "name"
    const val STAMP = "stamp"
    const val CLEAR = "clear"

    /** The import screen, in the module's own package. */
    const val IMPORT_ACTIVITY = "my.github.MrxSiN.pixellockscreenevolved.font.ClockFontImport"

    fun authority(modulePackage: String) = "$modulePackage.clockfont"

    fun uri(modulePackage: String): Uri = Uri.parse("content://${authority(modulePackage)}/font")
}
