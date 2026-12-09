package my.github.MrxSiN.pixellockscreenevolved.clock

/**
 * How a face sets its time, as chosen on Wallpaper & style's Clock font page: the defaults draw the face as its
 * style designed it. Free of Android and of settings, so a face is told it rather than reading it.
 */
data class ClockType(
    /** The font's `wght` at which to draw, or null for the face's own weight (the width slider's, on the iOS clock). */
    val weight: Int? = null,
    /** Extra space between characters, in ems. */
    val spacing: Float = 0f,
    /** How much taller than the size asks the figures are drawn. */
    val height: Float = 1f,
    /** How much wider than the font draws them the figures are drawn. */
    val width: Float = 1f,
    /** How opaque the time's fill is awake, from 0 to 1. */
    val opacity: Float = 1f,
    val outline: ClockOutline = ClockOutline.NONE,
    val gradient: ClockGradient = ClockGradient.NONE,
    val alignment: ClockAlignment = ClockAlignment.CENTRE,
    /** How far from the screen's edge a clock aligned to it stands, in pixels: as far as the host keeps its rows. */
    val edgeInset: Int = 0,
    /** Which imported font is in use, so a face loads it again when another is imported; 0 for none. */
    val font: Int = 0,
)

/** A line round the time awake, as wide as [dp]; [filled] false leaves only the line. */
enum class ClockOutline(val dp: Float, val filled: Boolean, val title: String, val description: String) {
    NONE(0f, true, "None", "Filled, as the style draws it"),
    THIN(1.5f, true, "Thin", "A fine line round the figures"),
    BOLD(3f, true, "Bold", "A heavy line round the figures"),
    HOLLOW(2f, false, "Hollow", "Only the line, the figures left clear"),
}

/** How the time's fill shades across it awake; the always-on display keeps it plain. */
enum class ClockGradient(val title: String, val description: String) {
    NONE("None", "One colour, as the lock screen chooses it"),
    FADE("Fade", "The clock's colour, fading toward the bottom"),
    ACCENT("Accent", "From the clock's colour down into your theme colour"),
    SPECTRUM("Spectrum", "Across your theme's colours, side to side"),
}

/** Where the face sets its time and date across the room it is given. */
enum class ClockAlignment(val title: String, val description: String) {
    START("Start", "Against the leading edge"),
    CENTRE("Centre", "In the middle, as iOS sets it"),
    END("End", "Against the trailing edge"),
}

/** A face that can be set in a chosen [ClockType]. */
interface TypedClockFace : ClockFace {
    fun setType(type: ClockType)
}
