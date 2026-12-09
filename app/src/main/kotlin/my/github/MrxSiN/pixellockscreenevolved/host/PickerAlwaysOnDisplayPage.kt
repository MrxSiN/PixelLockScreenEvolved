package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.ContentResolver
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.TextView

/**
 * Wallpaper & style's Always-on display page, under a pinned preview of the always-on display ([AodScreenPreview])
 * that shows every choice on the page as it is made, and shrinks as the page scrolls:
 *
 * - whether the always-on display keeps the lock screen wallpaper;
 * - its appearance ([AodWallpaperStyle]), chosen from tiles of the person's own wallpaper drawn in each;
 * - for the wallpaper, only its subject ([AodSubjectOnlySetting]), its brightness ([AodBrightness]) and, as dots or
 *   halftone, how large they are ([AodDotDensity]);
 * - what to do while the battery is low ([AodLowBattery]), which the preview shows when asked to.
 *
 * Every control follows its setting while the page is open, however it changes. The clock keeps the colour the
 * clock sheet gives it; where a clock style chooses its own place on the always-on display (the iOS clock), that is
 * chosen in the clock sheet's Position tab ([PickerPositionRows]), with the clock.
 */
internal class PickerAlwaysOnDisplayPage(private val rows: PickerRows) {

    /** Opens the page; [unavailable] says why SystemUI cannot take the wallpaper now, or is null when it can. */
    fun show(context: Context, unavailable: String?, onClosed: () -> Unit) {
        val resolver = context.contentResolver
        val stock = StockAodWallpaper.supported(context)
        val page = PickerPage(context, rows, TITLE, onClosed)
        val content = page.content

        // The pinned preview, with what it previews the battery as over it; a word on what it cannot show exactly
        // heads the page.
        val preview = AodScreenPreview(context)
        var batteryLow = false
        var brightnessStop = AodBrightness.get(resolver)
        var cellStop = AodDotDensity.get(resolver)
        lateinit var refresh: () -> Unit
        val battery = PickerPreviewTabs(context, rows, listOf(NORMAL, LOW_BATTERY)) {
            batteryLow = it == 1
            refresh()
        }
        page.pinPreview(preview, battery.view)
        val caption = TextView(context).apply {
            setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small)
            gravity = Gravity.CENTER
            // Two lines whatever it says, so the page does not jump as the preview's tab changes it.
            setLines(2)
            rows.paint(this, "colorOnSurfaceVariant", ::setTextColor)
            val pad = PickerRows.dp(context, HEADER_PADDING_DP)
            setPadding(0, 0, 0, pad)
        }
        content.addView(caption)

        // Whether the wallpaper is kept at all: the page's one action, at the end of its toolbar, so the preview
        // starts right under it; a row where the picker's toolbar is gone.
        val onWallpaper = { on: Boolean -> AodWallpaperSetting.set(resolver, on) }
        val inToolbar = rows.switch(content, AodWallpaperSetting.isOn(resolver, stock), onWallpaper).apply {
            contentDescription = WALLPAPER_TITLE
            tooltipText = WALLPAPER_TITLE
            isEnabled = unavailable == null
        }
        val toggle = if (page.action(inToolbar)) inToolbar else {
            val main = rows.group(context)
            val wallpaper = rows.row(main, WALLPAPER_TITLE, unavailable ?: WALLPAPER_DESCRIPTION) ?: return
            main.addView(wallpaper.view)
            rows.shape(main)
            content.addView(main)
            rows.setEnabled(wallpaper, unavailable == null)
            rows.switchAtEnd(wallpaper, AodWallpaperSetting.isOn(resolver, stock), onChange = onWallpaper)
        }

