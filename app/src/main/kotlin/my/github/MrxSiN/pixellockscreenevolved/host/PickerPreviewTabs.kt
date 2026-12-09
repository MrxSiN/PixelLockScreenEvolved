package my.github.MrxSiN.pixellockscreenevolved.host

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/**
 * A row of [labels] over a page's pinned preview, one selected, as Wallpaper & style labels its own previews
 * ("Lock screen", "Home screen"): the selected label in the page's text colour, the others muted, the colour easing
 * between them. What the preview shows, such as the lock screen or the always-on display; [onSelected] hears the
 * one tapped.
 */
internal class PickerPreviewTabs(
    context: Context,
    rows: PickerRows,
    labels: List<String>,
    private val onSelected: (Int) -> Unit,
) {
    var selected = 0
        private set
    private var on = 0
    private var off = 0
    private val tabs = labels.mapIndexed { index, label ->
        TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            maxLines = 1
            setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_SP)
            typeface = Typeface.create(Typeface.DEFAULT, MEDIUM, false)
            val h = PickerRows.dp(context, PADDING_DP)
            setPadding(h, 0, h, 0)
            isClickable = true
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                select(index)
            }
        }
    }
    val view: LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        tabs.forEach { addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)) }
    }

    init {
        rows.paint(view, "colorOnSurface") { on = it; paint() }
        rows.paint(view, "colorOnSurfaceVariant") { off = it; paint() }
    }

    fun select(index: Int) {
        if (selected == index) return
        val before = selected
        selected = index
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = FADE_MS
            addUpdateListener {
                val t = it.animatedFraction
                tabs[before].setTextColor(EVALUATOR.evaluate(t, on, off) as Int)
                tabs[index].setTextColor(EVALUATOR.evaluate(t, off, on) as Int)
            }
        }.start()
        tabs.forEachIndexed { i, tab -> tab.isSelected = i == index }
        onSelected(index)
    }

    private fun paint() = tabs.forEachIndexed { index, tab ->
        tab.setTextColor(if (index == selected) on else off)
        tab.isSelected = index == selected
    }

    companion object {
        /** How tall the row stands over the preview. */
        const val HEIGHT_DP = 48f
        private const val TEXT_SP = 16f
        private const val MEDIUM = 500
        private const val PADDING_DP = 16f
        private const val FADE_MS = 150L
        private val EVALUATOR = ArgbEvaluator()
    }
}
