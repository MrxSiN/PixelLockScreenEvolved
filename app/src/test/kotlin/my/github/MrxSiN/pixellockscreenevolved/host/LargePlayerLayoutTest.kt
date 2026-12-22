package my.github.MrxSiN.pixellockscreenevolved.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LargePlayerLayoutTest {

    @Test
    fun theCardNeedsMoreRoomToGrowAgainThanToStayLarge() {
        val between = LargePlayerLayout.LEAST_ROOM + LargePlayerLayout.HYSTERESIS / 2

        assertTrue(LargePlayerLayout.largeFits(was = true, room = between))
        assertFalse(LargePlayerLayout.largeFits(was = false, room = between))
        assertFalse(LargePlayerLayout.largeFits(was = true, room = LargePlayerLayout.LEAST_ROOM - 1))
        assertTrue(LargePlayerLayout.largeFits(was = false, room = Float.NaN))
    }

    @Test
    fun aNewRoomIsBelievedOnlyOnceReadTwiceRunning() {
        val room = LargePlayerLayout.Room()
        assertTrue(room.read(300f))
        assertEquals(300f, room.believed)

        // Caught mid-animation: nothing changes until it stands still.
        assertTrue(room.read(260f))
        assertTrue(room.read(280f))
        assertEquals(300f, room.believed)
        assertFalse(room.read(280.4f))
        assertEquals(280.4f, room.believed)
        // Under a dp is left alone.
        assertFalse(room.read(281f))
        assertEquals(280.4f, room.believed)
    }

    @Test
    fun theControlsShrinkWithTheRoomAndNeverBelowTheSmallest() {
        val tiers = LargePlayerLayout.TIERS

        assertEquals(tiers.first(), LargePlayerLayout.tier(400f, seekShown = true))
        assertEquals(tiers[1], LargePlayerLayout.tier(130f, seekShown = true))
        assertEquals(tiers[2], LargePlayerLayout.tier(110f, seekShown = true))
        assertEquals(tiers.last(), LargePlayerLayout.tier(10f, seekShown = true))
        assertEquals(tiers.first(), LargePlayerLayout.tier(72f, seekShown = false))
        assertTrue(tiers.all { it.play >= 48f && it.skip >= 48f && it.seek >= 48f })
    }

    @Test
    fun theButtonsStayApartAndInsideTheRowWithPlayInTheMiddle() {
        for (tier in LargePlayerLayout.TIERS) for (width in listOf(280f, 340f, 384f, 450f)) for (extras in 0..5) {
            for (transport in listOf(true, false)) {
                val row = LargePlayerLayout.row(width, tier, transport, extras)
                val slots = (listOfNotNull(row.previous, row.play, row.next) + row.extras).sortedBy { it.left }
                val at = "$width, $extras extras, transport $transport, $tier"
                assertTrue(at, slots.all { it.left >= -0.01f && it.left + it.width <= width + 0.01f })
                assertTrue(at, slots.zipWithNext().all { (a, b) -> a.left + a.width <= b.left + 0.01f })
                row.play?.let { assertEquals(at, width / 2, it.left + it.width / 2, 0.01f) }
                assertEquals(at, extras, row.extras.size)
            }
        }
    }

    @Test
    fun everyButtonKeepsItsTouchTargetOnAnOrdinaryPhone() {
        // A 412 dp wide screen, its card's margins and the controls' own taken off.
        val row = LargePlayerLayout.row(348f, LargePlayerLayout.TIERS.first(), transport = true, extras = 3)
        assertTrue((row.extras + listOf(row.previous!!, row.play!!, row.next!!)).all { it.width >= 48f })
    }
}
