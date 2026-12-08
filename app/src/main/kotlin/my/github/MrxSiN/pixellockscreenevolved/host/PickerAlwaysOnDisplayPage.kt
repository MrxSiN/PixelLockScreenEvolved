package my.github.MrxSiN.pixellockscreenevolved.host

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.ContentResolver
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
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
 * - the clock's own colour there ([AodClockColour]), apart from the lock screen's;
 * - what to do while the battery is low ([AodLowBattery]), which the preview shows when asked to.
 *
 * Every control follows its setting while the page is open, however it changes.
 */
internal class PickerAlwaysOnDisplayPage(private val rows: PickerRows) {

    /** Opens the page; [unavailable] says why SystemUI cannot take the wallpaper now, or is null when it can. */
    fun show(context: Context, unavailable: String?, onClosed: () -> Unit) {
        val resolver = context.contentResolver
        val stock = StockAodWallpaper.supported(context)
        val page = PickerPage(context, rows, TITLE, onClosed)
        val content = page.content

        // The pinned preview, as tall as Wallpaper & style's own, with what it previews the battery as beside it and,
        // where it has one, a word on what it cannot show exactly under it.
        val preview = AodScreenPreview(context)
        val screen = context.resources.displayMetrics
        val previewHeight = (maxOf(screen.widthPixels, screen.heightPixels) * PREVIEW_SHARE).toInt()
        val previewWidth = previewHeight * minOf(screen.widthPixels, screen.heightPixels) / maxOf(screen.widthPixels, screen.heightPixels)
        val pad = PickerRows.dp(context, HEADER_PADDING_DP)
        var batteryLow = false
        var brightnessStop = AodBrightness.get(resolver)
        var cellStop = AodDotDensity.get(resolver)
        lateinit var refresh: () -> Unit
        val battery = Segmented(context, rows, listOf(NORMAL, LOW_BATTERY), maxWidth = (screen.widthPixels - previewWidth) / 2 - 2 * pad) {
            batteryLow = it == 1
            refresh()
        }
        val caption = TextView(context).apply {
            setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small)
            gravity = Gravity.CENTER
            rows.paint(this, "colorOnSurfaceVariant", ::setTextColor)
        }
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, 0, pad, pad)
            layoutTransition = android.animation.LayoutTransition()
            addView(FrameLayout(context).apply {
                addView(preview, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, previewHeight, Gravity.CENTER_HORIZONTAL))
                addView(battery.view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.CENTER_VERTICAL))
            })
            addView(caption, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = pad / 2
            })
        }
        page.pin(header)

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

        // The clock, as swatches of its colour.
        val clockTitle = rows.sectionTitle(context, CLOCK_TITLE)
        val swatches = AodClockColour.entries.map { colour -> ClockSwatch(context, rows, colour) { AodClockColour.put(resolver, colour) } }
        val clockRow = LinearLayout(context).apply {
            swatches.forEach { addView(it.view, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)) }
        }
        val clockCard = FrameLayout(context).apply {
            val pad = PickerRows.dp(context, HEADER_PADDING_DP)
            setPadding(pad / 2, pad, pad / 2, pad)
            addView(clockRow)
            rows.setEntryBackground(this, "customization_option_entry_singleton_background")
        }
        val clockDescription = TextView(context).apply {
            setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small)
            val pad = PickerRows.dp(context, HEADER_PADDING_DP)
            setPaddingRelative(pad, pad / 2, pad, 0)
            rows.paint(this, "colorOnSurfaceVariant", ::setTextColor)
        }
        listOf(clockTitle, clockCard, clockDescription).forEach(content::addView)

        // The battery.
        val batteryTitle = rows.sectionTitle(context, BATTERY_TITLE)
        val lowBattery = choices(context, AodLowBattery.entries, { it.title }, { it.description }) {
            AodLowBattery.put(resolver, it)
            battery.select(1)
        }
        listOf(batteryTitle, lowBattery.group).forEach(content::addView)

        // The iOS clock's place, and its card's beside it in the middle.
        val placeTitle = rows.sectionTitle(context, IOS_PLACE_TITLE)
        val clockPlace = choices(context, AodClockPlace.entries, { it.title }, { it.description }) { IosAodLayout.CLOCK.put(resolver, it) }
        val glanceTitle = rows.sectionTitle(context, GLANCE_PLACE_TITLE)
        val glancePlace = choices(context, AodGlancePlace.entries, { it.title }, { it.description }) { IosAodLayout.GLANCE.put(resolver, it) }
        listOf(placeTitle, clockPlace.group, glanceTitle, glancePlace.group).forEach(content::addView)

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
                clock = AodClockColour.get(resolver),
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
            val clock = AodClockColour.get(resolver)
            swatches.forEach { it.select(it.colour == clock) }
            clockDescription.text = clock.description
            val wallpaperShown = if (usable) View.VISIBLE else View.GONE
            listOf(appearanceTitle, strip, appearanceDescription, batteryTitle, lowBattery.group).forEach { it.visibility = wallpaperShown }
            // SystemUI's own Color has no say over its subject or brightness.
            val tunable = if (usable && !(stock && chosen == AodWallpaperStyle.COLOUR)) View.VISIBLE else View.GONE
            listOf(wallpaperTitle, subjectGroup, brightness).forEach { it.visibility = tunable }
            dots.visibility = if (usable && chosen.dotted) View.VISIBLE else View.GONE
            battery.view.visibility = wallpaperShown
            lowBattery.check(AodLowBattery.get(resolver))
            val place = IosAodLayout.CLOCK.get(resolver)
            clockPlace.check(place)
            glancePlace.check(IosAodLayout.GLANCE.get(resolver))
            val glanceShown = if (place == AodClockPlace.MIDDLE) View.VISIBLE else View.GONE
            listOf(glanceTitle, glancePlace.group).forEach { it.visibility = glanceShown }
            refresh()
        }

        render()
        listOf<(ContentResolver, () -> Unit) -> AutoCloseable>(
            AodWallpaperSetting::observe, AodAppearanceSetting::observe, AodSubjectOnlySetting::observe,
            AodClockColour.Companion::observe, AodLowBattery.Companion::observe,
            IosAodLayout.CLOCK::observe, IosAodLayout.GLANCE::observe,
        ).forEach { observe -> page.keep(observe(resolver, ::render)) }
        page.resetRow(TITLE, AodAppearanceSetting.stored + listOf(
            AodSubjectOnlySetting.setting, AodBrightness.setting, AodDotDensity.setting, AodClockColour.setting, AodLowBattery.setting,
            IosAodLayout.CLOCK.setting, IosAodLayout.GLANCE.setting,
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

    /** A column of a few [labels], each no wider than [maxWidth], one selected; [onSelected] hears the one tapped. */
    private class Segmented(context: Context, rows: PickerRows, labels: List<String>, maxWidth: Int, private val onSelected: (Int) -> Unit) {
        private var selected = 0
        private var on = Color.WHITE
        private var onText = Color.BLACK
        private var off = Color.TRANSPARENT
        private var offText = Color.GRAY
        private val segments = labels.mapIndexed { index, label ->
            TextView(context).apply {
                text = label
                gravity = Gravity.CENTER
                this.maxWidth = maxWidth
                setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small)
                val h = PickerRows.dp(context, SEGMENT_PADDING_DP)
                setPadding(2 * h, h, 2 * h, h)
                background = GradientDrawable().apply { cornerRadius = PickerRows.dp(context, SEGMENT_CORNER_DP).toFloat() }
                isClickable = true
                setOnClickListener {
                    performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                    select(index)
                }
            }
        }
        val view: LinearLayout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val h = PickerRows.dp(context, SEGMENT_INSET_DP)
            setPadding(h, h, h, h)
            background = GradientDrawable().apply { cornerRadius = PickerRows.dp(context, SEGMENT_CORNER_DP + SEGMENT_INSET_DP).toFloat() }
            segments.forEach { addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }
        }

        init {
            rows.paint(view, "colorSurfaceBright") { (view.background as GradientDrawable).setColor(it) }
            rows.paint(view, "colorPrimary") { on = it; paint() }
            rows.paint(view, "colorOnPrimary") { onText = it; paint() }
            rows.paint(view, "colorOnSurfaceVariant") { offText = it; paint() }
            paint()
        }

        fun select(index: Int) {
            if (selected == index) return
            selected = index
            paint()
            onSelected(index)
        }

        private fun paint() = segments.forEachIndexed { index, segment ->
            val chosen = index == selected
            (segment.background as GradientDrawable).setColor(if (chosen) on else off)
            segment.setTextColor(if (chosen) onText else offText)
            segment.isSelected = chosen
        }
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

    /** One clock colour to choose: a disc of it, ringed while chosen, named under it. */
    private class ClockSwatch(context: Context, rows: PickerRows, val colour: AodClockColour, onChosen: () -> Unit) {
        private val disc = Disc(context, when (colour) {
            AodClockColour.STOCK -> null
            AodClockColour.WHITE -> Color.WHITE
            AodClockColour.LOCK_SCREEN -> context.getColor(android.R.color.system_accent1_200)
            AodClockColour.ACCENT -> context.getColor(android.R.color.system_accent1_100)
        })
        val view: LinearLayout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            val size = PickerRows.dp(context, DISC_DP)
            addView(disc, LinearLayout.LayoutParams(size, size))
            addView(TextView(context).apply {
                text = colour.title
                gravity = Gravity.CENTER
                setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small)
                rows.paint(this, "colorOnSurface", ::setTextColor)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = PickerRows.dp(context, TILE_GAP_DP) / 2
            })
            isClickable = true
            contentDescription = colour.title
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                onChosen()
            }
        }

        init {
            rows.paint(disc, "colorPrimary") { disc.ringColour = it }
            rows.paint(disc, "colorOnSurfaceVariant") { disc.edgeColour = it }
        }

        fun select(selected: Boolean) {
            view.isSelected = selected
            disc.select(selected)
        }
    }

    /**
     * A disc of [fill], or for SystemUI's own colour half white, half grey as its always-on clock is between the
     * two; a ring grows round it while chosen.
     */
    @SuppressLint("ViewConstructor")
    private class Disc(context: Context, private val fill: Int?) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val density = resources.displayMetrics.density
        private var ring = 0f
        private var animator: ValueAnimator? = null
        var ringColour = Color.WHITE
            set(value) { field = value; invalidate() }
        var edgeColour = Color.GRAY
            set(value) { field = value; invalidate() }

        fun select(selected: Boolean) {
            val target = if (selected) 1f else 0f
            if (target == ring && animator?.isRunning != true) return
            animator?.cancel()
            animator = ValueAnimator.ofFloat(ring, target).apply {
                duration = RING_MS
                interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
                addUpdateListener { ring = it.animatedValue as Float; invalidate() }
                start()
            }
        }

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            val outer = minOf(cx, cy)
            val inner = outer - (RING_DP + RING_GAP_DP) * density * (0.5f + ring / 2)
            paint.style = Paint.Style.FILL
            if (fill != null) {
                paint.color = fill
                canvas.drawCircle(cx, cy, inner, paint)
            } else {
                paint.color = Color.WHITE
                canvas.drawArc(cx - inner, cy - inner, cx + inner, cy + inner, 90f, 180f, true, paint)
                paint.color = Color.GRAY
                canvas.drawArc(cx - inner, cy - inner, cx + inner, cy + inner, 270f, 180f, true, paint)
            }
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = density
            paint.color = edgeColour
            canvas.drawCircle(cx, cy, inner, paint)
            if (ring > 0f) {
                paint.strokeWidth = RING_DP * density
                paint.color = ringColour
                paint.alpha = (ring * OPAQUE).toInt()
                canvas.drawCircle(cx, cy, outer - paint.strokeWidth / 2, paint)
            }
        }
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
        private const val CLOCK_TITLE = "Clock colour"
        private const val BATTERY_TITLE = "When battery is low"
        private const val IOS_PLACE_TITLE = "iOS clock position"
        private const val GLANCE_PLACE_TITLE = "At a Glance beside it"
        private const val NORMAL = "Normal"
        private const val LOW_BATTERY = "Low battery"
        private const val CAPTION_OFF = "Wallpaper off: only the clock, on black. Turn it on at the top."
        private const val CAPTION_SUBJECT = "The subject is outlined roughly here; the phone cuts it out exactly"

        /** The preview's height as a share of the screen's: as tall as Wallpaper & style's own previews. */
        private const val PREVIEW_SHARE = 0.5f
        private const val HEADER_PADDING_DP = 12f
        private const val SEGMENT_PADDING_DP = 8f
        private const val SEGMENT_INSET_DP = 3f
        private const val SEGMENT_CORNER_DP = 20f
        private const val TILE_WIDTH_DP = 84f
        private const val TILE_HEIGHT_DP = 112f
        private const val TILE_CORNER_DP = 20f
        private const val TILE_GAP_DP = 8f
        private const val RING_DP = 2.5f
        private const val RING_GAP_DP = 3f
        private const val DISC_DP = 52f
        private const val RING_MS = 240L
        private const val OPAQUE = 255f
        private const val GAP_DP = 8f

        /** What the Lock screen list says of the always-on display: "Wallpaper · Dots", or that it shows none. */
        fun summary(context: Context): String =
            AodWallpaperStyle.chosen(context.contentResolver, StockAodWallpaper.supported(context))?.let { "Wallpaper · ${it.title}" } ?: "Wallpaper off"
    }
}
