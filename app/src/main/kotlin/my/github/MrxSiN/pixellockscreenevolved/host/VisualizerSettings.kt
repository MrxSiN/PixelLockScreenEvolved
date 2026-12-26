package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.ContentResolver

/** Whether the lock icon becomes a music visualizer while media plays ([LockIconVisualizer]); off until turned on. */
internal object VisualizerSetting : SecureSwitch("pixel_lock_screen_evolved_visualizer")

/**
 * Whether the lock icon shrinks to its glyph while media plays: its circle fades and the lock or fingerprint mark
 * shrinks, still showing the lock state, and both come back for fingerprint or face unlock and when playback stops.
 */
internal object VisualizerMinimalIcon : SecureSwitch("pixel_lock_screen_evolved_visualizer_minimal_icon")

/** Whether the always-on display shows the visualizer while media plays: still and thin, nothing captured. */
internal object VisualizerAodSetting : SecureSwitch("pixel_lock_screen_evolved_visualizer_aod", onByDefault = true)

/** Where the visualizer runs: around the lock icon, or across the screen through it. */
internal enum class VisualizerLayout(val value: Int, val title: String, val description: String) {
    CIRCULAR(0, "Circular", "Around the lock icon"),
    HORIZONTAL(1, "Horizontal", "Across the screen, either side of the lock icon"),
    ;

    companion object {
        val setting = SecureIntSetting("pixel_lock_screen_evolved_visualizer_layout", CIRCULAR.value)

        fun get(resolver: ContentResolver): VisualizerLayout = entries.firstOrNull { it.value == setting.get(resolver) } ?: CIRCULAR

        fun put(resolver: ContentResolver, layout: VisualizerLayout) = setting.put(resolver, layout.value)

        fun observe(resolver: ContentResolver, onChange: () -> Unit) = setting.observe(resolver, onChange)
    }
}

/** How the visualizer draws the music. */
internal enum class VisualizerStyle(val value: Int, val title: String, val description: String) {
    BARS(0, "Bars", "A bar for each band, rising with it"),
    WAVE(1, "Wave", "One line that ripples with the music"),
    BLOOM(2, "Bloom", "Layered shapes that swell and turn with the music"),
    SPECTRUM(3, "Spectrum", "Stacked columns with peaks that hold and fall"),
    ;

    companion object {
        val setting = SecureIntSetting("pixel_lock_screen_evolved_visualizer_style", BARS.value)

        /** The style stored as [value]; bars for one this version does not know. */
        fun of(value: Int): VisualizerStyle = entries.firstOrNull { it.value == value } ?: BARS

        fun get(resolver: ContentResolver): VisualizerStyle = of(setting.get(resolver))

        fun put(resolver: ContentResolver, style: VisualizerStyle) = setting.put(resolver, style.value)

        fun observe(resolver: ContentResolver, onChange: () -> Unit) = setting.observe(resolver, onChange)
    }
}

/** What colour the visualizer takes. */
internal enum class VisualizerColor(val value: Int, val title: String, val description: String) {
    WALLPAPER(0, "Wallpaper", "Your wallpaper's accent colour"),
    WHITE(1, "White", "Plain white, as the lock icon"),
    MULTICOLOR(2, "Multicolor", "Your wallpaper's colours, one into the next"),
    ;

    companion object {
        val setting = SecureIntSetting("pixel_lock_screen_evolved_visualizer_color", WALLPAPER.value)

        fun get(resolver: ContentResolver): VisualizerColor = entries.firstOrNull { it.value == setting.get(resolver) } ?: WALLPAPER

        fun put(resolver: ContentResolver, color: VisualizerColor) = setting.put(resolver, color.value)

        fun observe(resolver: ContentResolver, onChange: () -> Unit) = setting.observe(resolver, onChange)
    }
}

/**
 * One of the visualizer's stepped settings: a stop from 0 to [STOPS] - 1, the middle by default, read back
 * clamped, as anything that can write secure settings could store any number.
 */
internal class VisualizerStep(key: String, val title: String, val labels: List<String>) {
    val setting = SecureIntSetting(key, STOPS / 2)

    fun get(resolver: ContentResolver): Int = setting.get(resolver).coerceIn(0, STOPS - 1)

    fun put(resolver: ContentResolver, stop: Int) = setting.put(resolver, stop.coerceIn(0, STOPS - 1))

    fun observe(resolver: ContentResolver, onChange: () -> Unit) = setting.observe(resolver, onChange)

    companion object {
        const val STOPS = 5

        val SIZE = VisualizerStep(
            "pixel_lock_screen_evolved_visualizer_size", "Size",
            listOf("Smallest", "Small", "Medium", "Large", "Largest"),
        )
        val THICKNESS = VisualizerStep(
            "pixel_lock_screen_evolved_visualizer_thickness", "Thickness",
            listOf("Hairline", "Thin", "Medium", "Thick", "Bold"),
        )
        val SPACING = VisualizerStep(
            "pixel_lock_screen_evolved_visualizer_spacing", "Spacing",
            listOf("Tightest", "Tight", "Medium", "Loose", "Loosest"),
        )
        val SENSITIVITY = VisualizerStep(
            "pixel_lock_screen_evolved_visualizer_sensitivity", "Sensitivity",
            listOf("Lowest", "Low", "Medium", "High", "Highest"),
        )
        val SMOOTHING = VisualizerStep(
            "pixel_lock_screen_evolved_visualizer_smoothing", "Smoothing",
            listOf("Snappiest", "Snappy", "Balanced", "Smooth", "Smoothest"),
        )
        val all = listOf(SIZE, THICKNESS, SPACING, SENSITIVITY, SMOOTHING)
    }
}

/** Whether the lock icon shows the charge: connecting, charging, full and disconnecting ([ChargePainter]); off until turned on. */
internal object ChargingEffectsSetting : SecureSwitch("pixel_lock_screen_evolved_charging_effects")

/** Whether a line above SystemUI's own charging line tells the watts and the USB link, which SystemUI's own charging line does not. */
internal object ChargingDetailsSetting : SecureSwitch("pixel_lock_screen_evolved_charging_details", onByDefault = true)

/** Each figure the charging line can tell ([ChargeText.line]), on until turned off unless [onByDefault] is false. */
internal enum class ChargeDetail(key: String, val title: String, val example: String, onByDefault: Boolean = true) {
    POWER("power", "Power now", "18 W into the battery"),
    PEAK("peak", "Peak power", "The most since plugged in: 22 W peak", onByDefault = false),
    CHARGER("charger", "Charger's limit", "The most it can supply, not what flows: 30 W charger", onByDefault = false),
    CURRENT("current", "Current", "2.1 A"),
    TEMPERATURE("temperature", "Battery temperature", "31 °C"),
    USB("usb", "USB connection", "5 Gbps · File transfer"),
    ;

    val setting = SecureSwitch("pixel_lock_screen_evolved_charging_detail_$key", onByDefault)

    companion object {
        /** The figures the line tells now: none while it is off ([ChargingDetailsSetting]). */
        fun shown(resolver: ContentResolver): Set<ChargeDetail> =
            if (!ChargingDetailsSetting.isOn(resolver)) emptySet() else entries.filterTo(java.util.EnumSet.noneOf(ChargeDetail::class.java)) { it.setting.isOn(resolver) }
    }
}

/** Whether the always-on display shows the charge too: events dimmed, and between them a still outline filled to the level ([ChargeStage]). */
internal object ChargingAodSetting : SecureSwitch("pixel_lock_screen_evolved_charging_aod", onByDefault = true)
