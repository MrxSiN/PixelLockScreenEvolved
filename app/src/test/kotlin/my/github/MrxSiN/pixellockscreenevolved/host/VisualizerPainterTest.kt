package my.github.MrxSiN.pixellockscreenevolved.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VisualizerPainterTest {

    @Test
    fun ringBarsAreEvenSoTheHalvesMirrorAndStayInBounds() {
        for (pitch in listOf(2f, 5f, 9f, 13f, 40f, 400f)) {
            val n = VisualizerPainter.barCount(1000f, pitch)
            assertEquals("pitch $pitch", 0, n % 2)
            assertTrue("pitch $pitch gave $n", n in 16..160)
        }
        // Wider spacing, fewer bars.
        assertTrue(VisualizerPainter.barCount(1000f, 13f) < VisualizerPainter.barCount(1000f, 9f))
    }

    @Test
    fun sampleReadsBetweenTheNearestBandsAndClampsTheEnds() {
        val levels = floatArrayOf(0f, 1f, 0.5f)
        assertEquals(0f, VisualizerPainter.sample(levels, 0f), 0f)
        assertEquals(0.5f, VisualizerPainter.sample(levels, 0.25f), 1e-6f)
        assertEquals(1f, VisualizerPainter.sample(levels, 0.5f), 1e-6f)
        assertEquals(0.5f, VisualizerPainter.sample(levels, 1f), 0f)
        assertEquals(0.5f, VisualizerPainter.sample(levels, 7f), 0f)
        assertEquals(0f, VisualizerPainter.sample(levels, -1f), 0f)
    }

    @Test
    fun balancedSmoothingShowsAHitOnTheNextFrameAndClearsBetweenHits() {
        val envelope = VisualizerLevels { false }
        val balanced = VisualizerStep.STOPS / 2
        envelope.targets[0] = 1f
        envelope.step(dt = 8f, smoothing = balanced, duck = 0f)
        assertEquals(1f, envelope.levels[0], 0f)

        envelope.targets[0] = 0f
        envelope.step(dt = 90f, smoothing = balanced, duck = 0f)
        assertTrue(envelope.levels[0] < 0.2f)
    }

    @Test
    fun successBringsTheFullIconBackButLeavesTheMusicForItsBurst() {
        val steps = UnlockSteps()
        steps.hear(UnlockStep.SUCCEEDED, now = 1_000L)
        assertEquals(1f, steps.duck(1_000L), 0f)
        assertEquals(0f, steps.quiet(1_000L), 0f)
        assertTrue(steps.active(1_500L))
        assertTrue(!steps.active(1_000L + VisualizerPainter.SUCCESS_MS))

        steps.hear(UnlockStep.FAILED, now = 3_000L)
        assertEquals(1f, steps.quiet(3_000L), 0f)
    }
}
