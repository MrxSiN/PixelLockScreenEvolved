package my.github.MrxSiN.pixellockscreenevolved.host

import android.app.Activity
import android.app.AlertDialog
import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView

import my.github.MrxSiN.pixellockscreenevolved.clock.ClockStyle
import my.github.MrxSiN.pixellockscreenevolved.clock.ios.IosClockFont
import my.github.MrxSiN.pixellockscreenevolved.core.Logger
import my.github.MrxSiN.pixellockscreenevolved.font.ClockFontContract

/**
 * The clock sheet's Custom tab ([ClockSheetTab.CUSTOM]), for every one of this module's clocks that sets its time in
 * a font ([ClockStyle.isTypeable]): a Font row, the sheet's own switch row with its switch hidden, which offers to
 * import any TTF or OTF font in the module's app ([ClockFontContract]), to go back to the clock's own, or to reset the
 * type; then one of the sheet's own sliders per choice ([ClockTypeSettings]), each naming its stop beside its label,
 * those a style cannot draw ([ClockStyle.takesTypeEffects]: outline, gradient, alignment) left out for it. They scroll
 * within a band of the sheet, so the preview keeps its room. A choice applies at once, the preview and the lock screen
 * with it, and wins over what the other tabs set: a weight chosen here, say, over the Style tab's width preset.
 * A style that sets no font (Dot) says so instead.
 */
