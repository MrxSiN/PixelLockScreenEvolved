package my.github.MrxSiN.pixellockscreenevolved.host

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

import my.github.MrxSiN.pixellockscreenevolved.motion.ExpressiveSpring

/**
 * What the charge plays on the lock screen, one [ms] long at a time; between them nothing is drawn. The charge is
 * told as events rather than by a ring that always stands there: most phones sit at a limit for hours, where a
 * standing gauge says nothing new.
 */
internal enum class ChargeAct(val ms: Long) {
    NONE(0),

    /** Plugged in: energy comes to the icon, and a shape blooms out from behind it and fills. */
    CONNECT(4400),

    /** Power still flows: a small swallow of the same, now and then ([ChargeShow.beatGap]) and as the screen wakes. */
    SIP(3000),

    /** Nothing flows, on purpose: the shape just shows itself, as the screen wakes. */
    GLANCE(2400),

    /** The goal is reached: the battery is full, or as full as its limit lets it be. */
    DONE(3600),

    /** Something is wrong: the shape shakes in the warning's colour. */
    WARN(2400),

    /** Unplugged: the shape drains and lets go. */
    DISCONNECT(1400),
}

/** Where everything stands at one moment of a [ChargeAct]; one is kept and written over each frame. */
internal class ChargePose {
    /** How far the energy's front and its end have come, from first seen (0) to all the way round or in (1); nothing between them, nothing drawn. */
    var head = 0f
    var tail = 0f

    /** How far the shape has come out from behind the icon, 0 hidden; past 1 as it springs. */
    var core = 0f

    /** How far the shape has morphed out of a circle; past 1 as it springs. */
    var morph = 1f

    /** The share of the charge's fill shown, and how much its surface sloshes, 0 to 1. */
    var fill = 1f
    var slosh = 0f

    /** The shape's turn, in radians. */
    var spin = 0f

    /** How much of the edge has closed as the goal is reached, 0 to 1. */
    var seal = 0f

    /** The sideways shake of a warning, -1 to 1. */
    var shake = 0f

    fun clear() {
        head = 0f; tail = 0f; core = 0f; morph = 1f; fill = 1f; slosh = 0f; spin = 0f; seal = 0f; shake = 0f
    }
}

/** The acts' timing and the shape's shapes, free of Android so both can be unit tested. */
internal object ChargeShow {

    /** Writes where [act] stands [t] ms in; with [still] (animations off) the shape only shows, full and unmoving. */
    fun pose(act: ChargeAct, t: Float, still: Boolean, out: ChargePose) {
        out.clear()
        if (act == ChargeAct.NONE || t < 0f || t >= act.ms) return
        if (still) {
            out.core = if (act == ChargeAct.DISCONNECT) 0f else 1f
            out.seal = if (act == ChargeAct.DONE) 1f else 0f
            return
        }
        out.spin = DRIFT * t / 1000f
        when (act) {
            ChargeAct.CONNECT -> {
                out.head = smooth(t / IMPACT_MS)
                out.tail = smooth((t - IMPACT_MS) / 500f)
                bloom(out, act, t, IMPACT_MS)
                out.fill = easeOut((t - IMPACT_MS - 80f) / 1500f)
                out.slosh = REST_SLOSH + (1f - REST_SLOSH) * exp(-max(0f, t - IMPACT_MS) / 900f)
                // Turns into place, so a square ends upright.
                out.spin -= 1.1f * (1f - easeOut((t - IMPACT_MS) / 1400f))
            }
            ChargeAct.SIP -> {
                out.head = smooth(t / 800f)
                out.tail = smooth((t - 420f) / 800f)
                bloom(out, act, t, 640f)
                out.slosh = REST_SLOSH + 0.4f * exp(-abs(t - 900f) / 420f)
            }
            ChargeAct.GLANCE -> {
                bloom(out, act, t, 0f)
                out.slosh = REST_SLOSH
            }
            ChargeAct.DONE -> {
                bloom(out, act, t, 0f)
                out.slosh = REST_SLOSH + 0.5f * exp(-t / 700f)
                out.seal = smooth((t - 350f) / 850f)
                // Back to a circle and out again as the edge closes, with a turn.
                if (t > SEALED_MS) out.morph = 1f - PULSE.kickAt((t - SEALED_MS) / 1000f)
                // A quarter turn, which leaves a square upright again.
                out.spin += PI.toFloat() / 2f * easeOut((t - 350f) / 1500f)
            }
            ChargeAct.WARN -> {
                bloom(out, act, t, 0f)
                out.shake = sin(t / 1000f * 2f * PI.toFloat() * 5f) * exp(-t / 380f)
                out.spin = 0f
            }
            ChargeAct.DISCONNECT -> {
                bloom(out, act, t, 0f)
                out.fill = 1f - easeIn((t - 120f) / 700f)
                out.slosh = 0.8f
                // The way it came, backwards.
                val gone = ((t - 450f) / 900f).coerceIn(0f, 1f)
                if (gone > 0f) {
                    out.head = 1f - gone
                    out.tail = max(0f, out.head - DRAIN_LENGTH)
                }
                out.spin -= 0.9f * smooth(t / act.ms)
            }
            ChargeAct.NONE -> Unit
        }
    }