        // Appearance, as tiles of the wallpaper drawn in each.
        val appearanceTitle = rows.sectionTitle(context, APPEARANCE_TITLE)
        val tiles = AodWallpaperStyle.entries.map { style -> StyleTile(context, rows, style) { AodAppearanceSetting.put(resolver, style) } }
        val strip = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            addView(LinearLayout(context).apply { tiles.forEach { addView(it.view) } })
        }
        val appearanceDescription = TextView(context).apply {
            setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small)
            val pad = PickerRows.dp(context, HEADER_PADDING_DP)
            setPaddingRelative(pad, pad / 2, pad, 0)
            rows.paint(this, "colorOnSurfaceVariant", ::setTextColor)
        }
        listOf(appearanceTitle, strip, appearanceDescription).forEach(content::addView)

        // The wallpaper's own settings.
        val wallpaperTitle = rows.sectionTitle(context, WALLPAPER_SECTION)
        val subjectGroup = rows.group(context)
        val subject = rows.row(subjectGroup, SUBJECT_TITLE, SUBJECT_DESCRIPTION) ?: return
        subjectGroup.addView(subject.view)
        rows.shape(subjectGroup)
        val brightness = stepped(context, page, AodBrightness, BRIGHTNESS_TITLE, "Dimmer", "Brighter") { brightnessStop = it; refresh() }
        val dots = stepped(context, page, AodDotDensity, DOT_SIZE_TITLE, "More detail", "Bolder dots") { cellStop = it; refresh() }
        listOf(wallpaperTitle, subjectGroup, gap(context), brightness, gap(context), dots).forEach(content::addView)

        // The battery.
        val batteryTitle = rows.sectionTitle(context, BATTERY_TITLE)
        val lowBattery = choices(context, AodLowBattery.entries, { it.title }, { it.description }) {
            AodLowBattery.put(resolver, it)
            battery.select(1)
        }
        listOf(batteryTitle, lowBattery.group).forEach(content::addView)

        // Written only where it changes what is drawn: the switch is also set to follow the appearance chosen, which
        // decides the setting while it was never chosen, and storing that would make it a choice for every appearance.
        val subjectSwitch = rows.switchAtEnd(subject, false) { on ->
            if (on != AodSubjectOnlySetting.isOn(resolver, AodAppearanceSetting.get(resolver))) AodSubjectOnlySetting.set(resolver, on)
        }

        refresh = {
            val chosen = AodAppearanceSetting.get(resolver)
            val usable = unavailable == null && AodWallpaperSetting.isOn(resolver, stock)
            val state = AodPreviewState(
                wallpaper = usable,
                style = chosen,
                brightness = AodBrightness.level(brightnessStop),
                cellDp = AodDotDensity.cellDp(cellStop),
                subjectOnly = AodSubjectOnlySetting.isOn(resolver, chosen),
                lowBattery = AodLowBattery.get(resolver),
                batteryLow = usable && batteryLow,
            )
            preview.show(state)
            tiles.forEach { it.show(state) }
            val look = state.look
            caption.text = when {
                unavailable != null -> unavailable
                !usable -> CAPTION_OFF
                state.batteryLow -> "$LOW_BATTERY: ${state.lowBattery.description}"
                look.subjectOnly && look.style != null -> CAPTION_SUBJECT
                else -> null
            }
            caption.visibility = if (caption.text.isNullOrEmpty()) View.GONE else View.VISIBLE
        }

        fun render() {
            val chosen = AodAppearanceSetting.get(resolver)
            val shown = AodWallpaperSetting.isOn(resolver, stock)
            val usable = unavailable == null && shown
            toggle.sync(shown)
            subjectSwitch.sync(AodSubjectOnlySetting.isOn(resolver, chosen))
            tiles.forEach { it.select(it.style == chosen) }
            appearanceDescription.text = chosen.description
            val wallpaperShown = if (usable) View.VISIBLE else View.GONE
            listOf(appearanceTitle, strip, appearanceDescription, batteryTitle, lowBattery.group).forEach { it.visibility = wallpaperShown }
            // SystemUI's own Color has no say over its subject or brightness.
            val tunable = if (usable && !(stock && chosen == AodWallpaperStyle.COLOUR)) View.VISIBLE else View.GONE
            listOf(wallpaperTitle, subjectGroup, brightness).forEach { it.visibility = tunable }
            dots.visibility = if (usable && chosen.dotted) View.VISIBLE else View.GONE
            // Kept in its place while hidden, so the preview under it does not jump.
            battery.view.visibility = if (usable) View.VISIBLE else View.INVISIBLE
            lowBattery.check(AodLowBattery.get(resolver))
            refresh()
        }

        render()
        listOf<(ContentResolver, () -> Unit) -> AutoCloseable>(
            AodWallpaperSetting::observe, AodAppearanceSetting::observe, AodSubjectOnlySetting::observe,
            AodLowBattery.Companion::observe,
        ).forEach { observe -> page.keep(observe(resolver, ::render)) }
        page.resetRow(TITLE, AodAppearanceSetting.stored + listOf(
            AodSubjectOnlySetting.setting, AodBrightness.setting, AodDotDensity.setting, AodLowBattery.setting,
        ))
        page.show()
    }

    /** A group of single choices, one row each, [onChosen] hearing the one tapped; [Choice.check] marks one. */
    private fun <T> choices(
        context: Context, entries: List<T>, titleOf: (T) -> String, descriptionOf: (T) -> String, onChosen: (T) -> Unit,
    ): Choice<T> {
        val group = rows.group(context)
        val radios = entries.mapNotNull { entry ->
            val row = rows.row(group, titleOf(entry), descriptionOf(entry)) ?: return@mapNotNull null
            group.addView(row.view)
            entry to rows.radioAtEnd(row, false) { onChosen(entry) }
        }
        rows.shape(group)
        return Choice(group, radios)
    }

    private class Choice<T>(val group: View, private val radios: List<Pair<T, RadioButton>>) {
        fun check(chosen: T) = radios.forEach { (entry, radio) -> radio.isChecked = entry == chosen }
    }

    /**
     * A stepped slider card for [setting], titled [title] over what its ends mean; [onStop] hears each stop the
     * handle crosses, and the setting is stored on the one let go. Follows the setting while [page] is open.
     */
    private fun stepped(
        context: Context, page: PickerPage, setting: SteppedSetting, title: String, low: String, high: String, onStop: (Int) -> Unit,
    ): View {
        val resolver = context.contentResolver
        val card = StepSliderCard(rows, context, title, setting.labels, low, high, setting.get(resolver))
        val slider = card.slider
        slider.onStop = { stop ->
            card.show(stop)
            onStop(stop)
        }
        slider.onChosen = { stop -> setting.put(resolver, stop) }
        page.keep(setting.observe(resolver) {
            val stored = setting.get(resolver)
            if (!slider.isDragging && stored != slider.stop) {
                slider.moveTo(stored, animate = true)
                card.show(stored)
                onStop(stored)
            }
        })
        return card.view
    }

    private fun gap(context: Context): View = View(context).apply {
        minimumHeight = PickerRows.dp(context, GAP_DP)
    }

    private fun CompoundButton.sync(on: Boolean) {
        if (isChecked != on) isChecked = on
    }

    /** One appearance to choose: a tile of the wallpaper drawn in [style], ringed while chosen, named under it. */
    private class StyleTile(context: Context, rows: PickerRows, val style: AodWallpaperStyle, onChosen: () -> Unit) {
        private val swatch = AodStyleSwatch(context, style)
        private val ring = GradientDrawable().apply { cornerRadius = PickerRows.dp(context, TILE_CORNER_DP).toFloat() }
        private val ringWidth = PickerRows.dp(context, RING_DP)
        private var ringColour = Color.WHITE
        private var chosen = false
        private val label = TextView(context).apply {
            text = style.title
            gravity = Gravity.CENTER
            setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small)
            rows.paint(this, "colorOnSurface", ::setTextColor)
        }
        val view: LinearLayout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val margin = PickerRows.dp(context, TILE_GAP_DP)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = margin
            }
            addView(FrameLayout(context).apply {
                val pad = PickerRows.dp(context, RING_DP + RING_GAP_DP)
                setPadding(pad, pad, pad, pad)
                background = ring
                addView(swatch, FrameLayout.LayoutParams(PickerRows.dp(context, TILE_WIDTH_DP), PickerRows.dp(context, TILE_HEIGHT_DP)))
            })
            addView(label, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = margin / 2
            })
            isClickable = true
            contentDescription = style.title
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                onChosen()
            }
        }

        init {
            rows.paint(ring, "colorPrimary") { ringColour = it; paintRing() }
        }

        fun select(selected: Boolean) {
            chosen = selected
            view.isSelected = selected
            label.typeface = android.graphics.Typeface.create(label.typeface, if (selected) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            paintRing()
        }

        /** Draws the tile as the preview's [state] would draw this appearance. */
        fun show(state: AodPreviewState) {
            swatch.brightness = state.brightness
            swatch.cellDp = state.cellDp
        }

        private fun paintRing() = ring.setStroke(ringWidth, if (chosen) ringColour else Color.TRANSPARENT)
    }

    companion object {
        const val TITLE = "Always-on display"
        private const val WALLPAPER_TITLE = "Show lock screen wallpaper"
        private const val WALLPAPER_DESCRIPTION = "Keep your wallpaper, dimmed, when the screen is off"
        private const val APPEARANCE_TITLE = "Appearance"
        private const val WALLPAPER_SECTION = "Wallpaper"
        private const val SUBJECT_TITLE = "Only the subject"
        private const val SUBJECT_DESCRIPTION = "Just what the depth effect found in front, on black; the whole photo where it found nothing"
        private const val BRIGHTNESS_TITLE = "Brightness"
        private const val DOT_SIZE_TITLE = "Dot size"
        private const val BATTERY_TITLE = "When battery is low"
        private const val NORMAL = "Normal"
        private const val LOW_BATTERY = "Low battery"
        private const val CAPTION_OFF = "Wallpaper off: only the clock, on black. Turn it on at the top."
        private const val CAPTION_SUBJECT = "The subject is outlined roughly here; the phone cuts it out exactly"

        private const val HEADER_PADDING_DP = 12f
        private const val TILE_WIDTH_DP = 84f
        private const val TILE_HEIGHT_DP = 112f
        private const val TILE_CORNER_DP = 20f
        private const val TILE_GAP_DP = 8f
        private const val RING_DP = 2.5f
        private const val RING_GAP_DP = 3f
        private const val GAP_DP = 8f

        /** What the Lock screen list says of the always-on display: "Wallpaper · Dots", or that it shows none. */
        fun summary(context: Context): String =
            AodWallpaperStyle.chosen(context.contentResolver, StockAodWallpaper.supported(context))?.let { "Wallpaper · ${it.title}" } ?: "Wallpaper off"
    }
}
