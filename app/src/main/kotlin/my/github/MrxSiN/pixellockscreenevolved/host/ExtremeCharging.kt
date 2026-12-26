package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.ContentResolver
import android.provider.Settings

/**
 * Pixel's Extreme charging (Pixel 11 Pro), as SystemUI itself follows it: its `BatteryChargingRepository` keeps the
 * mode in a global setting, which it writes as the mode is turned on or off and clears as the phone is unplugged
 * (read from CP4A.261205.008.B2). Only ever read here. A phone without the mode has no such setting.
 */
internal object ExtremeCharging {
    private const val KEY = "bodega_enabled"

    fun isOn(resolver: ContentResolver): Boolean = Settings.Global.getInt(resolver, KEY, 0) == 1

    /** Whether this phone has the mode. */
    fun exists(resolver: ContentResolver): Boolean = Settings.Global.getString(resolver, KEY) != null

    /** Calls [onChange] on the main thread now and whenever the mode is turned on or off, until closed. */
    fun observe(resolver: ContentResolver, onChange: () -> Unit): AutoCloseable =
        SettingObservation(resolver, Settings.Global.getUriFor(KEY), descendants = false, onChange = onChange)
}
