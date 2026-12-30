package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.os.Process
import android.os.SystemClock

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

import my.github.MrxSiN.pixellockscreenevolved.core.AndroidLogger

/**
 * The spectrum of the media playing now, for the music visualizer ([VisualizerRing]), without the microphone: a copy
 * of what players send to the output, looped back by an audio policy of SystemUI's own (`AudioPolicy`, a SystemApi;
 * SystemUI holds MODIFY_AUDIO_ROUTING and CAPTURE_AUDIO_OUTPUT), which plays on as it did.
 *
 * `android.media.audiofx.Visualizer`, used before, is held to the microphone's permission and app op: with
 * microphone access turned off in Quick Settings it opened as if all were well and heard silence, and on this build
 * often with it on too (MEASURED, HOOK_NOTES.md).
 *
 * The framework allows this only as 16 kHz mono ([RATE_HZ]), so the spectrum ends at 8 kHz. The sound is analysed in
 * a window that is overwritten as it goes, in this process: nothing of it is kept, written or sent.
 *
 * It opens, reads and closes on a thread of its own, as registering a policy takes tens of milliseconds, one capture
 * after another. It ends by itself once nothing has [read] it for [STALE_MS].
 */
internal class PlaybackCapture(private val context: Context, bandCount: Int, @Volatile var gain: Float) : AutoCloseable {

    private val levels = FloatArray(bandCount)
    @Volatile private var lastRead = SystemClock.uptimeMillis()
    @Volatile private var running = true

    /** Whether it could not be opened, or failed as it ran. */
    @Volatile var failed = false
        private set

    /** Whether anything has been heard yet, silence included. */
    @Volatile var hearing = false
        private set

    /** Whether it has not ended, by [close], for want of a reader, or by failing. */
    val isOpen: Boolean get() = running

    init {
        THREAD.execute {
            try {
                if (running) capture()
            } catch (error: Throwable) {
                failed = true
                AndroidLogger.warn("Music visualizer could not hear what plays; the lock icon stays as it is", error)
            } finally {
                running = false
            }
        }
    }

    /** Copies the newest levels, 0 to 1, the bass first, into [out]. */
    fun read(out: FloatArray) {
        lastRead = SystemClock.uptimeMillis()
        synchronized(levels) { levels.copyInto(out) }
    }

    override fun close() {
        running = false
    }

