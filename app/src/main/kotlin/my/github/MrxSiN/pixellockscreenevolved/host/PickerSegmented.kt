package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/**
 * A column of a few [labels] at the end of a page's preview ([PickerPage.pinPreview]), each no wider than [maxWidth],
 * one selected, as Material's segmented buttons: what the preview shows, such as the lock screen or the always-on
 * display. [onSelected] hears the one tapped.
 */
internal class PickerSegmented(
    context: Context,
    rows: PickerRows,
    labels: List<String>,
    maxWidth: Int = PickerPage.besideWidth(context),
    private val onSelected: (Int) -> Unit,
) {
    var selected = 0
        private set
    private var on = Color.WHITE
    private var onText = Color.BLACK
    private var off = Color.TRANSPARENT
    private var offText = Color.GRAY
    private val segments = labels.mapIndexed { index, label ->
        TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            this.maxWidth = maxWidth
            // Whole words to a line: a narrow column split "Always-on" mid-word.
            breakStrategy = android.text.Layout.BREAK_STRATEGY_BALANCED
            hyphenationFrequency = android.text.Layout.HYPHENATION_FREQUENCY_NONE
            setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small)
            val h = PickerRows.dp(context, PADDING_DP)
            setPadding(h, h, h, h)
            background = GradientDrawable().apply { cornerRadius = PickerRows.dp(context, CORNER_DP).toFloat() }
            isClickable = true
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                select(index)
            }
        }
    }
    val view: LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        val h = PickerRows.dp(context, INSET_DP)
        setPadding(h, h, h, h)
        background = GradientDrawable().apply { cornerRadius = PickerRows.dp(context, CORNER_DP + INSET_DP).toFloat() }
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

    private companion object {
        const val PADDING_DP = 8f
        const val INSET_DP = 3f
        const val CORNER_DP = 20f
    }
}
