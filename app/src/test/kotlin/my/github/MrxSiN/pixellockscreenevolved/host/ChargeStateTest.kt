package my.github.MrxSiN.pixellockscreenevolved.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargeStateTest {

    private fun state(
        plugged: Int = 2, level: Int = 63, status: Int = 2, health: Int = 2, voltageMv: Int = 4000,
        maxCurrentUa: Int = 3_000_000, maxVoltageUv: Int = 9_000_000, currentUa: Int = -4_500_000,
        port: ChargeWarning? = null,
    ) = ChargeState.of(plugged, level, 100, status, health, voltageMv, maxCurrentUa, maxVoltageUv, currentUa, port)

    @Test
    fun readsSourceLevelAndWatts() {
        val s = state()
        assertTrue(s.plugged)
        assertEquals(0.63f, s.level, 1e-6f)
        // Live: 4.5 A at 4.0 V, whatever the current's sign.
        assertEquals(18f, s.watts, 1e-3f)
        assertNull(s.warning)
    }

    @Test
    fun fallsBackToTheRatedPowerAndFiveVolts() {
        assertEquals(27f, state(currentUa = 0).watts, 1e-3f)
        assertEquals(15f, state(currentUa = 0, maxVoltageUv = 0).watts, 1e-3f)
    }

    @Test
    fun unpluggedIsNothing() {
        assertEquals(ChargeState.UNPLUGGED, state(plugged = 0))
        assertNull(ChargeText.line(state(plugged = 0), UsbLink.NONE, true))
    }

    @Test
    fun healthAndPortWarnings() {
        assertEquals(ChargeWarning.TOO_WARM, state(health = 3).warning)
        assertEquals(ChargeWarning.PORT_WET, state(port = ChargeWarning.PORT_WET).warning)
        assertEquals(ChargeWarning.PAUSED, state(status = 4).warning)
        // Full is not paused.
        assertNull(state(status = 5, level = 100).warning)
    }

    @Test
    fun theLineSaysOnlyWhatSystemUiDoesNot() {
        val usb = UsbLink("File transfer", 5000, false)
        // Percentage, speed and time to full are SystemUI's own line; the battery's warnings too.
        assertNull(ChargeText.line(state(), usb, detailed = false))
        assertEquals("18 W · File transfer · 5 Gbps", ChargeText.line(state(), usb, detailed = true))
        assertEquals("18 W", ChargeText.line(state(), UsbLink(UsbLink.CHARGING_ONLY, 480, false), detailed = true))
        assertNull(ChargeText.line(state(status = 5, level = 100), UsbLink.NONE, true))
        assertNull(ChargeText.line(state(health = 3), UsbLink.NONE, true))
        // The port's own warnings SystemUI does not tell, so they always show.
        assertEquals(ChargeWarning.PORT_WET.text, ChargeText.line(state(port = ChargeWarning.PORT_WET), UsbLink.NONE, detailed = false))
        assertEquals("Powering accessory", ChargeText.line(state(status = 3, currentUa = 0), UsbLink(null, null, true), true))
    }

    @Test
    fun usbModesAndUnits() {
        assertEquals("File transfer", UsbLink.mode(true, setOf("mtp", "adb")))
        assertEquals(UsbLink.CHARGING_ONLY, UsbLink.mode(true, setOf("adb")))
        assertNull(UsbLink.mode(false, setOf("mtp")))
        assertEquals("7.5 W", ChargeText.watts(7.5f))
        assertEquals("5 W", ChargeText.watts(5f))
        assertEquals("27 W", ChargeText.watts(27.3f))
        assertNull(ChargeText.watts(0.2f))
        assertEquals("480 Mbps", ChargeText.speed(480))
        assertEquals("5 Gbps", ChargeText.speed(5000))
        assertEquals("10 Gbps", ChargeText.speed(10000))
    }
}
