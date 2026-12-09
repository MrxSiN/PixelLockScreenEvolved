package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.ContentResolver
import android.provider.Settings

import my.github.MrxSiN.pixellockscreenevolved.clock.ClockAlignment
import my.github.MrxSiN.pixellockscreenevolved.clock.ClockGradient
import my.github.MrxSiN.pixellockscreenevolved.clock.ClockOutline
import my.github.MrxSiN.pixellockscreenevolved.clock.ClockType

/**
 * What the clock sheet's Custom tab chooses ([PickerClockTypeRows]) for the clocks that take a [ClockType],
 * each a secure setting under [PREFIX], so one observer hears them all ([ClockTypeLook]).
 */
internal object ClockTypeSettings {

    const val PREFIX = "pixel_lock_screen_evolved_clock_type_"

    /** A stepped look with a [value] per stop. */
    class Step<T>(
        key: String,
        val title: String,
        labels: List<String>,
        val values: List<T>,
        default: Int,
    ) : SteppedSetting(PREFIX + key, labels, default) {
        fun value(resolver: ContentResolver): T = values[get(resolver)]
    }

    /** A chosen one of [entries], set from a slider's stops. */
    class Choice<T : Enum<T>>(key: String, val title: String, entries: List<T>, default: T, labelOf: (T) -> String) :
        SecureChoice<T>(PREFIX + key, entries, default) {
        val labels: List<String> = entries.map(labelOf)
        fun stop(resolver: ContentResolver): Int = get(resolver).ordinal
        fun putStop(resolver: ContentResolver, stop: Int) = put(resolver, entries[stop.coerceIn(0, entries.size - 1)])
    }

    val WEIGHT = Step(
        "weight", "Weight",
        listOf("Clock's own", "Thin", "Light", "Regular", "Medium", "Semibold", "Bold", "Black"),
        listOf(null, 100, 300, 400, 500, 600, 700, 900), default = 0,
    )
    val HEIGHT = Step(
        "height", "Height",
        listOf("Shortest", "Shorter", "Short", "As sized", "Tall", "Taller", "Tallest"),
        listOf(0.7f, 0.8f, 0.9f, 1f, 1.15f, 1.3f, 1.5f), default = 3,
    )
    val WIDTH = Step(
        "width", "Width",
        listOf("Narrowest", "Narrower", "Narrow", "As drawn", "Wide", "Wider", "Widest"),
        listOf(0.7f, 0.8f, 0.9f, 1f, 1.1f, 1.2f, 1.35f), default = 3,
    )
    val SPACING = Step(
        "spacing", "Spacing",
        listOf("Tightest", "Tighter", "Tight", "Font's own", "Loose", "Looser", "Loosest"),
        listOf(-0.06f, -0.04f, -0.02f, 0f, 0.03f, 0.06f, 0.1f), default = 3,
    )
    val OPACITY = Step(
        "opacity", "Opacity",
        listOf("30%", "45%", "60%", "75%", "90%", "Solid"),
        listOf(0.3f, 0.45f, 0.6f, 0.75f, 0.9f, 1f), default = 5,
    )
    val steps = listOf(WEIGHT, HEIGHT, WIDTH, SPACING, OPACITY)

    val OUTLINE = Choice("outline", "Outline", ClockOutline.entries, ClockOutline.NONE) { it.title }
    val GRADIENT = Choice("gradient", "Gradient", ClockGradient.entries, ClockGradient.NONE) { it.title }
    val ALIGNMENT = Choice("alignment", "Alignment", ClockAlignment.entries, ClockAlignment.CENTRE) { it.title }
    val choices = listOf(OUTLINE, GRADIENT, ALIGNMENT)

    /**
     * Which imported font the hosts should use: the provider's stamp of it, 0 once removed, and [UNCHOSEN] where none
     * was ever imported, so a font put in a host's files by hand is left alone.
     */
    val FONT = SecureIntSetting(PREFIX + "font", UNCHOSEN)
    const val UNCHOSEN = -1

    /** The imported font's name, for Wallpaper & style to say, which cannot see the module's app to ask it later. */
    private const val FONT_NAME = PREFIX + "font_name"

    fun fontName(resolver: ContentResolver): String? =
        if (FONT.get(resolver) > 0) Settings.Secure.getString(resolver, FONT_NAME) else null

    /** Records the font imported now, stamped [stamp] and named [name], or none ([stamp] 0). */
    fun chooseFont(resolver: ContentResolver, stamp: Int, name: String?) {
        Settings.Secure.putString(resolver, FONT_NAME, name)
        FONT.put(resolver, stamp)
    }

    /** Everything the Font row's reset puts back; the font is chosen apart from these. */
    val looks: List<SecureIntSetting> get() = steps.map { it.setting } + choices.map { it.setting }

    fun read(resolver: ContentResolver) = ClockType(
        weight = WEIGHT.value(resolver),
        spacing = SPACING.value(resolver),
        height = HEIGHT.value(resolver),
        width = WIDTH.value(resolver),
        opacity = OPACITY.value(resolver),
        outline = OUTLINE.get(resolver),
        gradient = GRADIENT.get(resolver),
        alignment = ALIGNMENT.get(resolver),
        font = FONT.get(resolver).coerceAtLeast(0),
    )
}
