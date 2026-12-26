package my.github.MrxSiN.pixellockscreenevolved.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargeStateTest {

    private fun state(
        plugged: Int = 2, level: Int = 63, status: Int = 2, health: Int = 2, voltageMv: Int = 4000,
        maxCurrentUa: Int = 3_000_000, maxVoltageUv: Int = 9_000_000, currentUa: Int = -4_500_000,
        port: ChargeWarning? = null, temperature: Int = ChargeState.UNKNOWN, chargingState: Int = 1, limitOn: Boolean = false,
    ) = ChargeState.of(plugged, level, 100, status, health, voltageMv, maxCurrentUa, maxVoltageUv, currentUa, port, temperature, chargingState, limitOn)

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
        assertNull(ChargeText.line(state(plugged = 0), UsbLink.NONE, ALL))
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
        assertNull(ChargeText.line(state(), usb, emptySet()))
        assertEquals("18 W · 4.5 A · File transfer · 5 Gbps", ChargeText.line(state(), usb, ALL))
        assertEquals("18 W · 4.5 A", ChargeText.line(state(), UsbLink(UsbLink.CHARGING_ONLY, 480, false), ALL))
        // No current reading: no watts either, as they would be the charger's rating, not what flows.
        assertEquals("31 °C", ChargeText.line(state(currentUa = 0, temperature = 312), UsbLink.NONE, ALL))
        // Full: only the temperature is left to say.
        assertEquals("30 °C", ChargeText.line(state(status = 5, level = 100, temperature = 304), UsbLink.NONE, ALL))
        assertNull(ChargeText.line(state(status = 5, level = 100), UsbLink.NONE, ALL))
        assertNull(ChargeText.line(state(health = 3), UsbLink.NONE, ALL))
        // The port's own warnings SystemUI does not tell, so they always show.
        assertEquals(ChargeWarning.PORT_WET.text, ChargeText.line(state(port = ChargeWarning.PORT_WET), UsbLink.NONE, emptySet()))
        assertEquals("Powering accessory", ChargeText.line(state(status = 3, currentUa = 0), UsbLink(null, null, true), ALL))
        // Only the details chosen.
        assertEquals("4.5 A · File transfer · 5 Gbps", ChargeText.line(state(), UsbLink("File transfer", 5000, false), setOf(ChargeDetail.CURRENT, ChargeDetail.USB)))
        assertEquals("18 W", ChargeText.line(state(), UsbLink("File transfer", 5000, false), setOf(ChargeDetail.POWER)))
    }

    @Test
    fun usbModesAndUnits() {
        assertEquals("File transfer", UsbLink.mode(true, setOf("mtp", "adb")))
        assertEquals(UsbLink.CHARGING_ONLY, UsbLink.mode(true, setOf("adb")))
        assertNull(UsbLink.mode(false, setOf("mtp")))
        assertEquals("480 Mbps", ChargeText.speed(480))
        assertEquals("5 Gbps", ChargeText.speed(5000))
        assertEquals("10 Gbps", ChargeText.speed(10000))
    }

    @Test
    fun theLineMovesItsFiguresOnlyEveryFewSecondsAsTheirMean() {
        val pacer = ChargeLinePacer(15_000)
        assertEquals("18 W · 4.5 A", pacer.line(state(maxCurrentUa = 0), UsbLink.NONE, ALL, now = 0))
        // Within the window the figures hold, whatever the readings.
        assertEquals("18 W · 4.5 A", pacer.line(state(maxCurrentUa = 0, currentUa = -2_000_000), UsbLink.NONE, ALL, now = 5_000))
        // Past it, the mean of the readings since: 8 W at 2 A, then 16 W at 4 A.
        assertEquals("12 W · 3 A", pacer.line(state(maxCurrentUa = 0, currentUa = -4_000_000), UsbLink.NONE, ALL, now = 15_000))
        // What the line says, not how much, changes at once.
        assertEquals("16 W · 4 A · File transfer", pacer.line(state(maxCurrentUa = 0, currentUa = -4_000_000), UsbLink("File transfer", null, false), ALL, now = 16_000))
        assertEquals(null, pacer.line(state(plugged = 0), UsbLink.NONE, ALL, now = 17_000))
    }

    @Test
    fun pixelsBatteryProtectionCapsTheChargeWithoutAWarning() {
        assertEquals(ChargePolicy.NONE, state().policy)
        assertEquals(1f, state().cap, 0f)
        assertEquals(ChargePolicy.LIMITED, state(limitOn = true).policy)
        assertEquals(0.8f, state(limitOn = true).cap, 0f)
        // Held at the limit (or by Battery Defender), and Adaptive Charging's wait: not "Charging paused".
        val held = state(level = 80, status = 4, currentUa = 0, chargingState = ChargePolicy.STATE_LONG_LIFE, limitOn = true)
        assertEquals(ChargePolicy.HELD, held.policy)
        assertNull(held.warning)
        assertEquals(ChargePolicy.ADAPTIVE, state(status = 4, chargingState = ChargePolicy.STATE_ADAPTIVE).policy)
        assertNull(state(status = 4, chargingState = ChargePolicy.STATE_ADAPTIVE).warning)
        assertEquals(ChargeWarning.PAUSED, state(status = 4).warning)
    }

    @Test
    fun theRingEndsAtTheCapAndKeepsTheRestInReserve() {
        val turn = Moments.TURN
        val gap = 0.1f
        val open = ChargeArcs.of(0.5f, 1f, gap)
        assertNull(open.stop)
        assertEquals(turn / 2 - 2 * gap, open.trackSweep, 1e-5f)
        assertEquals(0f, open.reserveSweep, 0f)

        val capped = ChargeArcs.of(0.5f, 0.8f, gap)
        assertEquals(turn * 0.8f, capped.stop!!, 1e-5f)
        assertEquals(turn * 0.3f - 2 * gap, capped.trackSweep, 1e-5f)
        assertEquals(turn * 0.2f - 2 * gap, capped.reserveSweep, 1e-5f)
        assertTrue(!capped.reached)

        // At the cap the wave ends on the stop; past it (the limit turned on above 80%) the reserve starts after the wave.
        assertTrue(ChargeArcs.of(0.8f, 0.8f, gap).reached)
        assertEquals(turn * 0.1f - 2 * gap, ChargeArcs.of(0.9f, 0.8f, gap).reserveSweep, 1e-5f)
    }

    @Test
    fun peakAndChargerStandBesideThePowerNow() {
        val three = setOf(ChargeDetail.POWER, ChargeDetail.PEAK, ChargeDetail.CHARGER)
        val s = state().copy(peakWatts = 22.4f)
        assertEquals("18 W now · 22 W peak · 27 W charger", ChargeText.line(s, UsbLink.NONE, three))
        assertEquals("22 W peak", ChargeText.line(s, UsbLink.NONE, setOf(ChargeDetail.PEAK)))
        assertEquals("27 W charger", ChargeText.line(s, UsbLink.NONE, setOf(ChargeDetail.CHARGER)))
        // No peak yet, and a charger that does not tell its voltage: the power now alone, as before.
        assertEquals("18 W", ChargeText.line(state(maxVoltageUv = 0), UsbLink.NONE, three))
        assertNull(ChargeText.line(s.copy(charging = false), UsbLink.NONE, three))
    }

    @Test
    fun theLineWrapsBetweenItsFiguresOnly() {
        assertEquals("18\u00A0W\u00A0now · 4.5\u00A0A", ChargeText.wrappable("18 W now · 4.5 A"))
    }

    @Test
    fun thePeakCountsOnceSettledAndEndsWithThePlug() {
        val peak = ChargePeak(20_000)
        assertEquals(0f, peak.of(state(plugged = 0), 1_000).peakWatts, 0f)
        // Left over from before the plug-in.
        assertEquals(0f, peak.of(state(), 5_000).peakWatts, 0f)
        assertEquals(8f, peak.of(state(currentUa = 2_000_000), 21_000).peakWatts, 1e-3f)
        assertEquals(18f, peak.of(state(), 22_000).peakWatts, 1e-3f)
        assertEquals(18f, peak.of(state(currentUa = 2_000_000), 23_000).peakWatts, 1e-3f)
        // The charger's rating, with no current reading, is no peak.
        assertEquals(18f, peak.of(state(currentUa = 0), 24_000).peakWatts, 1e-3f)
        assertEquals(0f, peak.of(state(plugged = 0), 25_000).peakWatts, 0f)
        // Already plugged in when first read: counts at once.
        assertEquals(18f, ChargePeak(20_000).of(state(), 0).peakWatts, 1e-3f)
    }

    private companion object {
        /** Those on by default. */
        val ALL = ChargeDetail.entries.toSet() - ChargeDetail.PEAK - ChargeDetail.CHARGER
    }
}
