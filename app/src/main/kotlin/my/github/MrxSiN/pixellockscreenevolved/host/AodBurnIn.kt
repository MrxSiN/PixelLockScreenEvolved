package my.github.MrxSiN.pixellockscreenevolved.host

/**
 * Burn-in protection for what the lock icon draws on the always-on display, on top of SystemUI's own: SystemUI
 * moves the icon a few pixels from time to time and the drawing, the icon's child, moves with it. Beyond that, the
 * drawing turns a little and grows or shrinks a little once a minute, by a fixed walk, so no thin line or bar lights
 * the same pixels for long; rows, which would show a turn as a tilt, slide sideways instead. It is drawn dimmed and
 * thin besides ([VisualizerPainter], [ChargePainter]), and only while media plays or the phone charges.
 *
 * Pure and keyed by wall-clock minutes, so it is the same after a restart and testable on a desk.
 */
internal object AodBurnIn {

    /** Degrees to turn the drawing [minutes] since the epoch: a new step each minute, within ±[MAX_TURN]. */
    fun turn(minutes: Long): Float = TURNS[(minutes % TURNS.size).toInt()]

    /** Dp to grow (or, below 0, shrink) the drawing's radius: a new step every [TURNS] minutes, within ±1. */
    fun grow(minutes: Long): Float = GROWS[((minutes / TURNS.size) % GROWS.size).toInt()]

    /** Dp to slide a row sideways [minutes] since the epoch, where turning would tilt it: within ±[MAX_SLIDE_DP]. */
    fun slide(minutes: Long): Float = turn(minutes) / MAX_TURN * MAX_SLIDE_DP

    /** Ms from [nowMs] to the next whole minute, when the drawing next moves. */
    fun untilNextMinute(nowMs: Long): Long = MINUTE_MS - nowMs % MINUTE_MS

    const val MINUTE_MS = 60_000L
    const val MAX_TURN = 3.5f
    const val MAX_SLIDE_DP = 3f

    /** A walk that never repeats a step and lands far from the step before, so wear spreads round the circle. */
    private val TURNS = floatArrayOf(0f, 2.5f, -1.5f, 3.5f, -3f, 1f, -2.5f, 3f, -0.5f, -3.5f, 2f, -1f)
    private val GROWS = floatArrayOf(0f, 1f, -1f)
}
