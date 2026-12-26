package my.github.MrxSiN.pixellockscreenevolved.host

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Something about the charge worth a warning, [severe] where it needs attention rather than just a note. SystemUI's own
 * charging line tells none of them (MEASURED, CP4A.261205.008.B2: at most the level), so each is written out.
 */
internal enum class ChargeWarning(val text: String, val severe: Boolean) {
    TOO_WARM("Battery too warm", true),
    TOO_COLD("Battery too cold", true),
    OVER_VOLTAGE("Charger voltage too high", true),
    BATTERY_FAULT("Battery needs attention", true),
    PORT_WET("Liquid or debris in the USB port", true),
    UNRELIABLE("Cable or charger may be unreliable", false),
    POWER_LIMITED("Charger is limiting power", false),
    PAUSED("Charging paused", false),
}

/** What the phone is charged from, as each has a look of its own ([ChargePainter]). */
internal enum class ChargeSource {
    /** A charger's cable, or a dock's contacts. */
    CABLE,

    /** A computer's USB port, or any other host the phone is connected to as it charges. */
    USB,
    WIRELESS,

    /** A charger's cable with Pixel's Extreme charging turned on ([ExtremeCharging]). */
    EXTREME;

    companion object {
        /**
         * From the battery broadcast's `plugged`, whether a USB host has [connected] to the phone (a computer's fast port
         * counts as a charger there), and whether Extreme charging is on, which says more than what it runs through.
         */
        fun of(plugged: Int, connected: Boolean, extreme: Boolean = false): ChargeSource = when {
            extreme -> EXTREME
            plugged and PLUGGED_WIRELESS != 0 -> WIRELESS
            plugged and PLUGGED_USB != 0 || connected -> USB
            else -> CABLE
        }

        /** `BatteryManager.BATTERY_PLUGGED_USB` and `_WIRELESS`. */
        private const val PLUGGED_USB = 2
        private const val PLUGGED_WIRELESS = 4
    }
}

/**
 * How Pixel's battery protection shapes this charge, as SystemUI reads it: Settings' **Charging optimization** set
 * to **Limit to 80%** (secure `charge_optimization_mode` 1), and the battery broadcast's `android.os.extra.CHARGING_STATUS`,
 * the health HAL's charging state (4 long life: held at the limit, or Battery Defender after days on the charger, and
 * with the limit on also all the way there, MEASURED on a Pixel 11 Pro charging at 48%;
 * 5 adaptive: Adaptive Charging holding until it is time to finish by the alarm).
 */
internal enum class ChargePolicy {
    /** Charging to full. */
    NONE,

    /** Charging, and will stop at the limit. */
    LIMITED,

    /** Held at the limit to protect the battery, or on the way to it. */
    HELD,

    /** Held by Adaptive Charging, which finishes later, in time for the alarm. */
    ADAPTIVE;

    /** Whether charging is paused here on purpose, so not to be warned about. */
    val holds: Boolean get() = this == HELD || this == ADAPTIVE

    companion object {
        /** The health HAL's `BatteryChargingState`: `LONG_LIFE` and `ADAPTIVE`. */
        const val STATE_LONG_LIFE = 4
        const val STATE_ADAPTIVE = 5

        fun of(chargingState: Int, limitOn: Boolean): ChargePolicy = when (chargingState) {
            STATE_ADAPTIVE -> ADAPTIVE
            STATE_LONG_LIFE -> HELD
            else -> if (limitOn) LIMITED else NONE
        }
    }
}

/**
 * The phone's charge as the battery broadcast and `BatteryManager` tell it, reduced to what the lock screen shows.
 * [watts] is what flows in now where the battery reports its current, else what the charger offers, to a tenth
 * of a watt, so a reading that has not really changed compares equal and draws nothing new; [amps] the
 * current into the battery, to a tenth of an amp (0 where unknown); [celsius] the battery's temperature, where known;
 * [peakWatts] the most that flowed in since plugging in ([ChargePeak]) and [chargerWatts] the most the charger agreed
 * to supply, both 0 where unknown; [policy] Pixel's battery protection, and [cap] the level it lets the battery reach (1 where none).
 */