internal class PickerClockTypeRows(
    private val sheet: View,
    private val sliders: PickerSliderApi,
    presetSlider: View,
    private val logger: Logger,
) {

    private val context = sheet.context
    private val resolver = context.contentResolver
    private val module = IosClockFont.modulePackage
    private var fontRow: android.widget.TextView? = null

    private val knobs = ClockTypeSettings.steps.map { Knob(it.title, it.labels, it::get, it::put, it.setting, effect = false) } +
        ClockTypeSettings.choices.map { Knob(it.title, it.labels, it::stop, it::putStop, it.setting, effect = true) }

    /** One choice as a slider: its [title], the name of each stop, how its stop is read and stored, and whether it is an [effect]. */
    private class Knob(
        val title: String,
        val labels: List<String>,
        val get: (android.content.ContentResolver) -> Int,
        val put: (android.content.ContentResolver, Int) -> Unit,
        val setting: SecureIntSetting,
        val effect: Boolean,
    )

    /** The sliders of the effects ([Knob.effect]), shown only for a style that draws them. */
    private val effectRows = mutableListOf<View>()
    private var column: LinearLayout? = null
    /** Said in place of every row for a style that sets no font. */
    private var none: View? = null

    private val observations = mutableListOf<AutoCloseable>()

    val view: View? = build(presetSlider)

    private fun build(presetSlider: View): View? {
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        this.column = column
        PickerSwitchRow.inflate(sheet, FONT_TITLE, OWN_FONT)?.let { (row, toggle, description) ->
            toggle.visibility = View.GONE
            row.setOnClickListener { offerFonts() }
            fontRow = description
            column.addView(row)
        }
        for (knob in knobs) {
            val (row, label, slider) = PickerClockSliders.sliderRow(sheet, knob.title) ?: continue
            fun show(stop: Int) {
                label.text = "${knob.title}  ${knob.labels[stop]}"
                slider.stateDescription = knob.labels[stop]
            }
            val stop = knob.get(resolver)
            sliders.configure(slider, 0f, (knob.labels.size - 1).toFloat(), 1f, stop.toFloat())
            show(stop)
            sliders.onValueChange(slider) { value, fromUser ->
                show(value.toInt())
                if (fromUser) knob.put(resolver, value.toInt())
            }
            PickerClockSliders.followColours(sliders, presetSlider, slider)
            // A reset, here or elsewhere, moves the slider back.
            observations += knob.setting.observe(resolver) {
                val stored = knob.get(resolver)
                sliders.configure(slider, 0f, (knob.labels.size - 1).toFloat(), 1f, stored.toFloat())
                show(stored)
            }
            column.addView(row)
            if (knob.effect) effectRows += row
        }
        // The import is a screen of its own: as it closes, the picker's activity resumes and the font chosen is read.
        // What this sheet follows ends with the activity, not as the sheet is detached, which it is while covered.
        activityOf(context)?.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(resumed: Activity) = followFont()
            override fun onActivityDestroyed(destroyed: Activity) {
                destroyed.unregisterActivityLifecycleCallbacks(this)
                observations.forEach { it.close() }
            }
            override fun onActivityCreated(created: Activity, state: Bundle?) = Unit
            override fun onActivityStarted(started: Activity) = Unit
            override fun onActivityPaused(paused: Activity) = Unit
            override fun onActivityStopped(stopped: Activity) = Unit
            override fun onActivitySaveInstanceState(saved: Activity, state: Bundle) = Unit
        })
        followFont()
        none = PickerSwitchRow.inflate(sheet, NO_FONT_TITLE, NO_FONT)?.let { (row, toggle) ->
            toggle.visibility = View.GONE
            row.isClickable = false
            row.visibility = View.GONE
            column.addView(row)
            row
        }
        return ScrollView(context).apply {
            isVerticalScrollBarEnabled = true
            addView(column)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, PickerRows.dp(context, BAND_DP))
        }
    }

    /** Shows the rows [style], the clock previewed, can take: none but a word for one that sets no font. */
    fun showFor(style: ClockStyle?) {
        val column = column ?: return
        val typeable = style?.isTypeable == true
        for (i in 0 until column.childCount) {
            val row = column.getChildAt(i)
            val shown = when {
                row === none -> !typeable
                row in effectRows -> typeable && style?.takesTypeEffects == true
                else -> typeable
            }
            row.visibility = if (shown) View.VISIBLE else View.GONE
        }
    }

    /** The imported font's name and stamp, or null while there is none. */
    private fun imported(): Pair<String, Int>? = module?.let {
        runCatching {
            resolver.query(ClockFontContract.uri(it), null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) to cursor.getInt(1) else null
            }
        }.onFailure { error -> logger.warn("Could not reach the imported clock font", error) }.getOrNull()
    }

    /**
     * Tells the hosts which font is imported now ([ClockTypeSettings.FONT]), as the module's app says where Wallpaper &
     * style can reach it: only just after the import, which it opened for a result and so may see the app. Names it
     * on the Font row.
     */
    private fun followFont() {
        imported()?.let { (name, stamp) ->
            if (stamp != ClockTypeSettings.FONT.get(resolver)) ClockTypeSettings.chooseFont(resolver, stamp, name)
        }
        fontRow?.text = ClockTypeSettings.fontName(resolver) ?: OWN_FONT
    }

    private fun offerFonts() {
        val actions = listOfNotNull(
            IMPORT to ::importFont,
            ClockTypeSettings.fontName(resolver)?.let { OWN to ::forgetFont },
            RESET to { ClockTypeSettings.looks.forEach { it.clear(resolver) } },
        )
        AlertDialog.Builder(context)
            .setTitle(FONT_TITLE)
            .setItems(actions.map { it.first }.toTypedArray()) { _, which -> actions[which].second() }
            .show()
    }

    private fun importFont() {
        val module = module ?: return
        val open = Intent().setClassName(module, ClockFontContract.IMPORT_ACTIVITY)
        // For a result: answering it lets Wallpaper & style, which cannot otherwise see the module's app, read the font.
        runCatching { activityOf(context)?.startActivityForResult(open, IMPORT_REQUEST) ?: context.startActivity(open) }
            .onFailure { logger.warn("Could not open the font import", it) }
    }

    /** Goes back to the clock's own font: every host drops its copy as the setting says none ([ClockTypeLook]). */
    private fun forgetFont() {
        ClockTypeSettings.chooseFont(resolver, 0, null)
        // The app's own copy goes too, where Wallpaper & style can still reach it; unused, it would only take room.
        module?.let { runCatching { resolver.call(ClockFontContract.uri(it), ClockFontContract.CLEAR, null, null) } }
        followFont()
    }

    private companion object {
        const val FONT_TITLE = "Font"
        const val NO_FONT_TITLE = "No font to choose"
        const val NO_FONT = "This clock draws its time in dots, not in a font"
        const val OWN_FONT = "The clock's own. Tap to import a TTF or OTF file"
        const val IMPORT = "Import a font file"
        const val OWN = "Use the clock's own font"
        const val RESET = "Reset weight, shape and look"

        /** How tall the band of rows is; past it they scroll. */
        const val BAND_DP = 240f

        /** Unique within the picker's activity, which ignores the result; only its answering matters. */
        const val IMPORT_REQUEST = 0x504c5345
    }
}
