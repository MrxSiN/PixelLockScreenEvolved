package my.github.MrxSiN.pixellockscreenevolved.clock.parts

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable

/**
 * The small picture Wallpaper & style lists a clock style with, drawn by the
 * style ([sketch]) in one colour.
 *
 * It follows the tint the picker gives it, and otherwise the picker's light or
 * dark theme, so it reads like the vector thumbnails beside it.
 */
class ClockThumbnail(
    context: Context,
    /** Draws the style into [box] of the canvas with [paint], whose colour is the thumbnail's. */
    private val sketch: (canvas: Canvas, box: Rect, paint: Paint) -> Unit,
) : Drawable() {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = FlexCut.typeface
        color = themeColor(context)
    }

    private var tint: ColorStateList? = null

    override fun draw(canvas: Canvas) {
        if (bounds.isEmpty) return
        val color = paint.color
        val alpha = paint.alpha
        val filter = paint.colorFilter
        paint.reset()
        paint.isAntiAlias = true
        paint.typeface = FlexCut.typeface
        paint.color = color
        paint.alpha = alpha
        paint.colorFilter = filter
        sketch(canvas, bounds, paint)
    }

    override fun setTintList(tint: ColorStateList?) {
        this.tint = tint
        applyTint()
    }

    override fun onStateChange(state: IntArray): Boolean = applyTint()

    override fun isStateful(): Boolean = tint?.isStateful == true

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    override fun getIntrinsicWidth(): Int = INTRINSIC_SIZE_PX

    override fun getIntrinsicHeight(): Int = INTRINSIC_SIZE_PX

    private fun applyTint(): Boolean {
        val color = tint?.getColorForState(state, paint.color) ?: return false
        if (color == paint.color) return false
        paint.color = color
        invalidateSelf()
        return true
    }

    companion object {
        /** The time every thumbnail shows. */
        const val SAMPLE_HOUR = "9"
        const val SAMPLE_MINUTE = "41"
        const val SAMPLE_TIME = "$SAMPLE_HOUR:$SAMPLE_MINUTE"

        private const val INTRINSIC_SIZE_PX = 256

        private fun themeColor(context: Context): Int {
            val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            return if (night == Configuration.UI_MODE_NIGHT_YES) Color.WHITE else Color.BLACK
        }

        /**
         * Writes [lines] in [cut], stacked and centred in [box], as large as
         * [heightShare] of its height and [widthShare] of its width allow.
         */
        fun stacked(
            canvas: Canvas,
            box: Rect,
            paint: Paint,
            cut: FlexCut,
            lines: List<String>,
            heightShare: Float = 0.7f,
            widthShare: Float = 0.8f,
            lineGap: Float = 0.08f,
        ) {
            paint.fontVariationSettings = cut.settings
            paint.textSize = PROBE
            val digits = Rect().also { paint.getTextBounds("0123456789", 0, 10, it) }
            val lineHeight = digits.height() / PROBE
            val widest = lines.maxOf { paint.measureText(it) } / PROBE
            val totalPerSize = lineHeight * (lines.size + lineGap * (lines.size - 1))
            paint.textSize = minOf(box.height() * heightShare / totalPerSize, box.width() * widthShare / widest)
            val step = lineHeight * paint.textSize * (1f + lineGap)
            var top = box.exactCenterY() - lineHeight * paint.textSize * (lines.size + lineGap * (lines.size - 1)) / 2
            lines.forEach { line ->
                val left = box.exactCenterX() - paint.measureText(line) / 2
                canvas.drawText(line, left, top - digits.top / PROBE * paint.textSize, paint)
                top += step
            }
        }

        /**
         * Writes [lines] in [cut] as one block centred in [box], each line at
         * the text size that runs it across the block's whole width, [lineGap]
         * of that width between them, as large as [heightShare] of the box's
         * height and [widthShare] of its width allow. Each line is placed by
         * the bounds of its own glyphs: letters and a slash stand taller or
         * lower than figures.
         */
        fun justified(
            canvas: Canvas,
            box: Rect,
            paint: Paint,
            cut: FlexCut,
            lines: List<String>,
            heightShare: Float,
            widthShare: Float,
            lineGap: Float,
        ) {
            paint.fontVariationSettings = cut.settings
            paint.textSize = PROBE
            val inks = lines.map { line -> Rect().also { paint.getTextBounds(line, 0, line.length, it) } }
            // How tall the block is for each pixel of its width.
            var tall = lineGap * (lines.size - 1)
            inks.forEach { tall += it.height().toFloat() / it.width() }
            val width = minOf(box.width() * widthShare, box.height() * heightShare / tall)
            val left = box.exactCenterX() - width / 2
            var top = box.exactCenterY() - width * tall / 2
            lines.zip(inks).forEach { (line, ink) ->
                val scale = width / ink.width()
                paint.textSize = PROBE * scale
                canvas.drawText(line, left - ink.left * scale, top - ink.top * scale, paint)
                top += ink.height() * scale + width * lineGap
            }
        }

        private const val PROBE = 100f
    }
}
