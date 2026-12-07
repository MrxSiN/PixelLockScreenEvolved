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
    fun gainScalesAndClamps() {
        val fft = ByteArray(size).also { it[2] = 8 }
        val quiet = FloatArray(32).also { bands.read(fft, 0.5f, it) }[0]
        val loud = FloatArray(32).also { bands.read(fft, 1f, it) }[0]
        assertEquals(loud / 2, quiet, 1e-6f)
        assertEquals(1f, FloatArray(32).also { bands.read(fft, 100f, it) }[0], 0f)
    }
}
