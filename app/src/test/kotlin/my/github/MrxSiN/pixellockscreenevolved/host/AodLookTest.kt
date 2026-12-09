package my.github.MrxSiN.pixellockscreenevolved.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AodLookTest {

    private val outline = AodWallpaperStyle.OUTLINE

    @Test
    fun aHealthyBatteryKeepsTheLookChosen() {
        assertEquals(AodLook(outline, 0.32f, true), AodLook.of(outline, 0.32f, true, low = false, lowBattery = AodLowBattery.HIDE))
    }

    @Test
    fun aLowBatteryDoesWhatWasChosenForIt() {
        assertEquals(AodLook(outline, 0.32f, false), AodLook.of(outline, 0.32f, false, low = true, lowBattery = AodLowBattery.KEEP))
        assertNull(AodLook.of(outline, 0.32f, false, low = true, lowBattery = AodLowBattery.HIDE).style)
        assertEquals(
            AodLook(AodWallpaperStyle.DOTS, 0.16f, true),
            AodLook.of(outline, 0.32f, true, low = true, lowBattery = AodLowBattery.LEAST_POWER),
        )
    }

    @Test
    fun noWallpaperStaysNone() {
        assertNull(AodLook.of(null, 0.25f, false, low = true, lowBattery = AodLowBattery.LEAST_POWER).style)
    }

    @Test
    fun theBatteryIsLowUnderBatterySaverOrAtAFifthUnplugged() {
        assertTrue(AodLook.batteryLow(powerSave = true, level = 0.9f, plugged = true))
        assertTrue(AodLook.batteryLow(powerSave = false, level = 0.2f, plugged = false))
        assertFalse(AodLook.batteryLow(powerSave = false, level = 0.2f, plugged = true))
        assertFalse(AodLook.batteryLow(powerSave = false, level = 0.21f, plugged = false))
    }

    @Test
    fun theDefaultBrightnessIsWhatTheDisplayKeptBefore() {
        assertEquals(0.25f, AodBrightness.level(AodBrightness.default), 0f)
        assertEquals(AodBrightness.stops, AodBrightness.levels.size)
    }

    @Test
    fun dotsAndHalftoneAreDotted() {
        assertEquals(setOf(AodWallpaperStyle.DOTS, AodWallpaperStyle.HALFTONE), AodWallpaperStyle.entries.filter { it.dotted }.toSet())
    }
}
