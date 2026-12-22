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
        assertEquals(tiers[1], LargePlayerLayout.tier(150f, seekShown = true))
        assertEquals(tiers[2], LargePlayerLayout.tier(130f, seekShown = true))
        assertEquals(tiers[3], LargePlayerLayout.tier(110f, seekShown = true))
        assertEquals(tiers.last(), LargePlayerLayout.tier(10f, seekShown = true))
        assertEquals(tiers.first(), LargePlayerLayout.tier(96f, seekShown = false))
        assertTrue(tiers.all { it.play >= 48f && it.skip >= 48f && it.seek >= 48f })
        // The smallest still fits a card with the least room a large one is given.
        assertTrue(tiers.last().height(seekShown = true) <= 96f)
    }

    @Test
    fun theButtonsStayApartAndInsideTheRowWithPlayInTheMiddle() {
        for (tier in LargePlayerLayout.TIERS) for (width in listOf(280f, 348f, 384f, 450f)) for (extras in 0..5) {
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
    fun previousAndNextStandWellApartFromPlayOnAPhone() {
        for (tier in LargePlayerLayout.TIERS) for (width in listOf(348f, 384f)) {
            val row = LargePlayerLayout.row(width, tier, transport = true, extras = 0)
            val previous = row.previous!!
            val play = row.play!!
            val next = row.next!!
            val at = "$width, $tier"
            assertTrue(at, play.left - previous.left - previous.width >= LargePlayerLayout.LEAST_DEAD - 0.01f)
            assertTrue(at, next.left - play.left - play.width >= LargePlayerLayout.LEAST_DEAD - 0.01f)
            assertTrue(at, listOf(previous, play, next).all { it.width >= 48f })
        }
        val largest = LargePlayerLayout.row(384f, LargePlayerLayout.TIERS.first(), transport = true, extras = 0)
        assertEquals(88f, largest.previous!!.width, 0.01f)
        assertTrue(largest.play!!.width >= 120f)
    }

    @Test
    fun theAdditionalActionsStandByTheTitleOnlyWhereThereIsAPlaceForThem() {
        assertTrue(LargePlayerLayout.extrasByTitle(transport = true, playSlot = true))
        assertFalse(LargePlayerLayout.extrasByTitle(transport = true, playSlot = false))
        assertFalse(LargePlayerLayout.extrasByTitle(transport = false, playSlot = true))
        assertEquals(0f, LargePlayerLayout.titleWidth(0))
        assertEquals(48f, LargePlayerLayout.titleWidth(1))
        assertEquals(100f, LargePlayerLayout.titleWidth(2))
    }

    @Test
    fun thePlayButtonMorphsBetweenAPillAndACookie() {
        val right = 0f
        val down = (Math.PI / 2).toFloat()
        fun radius(angle: Float, at: Float) = PlayerShapes.morph(angle, 144f, 80f, 48f, PlayerShapes.DEPTH, 0f, at)

        assertEquals(72f, radius(right, 0f), 0.01f)
        assertEquals(40f, radius(down, 0f), 0.01f)
        // The cookie: its crowns at the radius, its valleys a scallop's depth in.
        assertEquals(48f, radius(right, 1f), 0.01f)
        val valley = (Math.PI / PlayerShapes.LOBES).toFloat()
        assertEquals(48f * (1 - PlayerShapes.DEPTH), radius(valley, 1f), 0.05f)
        for (i in 0..360) assertTrue(radius(Math.toRadians(i.toDouble()).toFloat(), 1f) <= 48.01f)
    }
}
