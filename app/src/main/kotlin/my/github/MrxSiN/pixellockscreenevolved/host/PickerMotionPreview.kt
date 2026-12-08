package my.github.MrxSiN.pixellockscreenevolved.host

import android.annotation.SuppressLint
import android.app.WallpaperManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewOutlineProvider

/**
 * The Depth effect page's live preview of the tilt: the lock screen photo with a time over it, moved as the
 * lock screen moves its clock ([MotionParallax]), at the strength and the depth chosen, as the phone in hand
 * tilts. The photo's own layers are SystemUI's alone, so here the photo stands still. It follows the sensor
 * only while shown and while the tilt motion is on.
 */
@SuppressLint("ViewConstructor")
internal class PickerMotionPreview(context: Context) : View(context) {

    private val density = resources.displayMetrics.density
    private var photo: Drawable? = null
    var plane = DepthClockPlane.BEHIND_SUBJECT
        set(value) {
            field = value
            invalidate()
        }

    private val time = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.create("google-sans-flex-clock", Typeface.NORMAL), TIME_WEIGHT, false)
        setShadowLayer(SHADOW_DP * density, 0f, 0f, SHADOW)
    }

    init {
        setBackgroundColor(Color.BLACK)
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, CORNER_DP * density)
        }
        contentDescription = DESCRIPTION
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // The lock screen's own photo, or the home screen's where it shares it.
        photo = runCatching {
            val wallpapers = WallpaperManager.getInstance(context)
            wallpapers.getDrawable(WallpaperManager.FLAG_LOCK) ?: wallpapers.getDrawable(WallpaperManager.FLAG_SYSTEM)
        }.getOrNull()
    }

    override fun onDetachedFromWindow() {
        photo = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val moving = MotionParallax.ask(this)
        val depth = DepthPlanes.clock(plane)
        val dx = if (moving) MotionParallax.shiftX(depth, density) else 0f
        val dy = if (moving) MotionParallax.shiftY(depth, density) else 0f
        photo?.let { picture ->
            // Cropped to fill, as the lock screen fills the screen with it.
            val scale = maxOf(width.toFloat() / picture.intrinsicWidth.coerceAtLeast(1), height.toFloat() / picture.intrinsicHeight.coerceAtLeast(1))
            val w = (picture.intrinsicWidth * scale).toInt()
            val h = (picture.intrinsicHeight * scale).toInt()
            picture.setBounds((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
            picture.draw(canvas)
        }
        time.textSize = height * TIME_SHARE
        canvas.drawText(TIME, width / 2f + dx, height * TIME_BASELINE + dy, time)
    }

    private companion object {
        const val DESCRIPTION = "Preview of the tilt motion"
        const val TIME = "12:30"
        const val TIME_SHARE = 0.32f
        const val TIME_BASELINE = 0.48f
        const val TIME_WEIGHT = 500
        const val CORNER_DP = 24f
        const val SHADOW_DP = 6f
        const val SHADOW = 0x66000000
    }
}
