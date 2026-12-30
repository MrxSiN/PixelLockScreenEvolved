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
    fun onlyAnotherCarouselsPromptChangeIsAnEcho() {
        assertTrue(LargePlayerLayout.isEcho(another = true, since = 800))
        assertFalse(LargePlayerLayout.isEcho(another = false, since = 100))
        assertFalse(LargePlayerLayout.isEcho(another = true, since = LargePlayerLayout.ECHO_MS))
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
    fun aCutCardGrowsWithItsRoomUpToWhatItIsToHave() {
        // Pushed down: cut at once. Left alone where it has more room than it takes.
        assertEquals(300f, LargePlayerLayout.held(shown = 450f, room = 300f, most = 450f, growing = false))
        assertEquals(400f, LargePlayerLayout.held(shown = 400f, room = 450f, most = 450f, growing = false))
        // Sliding up again it takes all its room as it goes, and no more than it is to have once that is known.
        assertEquals(320f, LargePlayerLayout.held(shown = 300f, room = 320f, most = 450f, growing = true))
        assertEquals(450f, LargePlayerLayout.held(shown = 440f, room = 470f, most = 450f, growing = true))
        assertEquals(470f, LargePlayerLayout.held(shown = 440f, room = 470f, most = Float.NaN, growing = true))
        assertEquals(LargePlayerLayout.LEAST_ROOM, LargePlayerLayout.held(shown = 300f, room = 100f, most = 450f, growing = false))
    }

    @Test
    fun aDraggedCardTurnsSmallOnlyAtTheSmallOnesHeight() {
        assertFalse(LargePlayerLayout.draggedSmall(was = false, height = 177f, small = 176f))
        assertTrue(LargePlayerLayout.draggedSmall(was = false, height = 176f, small = 176f))
        assertTrue(LargePlayerLayout.draggedSmall(was = true, height = 178f, small = 176f))
        assertFalse(LargePlayerLayout.draggedSmall(was = true, height = 181f, small = 176f))
    }

    @Test
    fun theControlsAreGoneByTheSmallHeightAndWholeWithTheLeastRoom() {
        assertEquals(0f, LargePlayerLayout.controlsAlpha(176f, 176f))
        assertEquals(1f, LargePlayerLayout.controlsAlpha(LargePlayerLayout.LEAST_ROOM, 176f))
        assertEquals(1f, LargePlayerLayout.controlsAlpha(Float.NaN, 176f))
    }

    @Test
    fun theFirstRoomIsConfirmedOnlyOnceTheCardStandsStill() {
        val room = LargePlayerLayout.Room()
        room.read(350f)
        room.read(440f)
        assertFalse(room.confirmed)
        room.read(440f)
        assertTrue(room.confirmed)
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

    @Test
    fun twoCardsLetGoOfTheirEdgesAlikeAndRestWhole() {
        assertEquals(0f, LargePlayerLayout.apart(1f), 0f)
        assertEquals(0f, LargePlayerLayout.apart(0f), 0f)
        assertEquals(1f, LargePlayerLayout.apart(0.5f), 0f)
        assertEquals(LargePlayerLayout.apart(0.05f), LargePlayerLayout.apart(0.95f), 1e-5f)
    }

    @Test
    fun whatIsOnACardIsWholeAtRestAndGoneOnceAPageAway() {
        assertEquals(1f, LargePlayerLayout.contentAlpha(0f), 0f)
        assertEquals(LargePlayerLayout.contentAlpha(0.3f), LargePlayerLayout.contentAlpha(-0.3f), 0f)
        assertEquals(0f, LargePlayerLayout.contentAlpha(0.6f), 0f)
    }

    @Test
    fun aFlickResizesByItsWayAndASlowDragByHowFarItCame() {
        assertTrue(LargePlayerLayout.endsSmall(was = false, moved = -10f, speed = -900f))
        assertFalse(LargePlayerLayout.endsSmall(was = true, moved = 10f, speed = 900f))
        assertFalse(LargePlayerLayout.endsSmall(was = false, moved = -80f, speed = 900f))
        assertTrue(LargePlayerLayout.endsSmall(was = false, moved = -80f, speed = 0f))
        assertFalse(LargePlayerLayout.endsSmall(was = false, moved = -20f, speed = 0f))
        assertTrue(LargePlayerLayout.endsSmall(was = true, moved = 20f, speed = 0f))
        assertFalse(LargePlayerLayout.endsSmall(was = true, moved = 80f, speed = 0f))
    }

    @Test
    fun theOldControlsAreGoneBeforeTheNewAreHalfThereAndBothAreWholeAtRest() {
        for (incoming in listOf(true, false)) assertEquals(1f, LargePlayerLayout.handover(incoming, Float.NaN), 0f)
        for (step in 0..100) {
            val age = step / 100f
            assertTrue(LargePlayerLayout.handover(true, age) + LargePlayerLayout.handover(false, age) <= 1f)
        }
        assertEquals(1f, LargePlayerLayout.handover(true, LargePlayerLayout.HANDOVER), 0f)
        assertEquals(0f, LargePlayerLayout.sliver(large = true, age = Float.NaN), 0f)
        assertEquals(1f, LargePlayerLayout.sliver(large = false, age = Float.NaN), 0f)
        assertEquals(1f, LargePlayerLayout.sliver(large = true, age = 0f), 0f)
    }
}
