package my.github.MrxSiN.pixellockscreenevolved.host

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.PathInterpolator
import android.widget.LinearLayout

import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The Always-on display page's Dot size ([AodDotDensity]): the person's own wallpaper drawn as the
 * always-on display will draw it, at the dot size chosen and at the size it will be on screen, over
 * a stepped slider that previews each stop as it is dragged across and keeps it once let go. Shown
 * only while the wallpaper is drawn as dots.
 */
internal class PickerDotDensity(private val rows: PickerRows) {

    /** The section's views, to show or hide as the appearance changes. */
    class Section(private val views: List<View>) {
        fun show(shown: Boolean) {
            val visibility = if (shown) View.VISIBLE else View.GONE
            views.forEach { it.visibility = visibility }
        }
    }

    /** Adds the section to [content] and keeps it in step with the setting while [page] is open. */
    fun add(context: Context, page: PickerPage, content: ViewGroup): Section {
        val resolver = context.contentResolver
        val preview = DotPreview(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, PickerRows.dp(context, PREVIEW_HEIGHT_DP))
        }
        val sliderCard = StepSliderCard(rows, context, TITLE, AodDotDensity.labels, FINE_END, BOLD_END, AodDotDensity.get(resolver), top = preview)
        val slider = sliderCard.slider
        val card = sliderCard.view

        fun show(stop: Int, animate: Boolean) {
            sliderCard.show(stop)
            preview.showCell(AodDotDensity.cellDp(stop), animate)
        }
        // The preview follows every stop the finger crosses; the setting, and so the always-on display, the one let go on.
        slider.onStop = { stop -> show(stop, animate = true) }
        slider.onChosen = { stop -> AodDotDensity.put(resolver, stop) }
        show(slider.stop, animate = false)
        page.keep(AodDotDensity.observe(resolver) {
            val stored = AodDotDensity.get(resolver)
            if (!slider.isDragging && stored != slider.stop) {
                slider.moveTo(stored, animate = true)
                show(stored, animate = true)
            }
        })
        loadWallpaper(context, preview)

        val sectionTitle = rows.sectionTitle(context, SECTION_TITLE)
        content.addView(sectionTitle)
        content.addView(card)
        return Section(listOf(sectionTitle, card))
    }

    /** Hands [preview] the lock screen's wallpaper, or the home screen's where the lock screen has none of its own, read off the main thread. */
    private fun loadWallpaper(context: Context, preview: DotPreview) {
        Thread {
            val photo = runCatching {
                val wallpapers = WallpaperManager.getInstance(context)
                val drawable = wallpapers.getDrawable(WallpaperManager.FLAG_LOCK) ?: wallpapers.getDrawable(WallpaperManager.FLAG_SYSTEM)
                drawable?.let { small(it, context.resources.displayMetrics.widthPixels) }
            }.getOrNull()
            if (photo != null) preview.post { preview.photo = photo }
        }.apply { isDaemon = true }.start()
    }

    /** [drawable] as a bitmap [width] wide, its own proportions kept. */
    private fun small(drawable: Drawable, width: Int): Bitmap? {
        val w = drawable.intrinsicWidth
        val h = drawable.intrinsicHeight
        if (w <= 0 || h <= 0) return null
        val height = (h.toFloat() * width / w).roundToInt().coerceAtLeast(1)
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bitmap ->
            drawable.setBounds(0, 0, width, height)
            drawable.draw(Canvas(bitmap))
        }
    }

    /**
     * The always-on display's dots over the wallpaper, in a rounded black frame as the screen is at
     * night: the photo spread across the frame's width as it spreads across the screen, so the dots
     * are drawn at the size they will be, a little above its middle, where faces usually are. Before
     * the wallpaper is read, and where it cannot be, a soft glow stands in for it.
     */
    @SuppressLint("ViewConstructor")
    private class DotPreview(context: Context) : View(context) {
        private val renderer = AodWallpaperPaint(context.resources)
        private val placing = Matrix()
        private var cellAnimator: ValueAnimator? = null
        private val ease = PathInterpolator(0.2f, 0f, 0f, 1f)

        var photo: Bitmap? = null
            set(value) {
                field = value
                placedFor = 0f
                alpha = 0.4f
                animate().alpha(1f).setDuration(FADE_MS).start()
                invalidate()
            }

        init {
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) =
                    outline.setRoundRect(0, 0, view.width, view.height, CORNER_DP * resources.displayMetrics.density)
            }
            clipToOutline = true
            setBackgroundColor(Color.BLACK)
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        /** Draws the dots at [cellDp], easing their size there where [animate]. */
        fun showCell(cellDp: Float, animate: Boolean) {
            cellAnimator?.cancel()
            if (!animate || !ValueAnimator.areAnimatorsEnabled()) {
                renderer.cellDp = cellDp
                invalidate()
                return
            }
            cellAnimator = ValueAnimator.ofFloat(renderer.cellDp, cellDp).apply {
                duration = RESIZE_MS
                interpolator = ease
                addUpdateListener {
                    renderer.cellDp = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            renderer.preview(canvas, source(w, h), w, h)
        }

        /** The photo placed for the frame, kept while the frame keeps its size, so a frame of the resizing allocates none. */
        private var placed: Shader? = null
        private var placedFor = 0f

        private fun source(w: Float, h: Float): Shader {
            if (placedFor == w * h) placed?.let { return it }
            placedFor = w * h
            return place(w, h).also { placed = it }
        }

        private fun place(w: Float, h: Float): Shader {
            val picture = photo ?: return RadialGradient(w / 2f, h / 2f, max(w, h) * 0.6f, Color.WHITE, Color.BLACK, Shader.TileMode.CLAMP)
            val scale = max(w / picture.width, h / picture.height)
            placing.setScale(scale, scale)
            val top = (picture.height * scale * FOCUS - h / 2f).coerceIn(0f, max(0f, picture.height * scale - h))
            placing.postTranslate((w - picture.width * scale) / 2f, -top)
            return BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(placing) }
        }

        private companion object {
            const val CORNER_DP = 20f
            const val FADE_MS = 300L
            const val RESIZE_MS = 260L

            /** Where in the photo, from its top, the frame is centred. */
            const val FOCUS = 0.4f
        }
    }

    private companion object {
        const val SECTION_TITLE = "Dots"
        const val TITLE = "Dot size"
        const val FINE_END = "More detail"
        const val BOLD_END = "Bolder dots"
        const val PREVIEW_HEIGHT_DP = 168f
    }
}
