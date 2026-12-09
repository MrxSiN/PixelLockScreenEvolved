package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.Context
import android.content.res.Resources

/**
 * SystemUI's own wallpaper on the always-on display: the photo in colour, blurred and dimmed, on devices that support
 * it (Pixel 10 and later). Where it is supported the module leaves Color to it and keeps it off for every other style
 * ([AodWallpaperSetting.keepStockInStep]), which the module draws on a dark scrim as on older phones.
 */
internal object StockAodWallpaper : SecureSwitch("doze_always_on_wallpaper_enabled") {

    /**
     * Whether the device supports it, decided as SystemUI decides: its integer `config_dozeSupportsAodWallpaperOverride`
     * (0 no, 1 yes, -1 ask the framework), then the framework's bool `config_dozeSupportsAodWallpaper`. Looked up by
     * name, as ids move between builds; a name that is gone reads as unsupported.
     */
    fun supported(context: Context): Boolean = runCatching {
        val systemUi = if (context.packageName == SYSTEMUI) context.resources
        else context.packageManager.getResourcesForApplication(SYSTEMUI)
        val override = systemUi.getIdentifier("config_dozeSupportsAodWallpaperOverride", "integer", SYSTEMUI)
            .takeIf { it != 0 }?.let(systemUi::getInteger) ?: ASK_FRAMEWORK
        if (override != ASK_FRAMEWORK) return@runCatching override == 1
        val framework = Resources.getSystem()
        val id = framework.getIdentifier("config_dozeSupportsAodWallpaper", "bool", "android")
        id != 0 && framework.getBoolean(id)
    }.getOrDefault(false)

    private const val SYSTEMUI = "com.android.systemui"
    private const val ASK_FRAMEWORK = -1
}
