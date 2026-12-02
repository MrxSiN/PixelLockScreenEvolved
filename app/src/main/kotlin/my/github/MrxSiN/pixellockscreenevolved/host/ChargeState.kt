package my.github.MrxSiN.pixellockscreenevolved.host

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Something about the charge worth a warning, [severe] where it needs attention rather than just a note. Those
 * [fromPort] are the ones SystemUI's own charging line does not tell; the others it does, so only the ring's colour
 * shows them here.
 */
internal enum class ChargeWarning(val text: String, val severe: Boolean, val fromPort: Boolean = false) {
    TOO_WARM("Charging paused, phone too warm", true),
    TOO_COLD("Charging paused, phone too cold", true),
    OVER_VOLTAGE("Charger voltage too high", true),
    BATTERY_FAULT("Battery needs attention", true),
    PORT_WET("Liquid or debris in the USB port", true, fromPort = true),
    UNRELIABLE("Cable or charger may be unreliable", false, fromPort = true),
    POWER_LIMITED("Charger is limiting power", false, fromPort = true),
    PAUSED("Charging paused", false),
}

/**
 * The phone's charge as the battery broadcast and `BatteryManager` tell it, reduced to what the lock screen shows.
 * [watts] is what flows in now where the battery reports its current, else what the charger offers, to a tenth of a
 * watt, so a reading that has not really changed compares equal and draws nothing new.
 */
internal data class ChargeState(
    val plugged: Boolean,
    val level: Float,
    val charging: Boolean,
    val full: Boolean,
    val watts: Float,
    val warning: ChargeWarning?,
) {
    companion object {
        val UNPLUGGED = ChargeState(false, 0f, false, false, 0f, null)

        /**
         * Reads the battery broadcast's extras: `plugged`, `level` of `scale`, `status`, `health`, `voltage` in mV,
         * `max_charging_current` in µA and `max_charging_voltage` in µV (0 when unknown, read as 5 V as SystemUI
         * does); the battery's current now in µA, either sign; and any warning the USB port raises.
         */
        fun of(
            plugged: Int, level: Int, scale: Int, status: Int, health: Int, voltageMv: Int,
            maxCurrentUa: Int, maxVoltageUv: Int, currentUa: Int, portWarning: ChargeWarning?,
        ): ChargeState {
            if (plugged == 0) return UNPLUGGED
            val fraction = if (scale > 0) (level.toFloat() / scale).coerceIn(0f, 1f) else 0f
            val full = status == STATUS_FULL || fraction >= 1f
            val charging = status == STATUS_CHARGING
            val rated = if (maxCurrentUa > 0) maxCurrentUa / 1e6f * (if (maxVoltageUv > 0) maxVoltageUv else DEFAULT_VOLTAGE_UV) / 1e6f else 0f
            val live = if (charging && currentUa != 0 && voltageMv > 0) abs(currentUa) / 1e6f * voltageMv / 1000f else 0f
            val warning = when (health) {
                HEALTH_OVERHEAT -> ChargeWarning.TOO_WARM
                HEALTH_COLD -> ChargeWarning.TOO_COLD
                HEALTH_OVER_VOLTAGE -> ChargeWarning.OVER_VOLTAGE
                HEALTH_DEAD, HEALTH_FAILURE -> ChargeWarning.BATTERY_FAULT
                else -> portWarning ?: ChargeWarning.PAUSED.takeIf { !charging && !full && status == STATUS_NOT_CHARGING }
            }
            return ChargeState(
                plugged = true,
                level = fraction,
                charging = charging,
                full = full,
                watts = ((if (live > 0f) live else rated) * 10).roundToInt() / 10f,
                warning = warning,
            )
        }

        private const val STATUS_CHARGING = 2
        private const val STATUS_NOT_CHARGING = 4
        private const val STATUS_FULL = 5
        private const val HEALTH_OVERHEAT = 3
        private const val HEALTH_DEAD = 4
        private const val HEALTH_OVER_VOLTAGE = 5
        private const val HEALTH_FAILURE = 6
        private const val HEALTH_COLD = 7
        private const val DEFAULT_VOLTAGE_UV = 5_000_000
    }
}

/**
 * What the USB port carries besides power, where the phone can tell: its [mode] as Settings names it, the speed the
 * link negotiated in Mbps, and whether power flows out of the phone ([powerOut]).
 */
internal data class UsbLink(val mode: String?, val mbps: Int?, val powerOut: Boolean) {

    /** Whether data, not just power, crosses the link. */
    val carriesData: Boolean get() = mode != null && mode != CHARGING_ONLY

    companion object {
        const val CHARGING_ONLY = "Charging only"
        val NONE = UsbLink(null, null, false)

        /** The mode from the USB state broadcast's function flags, named as Settings' USB preferences name them. */
        fun mode(connected: Boolean, functions: Set<String>): String? = when {
            !connected -> null
            "mtp" in functions -> "File transfer"
            "ptp" in functions -> "PTP"
            "rndis" in functions || "ncm" in functions -> "USB tethering"
            "midi" in functions -> "MIDI"
            "uvc" in functions -> "Webcam"
            else -> CHARGING_ONLY
        }
    }
}

/**
 * The one line the lock icon shows for a charge: only what SystemUI's own charging line, on the lock screen and the
 * always-on display, does not already say. That line tells the percentage, how fast and the time to full, and the
 * battery's own warnings, so none of those are repeated here.
 */
internal object ChargeText {

    /**
     * A warning from the USB port, always; nothing beside the battery's own warnings; otherwise, where [detailed],
     * the watts and what the USB link carries;
     * null where there is nothing SystemUI does not say.
     */
    fun line(state: ChargeState, usb: UsbLink, detailed: Boolean): String? {
        if (!state.plugged) return null
        // SystemUI tells the battery's own warnings; the port's it does not.
        state.warning?.let { return if (it.fromPort) it.text else null }
        if (!detailed) return null
        return listOfNotNull(
            watts(state.watts).takeIf { state.charging },
            usb.mode?.takeIf { usb.carriesData },
            usb.mbps?.takeIf { usb.carriesData }?.let(::speed),
            "Powering accessory".takeIf { usb.powerOut },
        ).joinToString(" · ").ifEmpty { null }
    }

    /** "18 W", "7.5 W"; nothing below half a watt, where the battery reports no useful figure. */
    fun watts(watts: Float): String? = when {
        watts < 0.5f -> null
        watts < 10f -> "${(watts * 10).roundToInt() / 10f} W".replace(".0 W", " W")
        else -> "${watts.roundToInt()} W"
    }

    /** "480 Mbps", "5 Gbps", "10 Gbps". */
    fun speed(mbps: Int): String = if (mbps >= 1000) "${(mbps / 100) / 10f} Gbps".replace(".0 Gbps", " Gbps") else "$mbps Mbps"
}
