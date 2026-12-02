package my.github.MrxSiN.pixellockscreenevolved.host

import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Turns one FFT capture of `android.media.audiofx.Visualizer` into [count] levels from 0 to 1.
 *
 * The capture holds the real parts of DC and Nyquist in its first two bytes, then a signed real and
 * imaginary byte for each of bins 1 to [bins] - 1. Bins are spread over the bands logarithmically, as
 * the ear hears pitch, so the bass is not one band of [count]; each band takes its loudest bin, on a
 * log scale, raised toward the treble, which carries less energy than it sounds. Nothing is allocated
 * per capture: [read] runs 20 times a second while music plays on the lock screen.
 */
internal class SpectrumBands(val count: Int, private val bins: Int) {

    /** Band b reads bins edges[b] until edges[b + 1]. */
    private val edges = IntArray(count + 1)

    init {
        require(count in 1 until bins) { "$count bands need more than $bins bins" }
        edges[0] = 1
        for (b in 1..count) {
            val spread = bins.toDouble().pow(b.toDouble() / count).toInt()
            edges[b] = max(edges[b - 1] + 1, spread).coerceAtMost(bins - (count - b))
        }
        edges[count] = bins
    }

    /** Writes into [out] each band's level in [fft], scaled by [gain]. */
    fun read(fft: ByteArray, gain: Float, out: FloatArray) {
        for (b in 0 until count) {
            var loudest = 0f
            for (k in edges[b] until edges[b + 1]) {
                val i = 2 * k
                if (i + 1 >= fft.size) break
                val re = fft[i].toFloat()
                val im = fft[i + 1].toFloat()
                loudest = max(loudest, sqrt(re * re + im * im) / BYTE_FULL)
            }
            val tilt = 1f + TREBLE_LIFT * b / count
            out[b] = (gain * tilt * ln(1f + LOG_KNEE * loudest) / LN_FULL).coerceIn(0f, 1f)
        }
    }

    /** The first bin of each band, and the end of the last: for tests. */
    fun edges(): List<Int> = edges.toList()

    private companion object {
        const val BYTE_FULL = 128f
        const val LOG_KNEE = 24f
        val LN_FULL = ln(1f + LOG_KNEE)
        const val TREBLE_LIFT = 1f
    }
}