    private fun capture() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
        val audio = context.getSystemService(AudioManager::class.java)
        val mix = Api.mix()
        val policy = Api.policy(context, mix)
        check(Api.register.invoke(audio, policy) == REGISTERED) { "The audio policy was refused" }
        try {
            val record = Api.sink.invoke(policy, mix) as? AudioRecord ?: error("The audio policy gave no recorder")
            try {
                record.startRecording()
                check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "The recorder did not start" }
                AndroidLogger.info("Music visualizer hearing what plays")
                listen(record)
            } finally {
                record.release()
            }
        } finally {
            Api.unregister.invoke(audio, policy)
            AndroidLogger.info("Music visualizer stopped listening")
        }
    }

    /** Slides a [WINDOW] over the sound by [HOP] at a time and works out the levels of each. */
    private fun listen(record: AudioRecord) {
        val hop = ShortArray(HOP)
        val window = FloatArray(WINDOW)
        val spectrum = Spectrum(WINDOW)
        val bands = SpectrumBands(levels.size, WINDOW, RATE_HZ.toFloat())
        val next = FloatArray(levels.size)
        while (running && SystemClock.uptimeMillis() - lastRead < STALE_MS) {
            var filled = 0
            while (filled < HOP) {
                val read = record.read(hop, filled, HOP - filled)
                check(read > 0) { "The recorder stopped with $read" }
                filled += read
            }
            window.copyInto(window, 0, HOP, WINDOW)
            for (i in 0 until HOP) window[WINDOW - HOP + i] = hop[i] / FULL_SCALE
            bands.read(spectrum.of(window), gain, next)
            synchronized(levels) { next.copyInto(levels) }
            hearing = true
        }
    }

    /** The framework's audio policy members, all SystemApi; HOOK_NOTES.md records them. */
    private object Api {
        private const val PACKAGE = "android.media.audiopolicy"
        private val rule = Class.forName("$PACKAGE.AudioMixingRule")
        private val ruleBuilder = Class.forName("$PACKAGE.AudioMixingRule\$Builder")
        private val mix = Class.forName("$PACKAGE.AudioMix")
        private val mixBuilder = Class.forName("$PACKAGE.AudioMix\$Builder")
        private val policy = Class.forName("$PACKAGE.AudioPolicy")
        private val policyBuilder = Class.forName("$PACKAGE.AudioPolicy\$Builder")
        val register = AudioManager::class.java.getMethod("registerAudioPolicy", policy)
        val unregister = AudioManager::class.java.getMethod("unregisterAudioPolicy", policy)
        val sink = policy.getMethod("createAudioRecordSink", mix)

        /** What media players play, looped back while it is still rendered. */
        fun mix(): Any {
            val int = Int::class.javaPrimitiveType
            val usage = rule.getField("RULE_MATCH_ATTRIBUTE_USAGE").getInt(null)
            val rules = ruleBuilder.getConstructor().newInstance()
            for (played in USAGES) {
                ruleBuilder.getMethod("addRule", AudioAttributes::class.java, int)
                    .invoke(rules, AudioAttributes.Builder().setUsage(played).build(), usage)
            }
            ruleBuilder.getMethod("allowPrivilegedPlaybackCapture", Boolean::class.javaPrimitiveType).invoke(rules, true)
            val builder = mixBuilder.getConstructor(rule).newInstance(ruleBuilder.getMethod("build").invoke(rules))
            val format = AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE_HZ)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO).build()
            mixBuilder.getMethod("setFormat", AudioFormat::class.java).invoke(builder, format)
            mixBuilder.getMethod("setRouteFlags", int).invoke(builder, mix.getField("ROUTE_FLAG_LOOP_BACK_RENDER").getInt(null))
            return mixBuilder.getMethod("build").invoke(builder)!!
        }

        fun policy(context: Context, of: Any): Any {
            val builder = policyBuilder.getConstructor(Context::class.java).newInstance(context)
            policyBuilder.getMethod("addMix", mix).invoke(builder, of)
            return policyBuilder.getMethod("build").invoke(builder)!!
        }
    }

    private companion object {
        /** `AudioManager.SUCCESS`, a SystemApi constant. */
        const val REGISTERED = 0

        /** The most the framework hands a privileged capture: `AudioMix`'s PRIVILEDGED_CAPTURE_MAX_SAMPLE_RATE. */
        const val RATE_HZ = 16_000

        /** 64 ms, for bins 16 Hz wide that tell a kick from a bass line, moved on 16 ms at a time, about a frame. */
        const val WINDOW = 1024
        const val HOP = 256
        const val FULL_SCALE = 32_768f
        const val STALE_MS = 1_000L

        /** A player that never says what it plays counts as media, as the system counts it. */
        val USAGES = intArrayOf(AudioAttributes.USAGE_MEDIA, AudioAttributes.USAGE_UNKNOWN, AudioAttributes.USAGE_GAME)

        /** One thread, gone soon after the last capture, so a hot reload leaves none holding the old code. */
        val THREAD = ThreadPoolExecutor(0, 1, 5, TimeUnit.SECONDS, LinkedBlockingQueue()) { Thread(it, "PixelLockScreenEvolved-music").apply { isDaemon = true } }
    }
}

/**
 * The Fourier transform of [size] samples, a power of two, under a Hann window, written as [SpectrumBands] reads it:
 * DC and Nyquist, then a real and imaginary pair per bin, a full-scale tone standing [FULL_TONE] tall.
 */
internal class Spectrum(private val size: Int) {
    private val hann = FloatArray(size) { (0.5 - 0.5 * cos(2 * PI * it / size)).toFloat() * 4f * FULL_TONE / size }
    private val cosines = FloatArray(size / 2) { cos(2 * PI * it / size).toFloat() }
    private val sines = FloatArray(size / 2) { sin(2 * PI * it / size).toFloat() }
    private val bits = Integer.numberOfTrailingZeros(size)
    private val re = FloatArray(size)
    private val im = FloatArray(size)
    private val out = FloatArray(size)

    init {
        require(size > 1 && Integer.bitCount(size) == 1) { "$size is not a power of two" }
    }

    /** The spectrum of [samples], -1 to 1 each; the same array every call. */
    fun of(samples: FloatArray): FloatArray {
        for (i in 0 until size) {
            re[Integer.reverse(i) ushr (Int.SIZE_BITS - bits)] = samples[i] * hann[i]
        }
        im.fill(0f)
        var half = 1
        while (half < size) {
            val turn = size / (2 * half)
            // Not `until ... step`, which makes two objects a pass.
            var start = 0
            while (start < size) {
                for (k in 0 until half) {
                    val c = cosines[k * turn]
                    val s = sines[k * turn]
                    val a = start + k
                    val b = a + half
                    val x = re[b] * c + im[b] * s
                    val y = im[b] * c - re[b] * s
                    re[b] = re[a] - x
                    im[b] = im[a] - y
                    re[a] += x
                    im[a] += y
                }
                start += 2 * half
            }
            half *= 2
        }
        out[0] = re[0]
        out[1] = re[size / 2]
        for (k in 1 until size / 2) {
            out[2 * k] = re[k]
            out[2 * k + 1] = im[k]
        }
        return out
    }

    companion object {
        const val FULL_TONE = 128f
    }
}
