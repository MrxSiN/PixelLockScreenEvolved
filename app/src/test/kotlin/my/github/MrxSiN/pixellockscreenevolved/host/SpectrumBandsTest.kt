package my.github.MrxSiN.pixellockscreenevolved.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpectrumBandsTest {

    private val bands = SpectrumBands(count = 32, bins = 64)

    @Test
    fun bandsCoverEveryBinOnceInOrder() {
        val edges = bands.edges()
        assertEquals(1, edges.first())
        assertEquals(64, edges.last())
        edges.zipWithNext().forEach { (a, b) -> assertTrue("$a then $b", b > a) }
    }

    @Test
    fun silenceIsZeroAndOneLoudBinLightsOnlyItsBand() {
        val fft = ByteArray(128)
        val out = FloatArray(32)
        bands.read(fft, gain = 1f, out = out)
        assertTrue(out.all { it == 0f })

        // Bin 40, full scale: one band, high up, lit; every other band dark.
        fft[80] = 127
        bands.read(fft, gain = 1f, out = out)
        val lit = out.indices.filter { out[it] > 0f }
        assertEquals(1, lit.size)
        assertTrue(lit.single() > 16)
        assertEquals(1f, out[lit.single()], 0f)
    }

    @Test
    fun gainScalesAndClamps() {
        val fft = ByteArray(128).also { it[2] = 8 }
        val quiet = FloatArray(32).also { bands.read(fft, 0.5f, it) }[0]
        val loud = FloatArray(32).also { bands.read(fft, 1f, it) }[0]
        assertEquals(loud / 2, quiet, 1e-6f)
        assertEquals(1f, FloatArray(32).also { bands.read(fft, 100f, it) }[0], 0f)
    }
}
