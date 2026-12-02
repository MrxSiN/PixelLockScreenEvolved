package my.github.MrxSiN.pixellockscreenevolved.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AodBurnInTest {

    @Test
    fun movesEveryMinuteWithinBounds() {
        val day = 24 * 60L
        for (minute in 0 until day) {
            val turn = AodBurnIn.turn(minute)
            assertTrue(kotlin.math.abs(turn) <= AodBurnIn.MAX_TURN)
            assertTrue(kotlin.math.abs(AodBurnIn.grow(minute)) <= 1f)
            assertTrue(kotlin.math.abs(AodBurnIn.slide(minute)) <= AodBurnIn.MAX_SLIDE_DP)
            assertNotEquals("minute $minute holds still", turn, AodBurnIn.turn(minute + 1))
        }
    }

    @Test
    fun spreadsBothWays() {
        val turns = (0 until 12L).map(AodBurnIn::turn)
        assertTrue(turns.any { it > 2f } && turns.any { it < -2f })
        assertEquals(0f, turns.sum(), 1e-4f)
    }

    @Test
    fun waitsForTheNextWholeMinute() {
        assertEquals(60_000L, AodBurnIn.untilNextMinute(120_000L))
        assertEquals(1L, AodBurnIn.untilNextMinute(119_999L))
    }
}