    /** Brings the shape out on a spring [from] ms in, and back behind the icon by the act's end. */
    private fun bloom(out: ChargePose, act: ChargeAct, t: Float, from: Float) {
        if (t <= from) return
        val gone = smooth((t - (act.ms - LEAVE_MS)) / LEAVE_MS)
        out.core = BLOOM.valueAt((t - from) / 1000f) * (1f - gone)
        out.morph = MORPH.valueAt((t - from) / 1000f)
    }

    /** How long to rest between two sips with [watts] flowing in, in ms: shorter the more power flows. */
    fun beatGap(watts: Float): Long = (SLOW_BEAT_MS + (FAST_BEAT_MS - SLOW_BEAT_MS) * (watts / FULL_POWER_W).coerceIn(0f, 1f)).toLong()

    /**
     * The radius of [source]'s shape at [angle] radians, against the shape's own size, at most 1: a cable's burst
     * of rounded rays, USB's square with soft corners, wireless charging's flower.
     */
    fun radius(source: ChargeSource, angle: Float): Float = when (source) {
        ChargeSource.CABLE -> {
            // A ray is narrower than the dip beside it.
            val ray = (0.5f + 0.5f * cos(CABLE_RAYS * angle)).pow(1.35f)
            0.84f + 0.16f * ray
        }
        ChargeSource.USB -> {
            val c = abs(cos(angle)).pow(SQUARENESS)
            val s = abs(sin(angle)).pow(SQUARENESS)
            (c + s).pow(-1f / SQUARENESS) / SQUARE_CORNER
        }
        ChargeSource.WIRELESS -> 0.83f + 0.17f * abs(cos(PETALS / 2f * angle)).pow(0.75f)
    }

    fun smooth(t: Float): Float = t.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
    fun easeOut(t: Float): Float = 1f - (1f - t.coerceIn(0f, 1f)).pow(3)
    fun easeIn(t: Float): Float = min(1f, max(0f, t)).pow(2)

    /** Power at which the sips come their fastest, in watts. */
    const val FULL_POWER_W = 45f

    /** When the energy reaches the icon as it connects, in ms. */
    const val IMPACT_MS = 560f

    private const val SEALED_MS = 1150f
    private const val LEAVE_MS = 520f
    private const val SLOW_BEAT_MS = 14_000f
    private const val FAST_BEAT_MS = 7_000f
    private const val REST_SLOSH = 0.22f
    private const val DRAIN_LENGTH = 0.4f
    private const val DRIFT = 0.03f

    private const val CABLE_RAYS = 10
    private const val PETALS = 6
    private const val SQUARENESS = 5f
    /** How far a square of [SQUARENESS] reaches at its corners, against its sides. */
    private val SQUARE_CORNER = (2f * cos(PI.toFloat() / 4f).pow(SQUARENESS)).pow(-1f / SQUARENESS)

    /** Livelier than Material's own spatial springs: this is the moment to be seen. */
    private val BLOOM = ExpressiveSpring(dampingRatio = 0.48f, stiffness = 210f)
    /** Slower than the bloom, so the shape is seen to form. */
    private val MORPH = ExpressiveSpring(dampingRatio = 0.45f, stiffness = 90f)
    private val PULSE = ExpressiveSpring(dampingRatio = 0.35f, stiffness = 260f)
}
