package my.github.MrxSiN.pixellockscreenevolved.host

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgePulseTest {

    private fun pulse(
        ongoing: Boolean = false,
        importance: Int = 3,
        allowed: Boolean = true,
        alertsOnce: Boolean = false,
        seenBefore: Boolean = false,
        groupQuiet: Boolean = false,
        sinceLast: Long = 10_000L,
    ) = EdgePulse.shouldPulse(ongoing, importance, allowed, alertsOnce, seenBefore, groupQuiet, sinceLast)

    @Test fun `a new alerting notification pulses`() = assertTrue(pulse())

    @Test fun `a new message under the same key pulses again`() = assertTrue(pulse(seenBefore = true))

    @Test fun `quiet posts do not pulse`() {
        assertFalse(pulse(ongoing = true))
        assertFalse(pulse(importance = 2))
        assertFalse(pulse(allowed = false))
        assertFalse(pulse(alertsOnce = true, seenBefore = true))
        assertFalse(pulse(groupQuiet = true))
        assertFalse(pulse(sinceLast = EdgePulse.GAP_MS - 1))
    }
}
