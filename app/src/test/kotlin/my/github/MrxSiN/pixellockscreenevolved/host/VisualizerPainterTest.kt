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
    fun peaksHoldThenFallNoLowerThanTheirLevel() {
        val envelope = VisualizerLevels { false }
        val snappiest = 0
        envelope.targets[0] = 1f
        envelope.step(dt = 16f, smoothing = snappiest, duck = 0f)
        assertEquals(1f, envelope.peaks[0], 0f)

        envelope.targets[0] = 0.2f
        assertTrue(envelope.step(dt = 100f, smoothing = snappiest, duck = 0f))
        assertEquals(1f, envelope.peaks[0], 0f)

        var last = 1f
        var fell = 0f
        var frames = 0
        while (envelope.step(dt = 16f, smoothing = snappiest, duck = 0f)) {
            assertTrue(envelope.peaks[0] >= envelope.levels[0])
            // Gravity: each frame's fall is at least the one before, until it lands on the level.
            val drop = last - envelope.peaks[0]
            if (envelope.peaks[0] > envelope.levels[0]) assertTrue(drop >= fell)
            fell = drop
            last = envelope.peaks[0]
            assertTrue("never lands", ++frames < 200)
        }
        assertEquals(envelope.levels[0], envelope.peaks[0], 0f)
    }

    @Test
    fun withAnimationsOffPeaksSitOnTheirLevelsAndNothingTurns() {
        val envelope = VisualizerLevels { true }
        for (target in listOf(1f, 0.3f)) {
            envelope.targets[0] = target
            envelope.step(dt = 16f, smoothing = 4, duck = 0f)
            assertEquals(target, envelope.peaks[0], 0f)
        }
        assertEquals(0f, envelope.drift, 0f)
    }

    @Test
    fun analyserSegmentsStayInBoundsAndTheFloorOneIsAlwaysLit() {
        for (length in listOf(1f, 20f, 100f, 10_000f)) assertTrue(VisualizerPainter.segmentCount(length, 9f) in 3..16)
        assertTrue(VisualizerPainter.segmentCount(100f, 20f) < VisualizerPainter.segmentCount(100f, 9f))
        assertEquals(1, VisualizerPainter.litSegments(0f, 10))
        assertEquals(5, VisualizerPainter.litSegments(0.5f, 10))
        assertEquals(10, VisualizerPainter.litSegments(1.9f, 10))
    }

    @Test
    fun cookieScallopsRunFromValleyToCrown() {
        assertEquals(1f, VisualizerPainter.softLobe(0f), 1e-6f)
        assertEquals(0f, VisualizerPainter.softLobe(Math.PI.toFloat()), 1e-3f)
        for (i in 0..64) assertTrue(VisualizerPainter.softLobe(i / 10f) in 0f..1f)
    }

    @Test
    fun everyStoredStyleRoundTripsAndAnUnknownOneIsBars() {
        for (style in VisualizerStyle.entries) assertEquals(style, VisualizerStyle.of(style.value))
        assertEquals(listOf(0, 1, 2, 3), VisualizerStyle.entries.map { it.value })
        assertEquals(VisualizerStyle.BARS, VisualizerStyle.of(99))
        assertEquals(VisualizerStyle.BARS, VisualizerStyle.of(-1))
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
