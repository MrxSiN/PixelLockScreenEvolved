package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.ContentResolver
import android.provider.Settings

/**
 * How the always-on display draws the lock screen wallpaper: one appearance at
 * a time, as Wallpaper & style's Always-on display page picks it. [value] is
 * what is stored and what its shader is told.
 */
internal enum class AodWallpaperStyle(val value: Int, val title: String, val description: String) {
    /** The photo, dimmed. */
    COLOUR(1, "Color", "Your wallpaper, blurred and dimmed"),

    /** The photo in greys, dimmed. */
    BLACK_AND_WHITE(2, "Black & white", "Your wallpaper in greys, dimmed"),

    /**
     * The photo, or only its subject, as sparse dots on black: few pixels lit, for the least
     * power. Each dot is lit nearly as brightly as the clock: the always-on display holds greys
     * unsteadily and dimmed dots flickered.
     */
    DOTS(3, "Dots", "Sparse dots on black; uses the least power"),

    /** The photo's edges as thin lines on black, as a drawing of it. */
    OUTLINE(4, "Outline", "Your wallpaper drawn as thin lines"),

    /** The photo as a print's halftone: a fine angled grid of dots in its own colours, sized by its light. */
    HALFTONE(5, "Halftone", "A fine print of colour dots"),
    ;

    /** Whether the style is drawn as dots on a grid, sized by [AodDotDensity]. */
    val dotted: Boolean get() = this == DOTS || this == HALFTONE

    companion object {
        /** The style the always-on display draws, or null while it shows no wallpaper; [stock] as [StockAodWallpaper.supported]. */
        fun chosen(resolver: ContentResolver, stock: Boolean): AodWallpaperStyle? =
            if (AodWallpaperSetting.isOn(resolver, stock)) AodAppearanceSetting.get(resolver) else null
    }
}

/**
 * How large, and so how many, the always-on display's dots are, as a stop of Wallpaper & style's
 * Dot size slider, finest first. The default is the 5 dp cell dots were drawn on before there was
 * a choice. A dot's width follows its cell, so every stop lights about the same share of pixels.
 */
internal object AodDotDensity : SteppedSetting(
    "pixel_lock_screen_evolved_aod_dot_density",
    listOf("Very fine", "Fine", "Standard", "Relaxed", "Bold", "Bolder", "Very bold"),
    default = 2,
) {
    private const val FINEST_CELL_DP = 3f

    /** A dot's cell at [stop], in dp: one dp more per stop. */
    fun cellDp(stop: Int): Float = FINEST_CELL_DP + stop.coerceIn(0, stops - 1)
}

/**
 * Whether the always-on display draws only the subject the depth effect found in the photo, for any style.
 * A device that never chose keeps what it had before there was a choice: only the subject as dots, the whole
 * photo otherwise.
 */
internal object AodSubjectOnlySetting {
    val setting = SecureIntSetting("pixel_lock_screen_evolved_aod_subject_only", UNCHOSEN)

    fun isOn(resolver: ContentResolver, style: AodWallpaperStyle): Boolean = when (setting.get(resolver)) {
        UNCHOSEN -> style == AodWallpaperStyle.DOTS
        else -> setting.get(resolver) == 1
    }

    fun set(resolver: ContentResolver, on: Boolean) = setting.put(resolver, if (on) 1 else 0)

    fun observe(resolver: ContentResolver, onChange: () -> Unit) = setting.observe(resolver, onChange)

    private const val UNCHOSEN = -1
}

/**
 * A setting chosen as one of a few named stops on a slider of Wallpaper & style's, stored as the stop's index
 * under [key], [default] until chosen.
 */
internal open class SteppedSetting(key: String, val labels: List<String>, val default: Int) {
    val setting = SecureIntSetting(key, default)

    val stops: Int get() = labels.size

    fun get(resolver: ContentResolver): Int = setting.get(resolver).coerceIn(0, stops - 1)

    fun put(resolver: ContentResolver, stop: Int) = setting.put(resolver, stop.coerceIn(0, stops - 1))

    fun observe(resolver: ContentResolver, onChange: () -> Unit) = setting.observe(resolver, onChange)
}

/**
 * How much of the photo's light the always-on display keeps, as a stop: [levels] of it. The default, a quarter, is
 * what it kept before there was a choice. Dots and halftone, lit nearly fully, spend it on their width; lines on how
 * many edges they draw.
 */
internal object AodBrightness : SteppedSetting(
    "pixel_lock_screen_evolved_aod_brightness",
    listOf("Dimmest", "Dimmer", "Dim", "Standard", "Bright", "Brighter", "Brightest"),
    default = 3,
) {
    val levels = floatArrayOf(0.10f, 0.15f, 0.20f, 0.25f, 0.32f, 0.40f, 0.50f)

    fun level(stop: Int): Float = levels[stop.coerceIn(0, levels.size - 1)]
}

/** The clock's colour on the always-on display, apart from the lock screen's. */
internal enum class AodClockColour(val value: Int, val title: String, val description: String) {
    STOCK(0, "Default", "As SystemUI draws the clock on the always-on display"),
    LOCK_SCREEN(1, "Lock screen", "The clock keeps its lock screen colour"),
    WHITE(2, "White", "Plain white"),
    ACCENT(3, "Accent", "A soft tint of your theme colour"),
    ;

