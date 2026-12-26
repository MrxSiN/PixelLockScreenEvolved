package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

import java.lang.reflect.Method

/**
 * Follows the phone's charge and its USB port for the lock icon ([ChargeEffects]), in SystemUI, which may read them:
 * the battery broadcast (sticky, so it answers at once), the USB state broadcast for the port's mode, and
 * `UsbManager`'s port status (SystemUI holds MANAGE_USB) for the negotiated speed, the power role, the compliance
 * warnings and contaminant detection. Nothing is changed and nothing leaves SystemUI. Live transfer speed is not
 * read: Android offers no source for it.
 *
 * The battery's current is read once a second only while [live] (an awake lock screen showing a charge), to keep the
 * watts current; otherwise the reading changes only with the broadcasts. [onChange] hears only readings that differ
 * from the last. The port's system API is looked up once, the first time a port is read. Call [stop] when the lock
 * icon goes away.
 */
internal class ChargeWatcher(private val context: Context, private val onChange: (ChargeState, UsbLink) -> Unit) {

    private val main = Handler(Looper.getMainLooper())
    private val battery = context.getSystemService(BatteryManager::class.java)
    private var lastBattery: Intent? = null
    private var usbConnected = false
    private var usbFunctions = emptySet<String>()
    private var port = PortReading.NONE
    private var started = false
    private var published = false
    private var portApi: PortApi? = null
    private var limitOn = false
    private var extreme = false
    private var extremeWatch: AutoCloseable? = null
    private val peak = ChargePeak(SETTLE_MS)

    var state = ChargeState.UNPLUGGED
        private set
    var usb = UsbLink.NONE
        private set

