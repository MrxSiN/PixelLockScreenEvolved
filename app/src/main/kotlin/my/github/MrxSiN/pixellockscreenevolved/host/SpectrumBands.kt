package my.github.MrxSiN.pixellockscreenevolved.host

import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Maps the output mix's FFT to [count] logarithmic bands spanning 20 Hz to 20 kHz.
 * The first two bytes are DC and Nyquist, followed by signed real and imaginary pairs.
 */
internal class SpectrumBands(private val count: Int, captureSize: Int, samplingRateHz: Float) {
    private val firstBins = IntArray(count)
    private val endBins = IntArray(count)

    init {
        val binHz = samplingRateHz.toDouble() / captureSize
        val lastBin = minOf(captureSize / 2 - 1, (HIGH_HZ / binHz).toInt())
        val ratio = HIGH_HZ / LOW_HZ
        if (lastBin >= 1) {
            for (b in 0 until count) {
                val low = LOW_HZ * ratio.pow(b.toDouble() / count)
                if (low >= samplingRateHz / 2) break
                val high = LOW_HZ * ratio.pow((b + 1).toDouble() / count)
                val first = ceil(low / binHz).toInt().coerceAtLeast(1)
                val end = if (b == count - 1) lastBin + 1 else minOf(ceil(high / binHz).toInt(), lastBin + 1)
                if (first < end) {
                    firstBins[b] = first
                    endBins[b] = end
                } else {
                    // A band narrower than one bin uses the closest available frequency.
                    val nearest = (sqrt(low * high) / binHz).roundToInt().coerceIn(1, lastBin)
                    firstBins[b] = nearest
                    endBins[b] = nearest + 1
                }
            }
        }
    }

    /** Writes each band's peak in [fft] into [out], compressed and scaled by [gain]. */
    fun read(fft: ByteArray, gain: Float, out: FloatArray) {
        for (b in 0 until count) {
            var peakPower = 0
            for (k in firstBins[b] until minOf(endBins[b], fft.size / 2)) {
                val re = fft[2 * k].toInt()
                val im = fft[2 * k + 1].toInt()
                peakPower = max(peakPower, re * re + im * im)
            }
            val peak = sqrt(peakPower.toFloat()) / BYTE_FULL
            val tilt = 1f + TREBLE_LIFT * b / count
            out[b] = (gain * tilt * ln(1f + LOG_KNEE * peak) / LN_FULL).coerceIn(0f, 1f)
        }
    }

    private companion object {
        const val LOW_HZ = 20.0
        const val HIGH_HZ = 20_000.0
        const val BYTE_FULL = 128f
        const val LOG_KNEE = 24f
        val LN_FULL = ln(1f + LOG_KNEE)
        const val TREBLE_LIFT = 1f
    }
}
