package my.github.MrxSiN.pixellockscreenevolved.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AodClockMotionTest {

    @Test
    fun awakeTheSubjectStandsInFrontAndTheTimeIsInPlace() {
        assertEquals(1f, AodClockMotion.subjectInFront(0f, waking = true), 0f)
        assertEquals(0f, AodClockMotion.towardAodPosition(0f), 0f)
        assertEquals(24f, AodClockMotion.placement(24f, 80f, 0f), 0f)
    }

    @Test
    fun dozingTheTimeIsOutInFrontAndAtSystemUisPosition() {
        assertEquals(0f, AodClockMotion.subjectInFront(1f, waking = false), 0f)
        assertEquals(1f, AodClockMotion.towardAodPosition(1f), 0f)
        assertEquals(80f, AodClockMotion.placement(24f, 80f, 1f), 0f)
    }

    @Test
    fun goingToSleepTheTimeComesOutEarlyAndWakingItGoesBehindEarly() {
        val by = AodClockMotion.TRADE_BY
        assertEquals("going to sleep, out by the first share", 0f, AodClockMotion.subjectInFront(by, waking = false), 0f)
        assertEquals("waking, back in front by the first share of the wake", 1f, AodClockMotion.subjectInFront(1f - by, waking = true), 0f)
        assertEquals(0.5f, AodClockMotion.subjectInFront(by / 2, waking = false), 1e-6f)
        assertEquals(0f, AodClockMotion.subjectInFront(1f, waking = true), 0f)
        assertEquals(1f, AodClockMotion.subjectInFront(0f, waking = false), 0f)
    }

    @Test
    fun aClockTallerThanTheAodPlaceStaysBetweenTheTopAndTheFloor() {
        assertEquals("fits where it is", 300f, AodClockMotion.heldBetween(300f, 400f, 166f, 2074f), 0f)
        assertEquals("lifted above the floor", 274f, AodClockMotion.heldBetween(568f, 1800f, 166f, 2074f), 0f)
        assertEquals("never above the top", 166f, AodClockMotion.heldBetween(100f, 2000f, 166f, 2074f), 0f)
    }

    /**
     * A wake after a long idle on a Pixel 8 Pro: a face 2002 px tall, SystemUI's burn-in scale easing from 0.942 to 0.9
     * and its always-on place 402 px further down than the face can stand. Held part way, not at its end, the
     * glide sank 25 px and then snapped 31 px up in four frames.
     */
    @Test
    fun wakingFromAShiftedAodPlaceGlidesUpWithoutSinkingOrSnapping() {
        // Doze to the scale SystemUI drew the clock at, as logged through the wake.
        val scales = listOf(
            1f to 0.9423f, 0.9f to 0.9420f, 0.8f to 0.9412f, 0.7f to 0.9396f, 0.6f to 0.9370f, 0.55f to 0.9351f, 0.468f to 0.9308f,
            0.384f to 0.9245f, 0.318f to 0.9175f, 0.25f to 0.9100f, 0.184f to 0.9047f, 0.1f to 0.9011f, 0f to 0.9f,
        )
        val tops = scales.map { (doze, scale) ->
            AodClockMotion.placement(166f, AodClockMotion.heldBetween(590f, 2002f * scale, 166f, 2074f), doze)
        }
        assertEquals(187.5f, tops.first(), 1f)
        assertEquals(166f, tops.last(), 0f)
        tops.zipWithNext { before, after ->
            assertTrue("sank from $before to $after", after <= before + 1f)
            assertTrue("snapped from $before to $after", before - after < 6f)
        }
    }
}
