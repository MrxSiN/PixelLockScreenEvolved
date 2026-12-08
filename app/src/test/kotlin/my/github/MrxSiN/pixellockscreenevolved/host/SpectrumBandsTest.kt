package my.github.MrxSiN.pixellockscreenevolved.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpectrumBandsTest {

    private val size = 1024
    private val sampleRate = 48_000f
    private val bands = SpectrumBands(count = 32, captureSize = size, samplingRateHz = sampleRate)

    @Test
    fun silenceAndDcOrNyquistDoNotMoveTheSpectrum() {
        val fft = ByteArray(size)
        val out = FloatArray(32)
        bands.read(fft, gain = 1f, out = out)
        assertTrue(out.all { it == 0f })

        fft[0] = 127
        fft[1] = 127
        bands.read(fft, gain = 1f, out = out)
        assertTrue(out.all { it == 0f })
    }

    @Test
    fun kickAndUpperTrebleAreMappedAndBinsAboveTwentyKilohertzAreIgnored() {
        val out = FloatArray(32)
        val fft = ByteArray(size)
        fft[2] = 8 // The first bin is shared by bands narrower than the FFT resolution.
        fft[4] = 50 // 93.75 Hz.
        bands.read(fft, gain = 1f, out = out)
        assertTrue(out.first() > 0f)
        assertTrue(out.withIndex().maxBy { it.value }.index < 8)
        assertTrue(out.drop(8).all { it == 0f })

        fft.fill(0)
        fft[2 * 426] = 60 // Just below 20 kHz.
        bands.read(fft, gain = 1f, out = out)
        assertTrue(out.dropLast(1).all { it == 0f })
        assertTrue(out.last() > 0f)

        fft.fill(0)
        fft[2 * 427] = 127 // Above 20 kHz.
        bands.read(fft, gain = 1f, out = out)
        assertTrue(out.all { it == 0f })
    }

    @Test
    fun theSameFrequencyMapsToTheSameBandAtDifferentSamplingRates() {
        fun bandAt(sampleRate: Float): Int {
            val fft = ByteArray(size)
            val bin = (1000f * size / sampleRate).toInt()
            fft[2 * bin + 1] = -64
            val out = FloatArray(32)
            SpectrumBands(out.size, size, sampleRate).read(fft, gain = 1f, out = out)
            return out.indices.single { out[it] > 0f }
        }
        assertEquals(bandAt(44_100f), bandAt(sampleRate))
    }

    @Test
    fun gainChangesTheResponseAndTheNoiseFloorStaysStill() {
        val fft = ByteArray(size)
        val out = FloatArray(32)
        fun firstLevel(bin: Byte, gain: Float): Float {
            fft[2] = bin
            SpectrumBands(out.size, size, sampleRate).read(fft, gain, out)
            return out[0]
        }

        assertEquals(0f, firstLevel(1, 2f), 0f)
        assertTrue(firstLevel(8, 1f) > firstLevel(8, 0.5f))
        assertEquals(1f, firstLevel(127, 100f), 0f)
    }

    @Test
    fun kicksStandOutAtLowAndHighLevelsWithoutPinningTheBars() {
        for ((background, kick) in listOf(5 to 12, 36 to 96)) {
            val spectrum = SpectrumBands(count = 32, captureSize = size, samplingRateHz = sampleRate)
            val fft = ByteArray(size)
            val out = FloatArray(32)
            fft[4] = background.toByte()
            repeat(80) { spectrum.read(fft, gain = 1.1f, out = out) }
            val resting = out.max()

            fft[4] = kick.toByte()
            spectrum.read(fft, gain = 1.1f, out = out)
            val hit = out.max()
            assertTrue("kick $kick over $background only rose from $resting to $hit", hit - resting > 0.4f)

            spectrum.read(fft, gain = 1.1f, out = out)
            assertTrue("a held $kick should lose its onset accent on the next capture", hit - out.max() >= 0.1f)
            repeat(80) { spectrum.read(fft, gain = 1.1f, out = out) }
            assertTrue(out.max() < hit)
            fft.fill(0)
            spectrum.read(fft, gain = 1.1f, out = out)
            assertTrue(out.all { it == 0f })
        }
    }
}