internal data class ChargeState(
    val plugged: Boolean,
    val level: Float,
    val charging: Boolean,
    val full: Boolean,
    val watts: Float,
    val warning: ChargeWarning?,
    val amps: Float = 0f,
    val celsius: Int? = null,
    val policy: ChargePolicy = ChargePolicy.NONE,
    val peakWatts: Float = 0f,
    val chargerWatts: Float = 0f,
    val source: ChargeSource = ChargeSource.CABLE,
) {
    val cap: Float get() = when {
        policy == ChargePolicy.NONE -> 1f
        // Its wait is over: on to full, in time for the alarm.
        policy == ChargePolicy.ADAPTIVE && charging && level > LIMIT -> 1f
        else -> LIMIT
    }

    /** How near the charge is to its goal, 0 to 1: the limit is the goal where there is one, so a phone kept at 80% is full there. */
    val fill: Float get() = (level / cap).coerceAtMost(1f)

    /** How far past the limit it has gone, 0 at the limit to 1 at 100%. */
    val over: Float get() = if (cap < 1f) ((level - cap) / (1f - cap)).coerceIn(0f, 1f) else 0f

    /** Charging past the limit, which Pixel lets a limited battery do now and then to keep its reading of the capacity right. */
    val recalibrating: Boolean get() = (policy == ChargePolicy.LIMITED || policy == ChargePolicy.HELD) && charging && level > cap + LEVEL_STEP / 2

    /** Whether the charge has got where it is going, for now. */
    val done: Boolean get() = full || policy.holds && !recalibrating && (!charging || level >= cap)

    /** Whether power is flowing into the battery and nothing is wrong. */
    val flowing: Boolean get() = plugged && charging && !done && warning?.severe != true

    companion object {
        val UNPLUGGED = ChargeState(false, 0f, false, false, 0f, null)

        /**
         * Reads the battery broadcast's extras: `plugged`, `level` of `scale`, `status`, `health`, `voltage` in mV,
         * `max_charging_current` in µA and `max_charging_voltage` in µV (0 when unknown, read as 5 V as SystemUI
         * does); the battery's current in µA (its average where the device keeps one), either sign; any warning the USB port raises; and `temperature`
         * in tenths of a degree, [UNKNOWN] where the broadcast has none; the HAL's charging state
         * (`android.os.extra.CHARGING_STATUS`) and whether the 80% limit is on ([ChargePolicy]).
         */
        fun of(
            plugged: Int, level: Int, scale: Int, status: Int, health: Int, voltageMv: Int,
            maxCurrentUa: Int, maxVoltageUv: Int, currentUa: Int, portWarning: ChargeWarning?,
            temperatureTenths: Int = UNKNOWN, chargingState: Int = UNKNOWN, limitOn: Boolean = false,
            usbConnected: Boolean = false, extreme: Boolean = false,
        ): ChargeState {
            if (plugged == 0) return UNPLUGGED
            val fraction = if (scale > 0) (level.toFloat() / scale).coerceIn(0f, 1f) else 0f
            val full = status == STATUS_FULL || fraction >= 1f
            val charging = status == STATUS_CHARGING
            val rated = if (maxCurrentUa > 0) maxCurrentUa / 1e6f * (if (maxVoltageUv > 0) maxVoltageUv else DEFAULT_VOLTAGE_UV) / 1e6f else 0f
            val live = if (charging && currentUa != 0 && voltageMv > 0) abs(currentUa) / 1e6f * voltageMv / 1000f else 0f
            val policy = ChargePolicy.of(chargingState, limitOn)
            val warning = when (health) {
                HEALTH_OVERHEAT -> ChargeWarning.TOO_WARM
                HEALTH_COLD -> ChargeWarning.TOO_COLD
                HEALTH_OVER_VOLTAGE -> ChargeWarning.OVER_VOLTAGE
                HEALTH_DEAD, HEALTH_FAILURE -> ChargeWarning.BATTERY_FAULT
                // Held on purpose by the battery's protection: not a pause to warn about.
                else -> portWarning ?: ChargeWarning.PAUSED.takeIf { !charging && !full && status == STATUS_NOT_CHARGING && !policy.holds }
            }
            return ChargeState(
                plugged = true,
                level = fraction,
                charging = charging,
                full = full,
                watts = tenths(if (live > 0f) live else rated),
                warning = warning,
                amps = if (live > 0f) tenths(abs(currentUa) / 1e6f) else 0f,
                celsius = if (temperatureTenths == UNKNOWN) null else (temperatureTenths / 10f).roundToInt(),
                policy = policy,
                // Only with a voltage of its own: the assumed 5 V is good enough for a wave, not for a figure.
                chargerWatts = if (maxVoltageUv > 0) tenths(rated) else 0f,
                source = ChargeSource.of(plugged, usbConnected, extreme),
            )
        }

        fun tenths(value: Float): Float = (value * 10).roundToInt() / 10f

        /** No reading. */
        const val UNKNOWN = Int.MIN_VALUE

        /**
         * The level Pixel's battery protection holds at: the 80% limit, Battery Defender and Adaptive Charging's
         * wait. SystemUI compares the level with this same 80 (`BatteryControllerImplGoogle.isBatteryDefenderMode`).
         */
        const val LIMIT = 0.8f

        /** The battery's level moves in whole percents. */
        private const val LEVEL_STEP = 0.01f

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
 * The most power that flowed into the battery since plugging in, from the readings taken: every second on an awake
 * lock screen, else with the battery broadcasts. The first [settleMs] after a plug-in are left out, as the average
 * current still holds what the phone was using, with a sign that differs between devices.
 */
internal class ChargePeak(private val settleMs: Long) {
    private var peak = 0f
    private var countsFrom = 0L

    /** [state], read at [now] (ms), with the peak so far. */
    fun of(state: ChargeState, now: Long): ChargeState {
        if (!state.plugged) {
            peak = 0f
            countsFrom = now + settleMs
            return state
        }
        // With no current reading, the watts are the charger's rating.
        if (state.charging && state.amps > 0f && now >= countsFrom) peak = maxOf(peak, state.watts)
        return state.copy(peakWatts = peak)
    }

    fun clear() {
        peak = 0f
        countsFrom = 0L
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
 * The line shown above SystemUI's own charging line ([IndicationLine]): only what that line, on the lock screen and
 * the always-on display, does not already say. It tells the percentage, how fast and the time to full, so none of
 * those are repeated here.
 */
internal object ChargeText {

    /**
     * A warning, always, and alone; otherwise those of the power
     * and current flowing in, the battery's temperature and what the USB link carries that are among [details];
     * null where there is nothing SystemUI does not say. The power that flows now stands alone, or says "now" beside
     * its peak or the charger's rating; the rating says whose it is, as it is a limit and not what flows.
     */
    fun line(state: ChargeState, usb: UsbLink, details: Set<ChargeDetail>): String? {
        if (!state.plugged) return null
        state.warning?.let { return it.text }
        val usbShown = ChargeDetail.USB in details
        val peak = watts(state.peakWatts)?.takeIf { ChargeDetail.PEAK in details && state.charging }?.let { "$it peak" }
        val charger = watts(state.chargerWatts)?.takeIf { ChargeDetail.CHARGER in details && state.charging }?.let { "$it charger" }
        return listOfNotNull(
            RECALIBRATING.takeIf { state.recalibrating && details.isNotEmpty() },
            // Measured power only: with no current reading, [ChargeState.watts] is the charger's rating.
            watts(state.watts).takeIf { ChargeDetail.POWER in details && state.charging && state.amps > 0f }
                ?.let { if (peak != null || charger != null) "$it now" else it },
            peak,
            charger,
            amps(state.amps).takeIf { ChargeDetail.CURRENT in details && state.charging },
            state.celsius?.takeIf { ChargeDetail.TEMPERATURE in details }?.let { "$it °C" },
            usb.mbps?.takeIf { usbShown && usb.carriesData }?.let(::speed),
            usb.mode?.takeIf { usbShown && usb.carriesData },
            "Powering accessory".takeIf { usbShown && usb.powerOut },
        ).joinToString(SEPARATOR).ifEmpty { null }
    }

    /** [line] as it may wrap on a narrow screen: between its figures, never inside one ("1.7 A"). */
    fun wrappable(line: String): String = line.split(SEPARATOR).joinToString(SEPARATOR) { it.replace(' ', NO_BREAK) }

    private const val SEPARATOR = " · "

    /** Why a battery limited to 80% goes on past it. */
    private const val RECALIBRATING = "Past 80% to recalibrate"
    private const val NO_BREAK = '\u00A0'

    /** "18 W", "7.5 W"; nothing below half a watt, where the battery reports no useful figure. */
    fun watts(watts: Float): String? = when {
        watts < 0.5f -> null
        watts < 10f -> "${ChargeState.tenths(watts)} W".replace(".0 W", " W")
        else -> "${watts.roundToInt()} W"
    }

    /** "2.1 A"; nothing below a twentieth of an amp, or where the battery reports no current. */
    fun amps(amps: Float): String? = if (amps < 0.05f) null else "${ChargeState.tenths(amps)} A".replace(".0 A", " A")

    /** "480 Mbps", "5 Gbps", "10 Gbps". */
    fun speed(mbps: Int): String = if (mbps >= 1000) "${(mbps / 100) / 10f} Gbps".replace(".0 Gbps", " Gbps") else "$mbps Mbps"
}

/**
 * Paces the charge's line: the readings change every second while SystemUI's line takes over a second to change, so
 * the figures shown are the mean of the readings since the line last changed, and move at most every [everyMs].
 * Anything else the line says (it comes or goes, a warning, the USB link) changes at once.
 */
internal class ChargeLinePacer(private val everyMs: Long) {
    private var shown: String? = null
    private var shownAt = 0L
    private var watts = 0f
    private var amps = 0f
    private var count = 0

    /** The line to show at [now] (ms) for this reading; [force] shows it as it is, as after a setting changes. */
    fun line(state: ChargeState, usb: UsbLink, details: Set<ChargeDetail>, now: Long, force: Boolean = false): String? {
        if (state.plugged) {
            watts += state.watts
            amps += state.amps
            count++
        }
        val mean = if (count > 0) state.copy(watts = ChargeState.tenths(watts / count), amps = ChargeState.tenths(amps / count)) else state
        val text = ChargeText.line(mean, usb, details)
        val previous = shown
        val due = force || text == null || previous == null || now - shownAt >= everyMs || shape(text) != shape(previous)
        if (due) {
            shown = text
            shownAt = now
            reset()
        }
        return shown
    }

    fun clear() {
        shown = null
        reset()
    }

    private fun reset() {
        watts = 0f
        amps = 0f
        count = 0
    }

    /** The line with its figures taken out: what it says, not how much. */
    private fun shape(line: String): String = FIGURES.replace(line, "#")

    private companion object {
        val FIGURES = Regex("""\d+(\.\d+)?""")
    }
}