    companion object {
        val setting = SecureIntSetting("pixel_lock_screen_evolved_aod_clock_colour", STOCK.value)

        fun get(resolver: ContentResolver): AodClockColour = entries.firstOrNull { it.value == setting.get(resolver) } ?: STOCK

        fun put(resolver: ContentResolver, colour: AodClockColour) = setting.put(resolver, colour.value)

        fun observe(resolver: ContentResolver, onChange: () -> Unit) = setting.observe(resolver, onChange)
    }
}

/**
 * What the always-on display does with the wallpaper while the battery is low ([AodLook.batteryLow]): Battery
 * Saver on, or [LOW_LEVEL] or less and unplugged.
 */
internal enum class AodLowBattery(val value: Int, val title: String, val description: String) {
    KEEP(0, "Keep as it is", "The wallpaper stays as chosen"),
    LEAST_POWER(1, "Use least power", "Sparse dots, at half the brightness"),
    HIDE(2, "Hide wallpaper", "Only the clock, as Android shows it"),
    ;

    companion object {
        const val LOW_LEVEL = 0.2f
        val setting = SecureIntSetting("pixel_lock_screen_evolved_aod_low_battery", LEAST_POWER.value)

        fun get(resolver: ContentResolver): AodLowBattery = entries.firstOrNull { it.value == setting.get(resolver) } ?: LEAST_POWER

        fun put(resolver: ContentResolver, choice: AodLowBattery) = setting.put(resolver, choice.value)

        fun observe(resolver: ContentResolver, onChange: () -> Unit) = setting.observe(resolver, onChange)
    }
}

/**
 * What the always-on display draws the wallpaper as, all settings and the battery taken together: [style] (null for
 * none), at [brightness], [subjectOnly] where the depth effect found a subject.
 */
internal data class AodLook(val style: AodWallpaperStyle?, val brightness: Float, val subjectOnly: Boolean) {
    companion object {
        /** The look chosen, as the battery being [low] and what to do then ([lowBattery]) change it. */
        fun of(
            chosen: AodWallpaperStyle?, brightness: Float, subjectOnly: Boolean, low: Boolean, lowBattery: AodLowBattery,
        ): AodLook = when {
            chosen == null || !low || lowBattery == AodLowBattery.KEEP -> AodLook(chosen, brightness, subjectOnly)
            lowBattery == AodLowBattery.HIDE -> AodLook(null, brightness, subjectOnly)
            else -> AodLook(AodWallpaperStyle.DOTS, brightness / 2, subjectOnly)
        }

        /** Whether the battery counts as low: Battery Saver on, or at [AodLowBattery.LOW_LEVEL] or less and unplugged. */
        fun batteryLow(powerSave: Boolean, level: Float, plugged: Boolean): Boolean =
            powerSave || !plugged && level in 0f..AodLowBattery.LOW_LEVEL
    }
}

/**
 * Whether the always-on display keeps the lock screen wallpaper. Where SystemUI has its own wallpaper there ([stock],
 * [StockAodWallpaper]) and nothing was chosen here yet, it is whatever SystemUI's own switch says.
 */
internal object AodWallpaperSetting : SecureSwitch("pixel_lock_screen_evolved_aod_wallpaper") {

    fun isOn(resolver: ContentResolver, stock: Boolean): Boolean =
        if (stock && Settings.Secure.getString(resolver, key) == null) StockAodWallpaper.isOn(resolver) else isOn(resolver)

    /**
     * Keeps SystemUI's own always-on wallpaper on only for Colour, which it draws itself, blurred. Every other style
     * is the module's layer on SystemUI's reveal scrim, which goes dark there only while SystemUI's own is off (with
     * it on the scrim stays faint and SystemUI's blur shows through).
     */
    fun keepStockInStep(resolver: ContentResolver) {
        val wanted = isOn(resolver, stock = true) && AodAppearanceSetting.get(resolver) == AodWallpaperStyle.COLOUR
        if (StockAodWallpaper.isOn(resolver) != wanted) StockAodWallpaper.set(resolver, wanted)
    }
}

/**
 * Which [AodWallpaperStyle] the wallpaper is drawn in on the always-on display.
 *
 * It replaces two switches, Dots and Black & white, that could both be on while
 * only one could show. A device that has never chosen here keeps what those
 * switches said, read once, so no one's choice is lost by the change.
 */
internal object AodAppearanceSetting {

    val setting = SecureIntSetting("pixel_lock_screen_evolved_aod_appearance", UNCHOSEN)
    private val legacyDots = SecureSwitch("pixel_lock_screen_evolved_aod_dots")
    private val legacyBlackAndWhite = SecureSwitch("pixel_lock_screen_evolved_aod_black_and_white")

    fun get(resolver: ContentResolver): AodWallpaperStyle =
        AodWallpaperStyle.entries.firstOrNull { it.value == setting.get(resolver) } ?: when {
            legacyDots.isOn(resolver) -> AodWallpaperStyle.DOTS
            legacyBlackAndWhite.isOn(resolver) -> AodWallpaperStyle.BLACK_AND_WHITE
            else -> AodWallpaperStyle.COLOUR
        }

    fun put(resolver: ContentResolver, style: AodWallpaperStyle) = setting.put(resolver, style.value)

    fun observe(resolver: ContentResolver, onChange: () -> Unit) = setting.observe(resolver, onChange)

    /** Everything stored for the appearance, the switches it replaced included, so a reset leaves none of them deciding. */
    val stored: List<SecureIntSetting> get() = listOf(setting, legacyDots, legacyBlackAndWhite)

    private const val UNCHOSEN = 0
}