    /** Whether the watts are kept current, once a second; only while an awake lock screen shows the charge. */
    var live = false
        set(value) {
            if (field == value) return
            field = value
            main.removeCallbacks(poll)
            if (value) main.post(poll)
        }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_BATTERY_CHANGED -> {
                    lastBattery = intent
                    // Changing the limit changes the charging state too, so the broadcast follows it.
                    limitOn = readLimit()
                }
                ACTION_USB_STATE -> {
                    usbConnected = intent.getBooleanExtra("connected", false)
                    usbFunctions = FUNCTIONS.filterTo(HashSet()) { intent.getBooleanExtra(it, false) }
                    port = readPort()
                }
                ACTION_USB_PORT_CHANGED -> port = readPort()
            }
            publish()
        }
    }

    private val poll = object : Runnable {
        override fun run() {
            publish()
            if (live) main.postDelayed(this, POLL_MS)
        }
    }

    fun start() {
        if (started) return
        started = true
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(ACTION_USB_STATE)
            addAction(ACTION_USB_PORT_CHANGED)
        }
        limitOn = readLimit()
        // Turned on and off by itself while plugged in, with no battery broadcast to follow.
        extremeWatch = ExtremeCharging.observe(context.contentResolver) {
            extreme = ExtremeCharging.isOn(context.contentResolver)
            publish()
        }
        context.registerReceiver(receiver, filter, null, main, Context.RECEIVER_NOT_EXPORTED)
        publish()
    }

    fun stop() {
        if (!started) return
        started = false
        published = false
        live = false
        runCatching { context.unregisterReceiver(receiver) }
        extremeWatch?.close()
        extremeWatch = null
        state = ChargeState.UNPLUGGED
        usb = UsbLink.NONE
        peak.clear()
    }

    private fun publish() {
        val intent = lastBattery ?: return
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val reading = ChargeState.of(
            plugged = plugged,
            level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, 0),
            scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100),
            status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, 0),
            health = intent.getIntExtra(BatteryManager.EXTRA_HEALTH, 0),
            voltageMv = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0),
            maxCurrentUa = intent.getIntExtra(EXTRA_MAX_CHARGING_CURRENT, 0),
            maxVoltageUv = intent.getIntExtra(EXTRA_MAX_CHARGING_VOLTAGE, 0),
            currentUa = if (plugged != 0) current() else 0,
            portWarning = port.warning,
            temperatureTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, ChargeState.UNKNOWN),
            chargingState = intent.getIntExtra(EXTRA_CHARGING_STATUS, ChargeState.UNKNOWN),
            limitOn = limitOn,
            usbConnected = usbConnected,
            extreme = extreme,
        )
        val next = peak.of(reading, SystemClock.elapsedRealtime())
        val link = UsbLink(UsbLink.mode(usbConnected, usbFunctions), port.mbps, port.powerOut)
        // The first reading after start always goes out: it is how things stand.
        if (published && next == state && link == usb) return
        published = true
        state = next
        usb = link
        onChange(next, link)
    }

    /**
     * The battery's current in µA, 0 where unknown: the average, steadier than the instant reading, which swings by
     * half an amp between samples; the instant reading where the device keeps no average.
     */
    private fun current(): Int =
        battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE).takeIf { it != Int.MIN_VALUE && it != 0 }
            ?: battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW).takeIf { it != Int.MIN_VALUE }
            ?: 0

    /** Whether Settings' Charging optimization is Limit to 80%, read as SystemUI's `PowerUtils` reads it. */
    private fun readLimit(): Boolean =
        android.provider.Settings.Secure.getInt(context.contentResolver, CHARGE_OPTIMIZATION_MODE, 0) == LIMIT_MODE

    /** What the connected port says of itself, read through `UsbManager`'s system API; nothing where it cannot be read. */
    private fun readPort(): PortReading = runCatching {
        val manager = context.getSystemService(Context.USB_SERVICE) ?: return PortReading.NONE
        val api = portApi ?: PortApi(manager.javaClass).also { portApi = it }
        val ports = api.getPorts.invoke(manager) as? List<*> ?: return PortReading.NONE
        for (port in ports) {
            val status = port?.let { api.getStatus(it).invoke(it) } ?: continue
            val type = api.status(status.javaClass)
            if (type.isConnected.invoke(status) != true) continue
            val warnings = (type.complianceWarnings?.invoke(status) as? IntArray) ?: IntArray(0)
            val wet = type.contaminant?.invoke(status) == CONTAMINANT_DETECTED
            val mbps = runCatching { api.bandwidth?.invoke(manager) as Int }.getOrDefault(0)
            return PortReading(
                warning = when {
                    wet -> ChargeWarning.PORT_WET
                    INPUT_POWER_LIMITED in warnings -> ChargeWarning.POWER_LIMITED
                    warnings.any { it != DEBUG_ACCESSORY } -> ChargeWarning.UNRELIABLE
                    else -> null
                },
                mbps = mbps.takeIf { it > 0 },
                powerOut = type.powerRole?.invoke(status) == POWER_ROLE_SOURCE,
            )
        }
        PortReading.NONE
    }.getOrDefault(PortReading.NONE)

    /** `UsbManager`'s port API, looked up once by name; the optional members are null where a build lacks them. */
    private class PortApi(manager: Class<*>) {
        val getPorts: Method = manager.getMethod("getPorts")
        val bandwidth: Method? = runCatching { manager.getMethod("getUsbBandwidthMbps") }.getOrNull()
        private var portGetStatus: Method? = null
        private var statusType: StatusApi? = null

        fun getStatus(port: Any): Method = portGetStatus ?: port.javaClass.getMethod("getStatus").also { portGetStatus = it }

        fun status(type: Class<*>): StatusApi = statusType ?: StatusApi(type).also { statusType = it }
    }

    private class StatusApi(type: Class<*>) {
        val isConnected: Method = type.getMethod("isConnected")
        val complianceWarnings: Method? = runCatching { type.getMethod("getComplianceWarnings") }.getOrNull()
        val contaminant: Method? = runCatching { type.getMethod("getContaminantDetectionStatus") }.getOrNull()
        val powerRole: Method? = runCatching { type.getMethod("getCurrentPowerRole") }.getOrNull()
    }

    private data class PortReading(val warning: ChargeWarning?, val mbps: Int?, val powerOut: Boolean) {
        companion object {
            val NONE = PortReading(null, null, false)
        }
    }

    private companion object {
        /** `UsbManager.ACTION_USB_STATE` and `ACTION_USB_PORT_CHANGED`, hidden from the SDK. */
        const val ACTION_USB_STATE = "android.hardware.usb.action.USB_STATE"
        const val ACTION_USB_PORT_CHANGED = "android.hardware.usb.action.USB_PORT_CHANGED"

        /** `BatteryManager.EXTRA_CHARGING_STATUS`, hidden from the SDK: the health HAL's charging state. */
        const val EXTRA_CHARGING_STATUS = "android.os.extra.CHARGING_STATUS"

        /** Settings' Charging optimization, and its Limit to 80% value. */
        const val CHARGE_OPTIMIZATION_MODE = "charge_optimization_mode"
        const val LIMIT_MODE = 1

        /** `BatteryManager.EXTRA_MAX_CHARGING_CURRENT` and `_VOLTAGE`, hidden from the SDK. */
        const val EXTRA_MAX_CHARGING_CURRENT = "max_charging_current"
        const val EXTRA_MAX_CHARGING_VOLTAGE = "max_charging_voltage"

        /** The USB state broadcast's function flags this module names. */
        val FUNCTIONS = listOf("mtp", "ptp", "rndis", "ncm", "midi", "uvc")

        /** `UsbPortStatus` values. */
        const val CONTAMINANT_DETECTED = 3
        const val POWER_ROLE_SOURCE = 1
        const val DEBUG_ACCESSORY = 2
        const val INPUT_POWER_LIMITED = 5

        const val POLL_MS = 1000L

        /** How long after plugging in the average current is left out of the peak. */
        const val SETTLE_MS = 20_000L
    }
}
