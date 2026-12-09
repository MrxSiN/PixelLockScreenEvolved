package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.Context

/** Where a clock that lets it be chosen ([my.github.MrxSiN.pixellockscreenevolved.clock.ClockStyle.choosesAodPlace]) stands on the always-on display. */
internal enum class AodClockPlace(val title: String, val description: String) {
    TOP("Top", "Where it stands on the lock screen, as iOS keeps it"),
    MIDDLE("Middle", "Lower down, where Android puts its own clocks"),
}

/** Where At a Glance stands on the always-on display beside such a clock in the [AodClockPlace.MIDDLE]. */
internal enum class AodGlancePlace(val title: String, val description: String) {
    BELOW("Under the clock", "As on the lock screen"),
    TOP("At the top", "Above the clock, as Pixel's own clocks show it"),
}

/**
 * The always-on places chosen on Wallpaper & style's Always-on display page, kept up to date in SystemUI for the
 * clock's pin ([ClockFacePlacement]) and the card's ([ComposedSmartspacePlacement]), which read them every frame.
 */
internal object IosAodLayout {

    private const val PREFIX = "pixel_lock_screen_evolved_aod_place_"
    val CLOCK = SecureChoice(PREFIX + "clock", AodClockPlace.entries, AodClockPlace.TOP)
    val GLANCE = SecureChoice(PREFIX + "glance", AodGlancePlace.entries, AodGlancePlace.BELOW)

    @Volatile
    var clock = AodClockPlace.TOP
        private set

    /** Whether the card goes to the top on the always-on display: chosen, beside a clock in the middle. */
    @Volatile
    var glanceAtTop = false
        private set

    private var watching = false

    /** Starts following the settings in this process, once. */
    fun follow(context: Context) {
        if (watching) return
        watching = true
        val resolver = context.contentResolver
        observeSecureSettings(resolver, arrayOf(PREFIX)) {
            clock = CLOCK.get(resolver)
            glanceAtTop = clock == AodClockPlace.MIDDLE && GLANCE.get(resolver) == AodGlancePlace.TOP
        }
    }
}
