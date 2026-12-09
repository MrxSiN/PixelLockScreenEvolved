package my.github.MrxSiN.pixellockscreenevolved.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

import my.github.MrxSiN.pixellockscreenevolved.clock.ClockType

/** The Clock font page's options: unchosen, every one draws the clock as it was drawn before there was a choice. */
class ClockTypeSettingsTest {

    @Test
    fun everyStopHasAValueAndTheDefaultsDrawTheClockAsBefore() {
        val before = ClockType()
        for (step in ClockTypeSettings.steps) assertEquals(step.title, step.labels.size, step.values.size)
        assertEquals(before.weight, ClockTypeSettings.WEIGHT.values[ClockTypeSettings.WEIGHT.default])
        assertEquals(before.height, ClockTypeSettings.HEIGHT.values[ClockTypeSettings.HEIGHT.default])
        assertEquals(before.width, ClockTypeSettings.WIDTH.values[ClockTypeSettings.WIDTH.default])
        assertEquals(before.spacing, ClockTypeSettings.SPACING.values[ClockTypeSettings.SPACING.default])
        assertEquals(before.opacity, ClockTypeSettings.OPACITY.values[ClockTypeSettings.OPACITY.default])
        assertTrue(ClockTypeSettings.looks.all { it.key.startsWith(ClockTypeSettings.PREFIX) })
        // The layout report's own clock_ settings must not wake the clock's type observer.
        assertTrue(!"pixel_lock_screen_evolved_clock_adaptive".startsWith(ClockTypeSettings.PREFIX))
    }
}
