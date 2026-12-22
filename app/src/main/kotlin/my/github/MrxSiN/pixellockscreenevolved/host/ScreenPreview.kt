package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout

import kotlin.math.roundToInt

/**
 * The lock screen in miniature, as Wallpaper & style previews it: a card of the screen's proportions and rounded
 * corners, as tall as it is given, with the person's lock screen wallpaper ([PickerAodWallpaper]) under SystemUI's own
 * lock screen preview ([PickerPreviewSurface]), so the clock, At a Glance and this module's effects on them are drawn
 * by SystemUI exactly as on the lock screen. Where [dozing], SystemUI draws it as the always-on display; where
 * [depth], the subject stands in front of its clock and the clock follows the phone's tilt, as on the lock screen.
 *
 * A subclass draws something else under SystemUI's preview ([drawScreen]), in the phone's own pixels; one that is not
 * [live] asks SystemUI for nothing and draws the whole screen itself.
 */
internal open class ScreenPreview(context: Context, dozing: Boolean, depth: Boolean = false, live: Boolean = true) : FrameLayout(context) {

    private val metrics = context.resources.displayMetrics
    protected val screenWidth = minOf(metrics.widthPixels, metrics.heightPixels).toFloat()
    protected val screenHeight = maxOf(metrics.widthPixels, metrics.heightPixels).toFloat()

    /** The screen-shaped wallpaper, once read. */
    protected var photo: Bitmap? = null
        private set
    private var placed: Shader? = null
    private val photoPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    private val frame = RectF()
    private val clip = Path()
    private val black = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    protected val screenCorner = runCatching {
        context.display?.getRoundedCorner(android.view.RoundedCorner.POSITION_TOP_LEFT)?.radius?.toFloat()
    }.getOrNull()?.takeIf { it > 0f } ?: DEFAULT_CORNER_DP * metrics.density
    private var corner = 0f
    private var scale = 0f

    /** Whether SystemUI gave no preview, so a subclass draws a stand-in. */
    protected var surfaceFailed = false
        private set

    private val surface = if (!live) null else PickerPreviewSurface(context, dozing, depth) {
        surfaceFailed = true
        invalidate()
    }.apply {
        outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: View, outline: android.graphics.Outline) =
                outline.setRoundRect(0, 0, view.width, view.height, corner)
        }
        clipToOutline = true
    }

    init {
        setWillNotDraw(false)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        surface?.let(::addView)
        PickerAodWallpaper.read(context) { read ->
            photo = read
            placed = null
            onPhoto()
            invalidate()
        }
    }

    /** Asks SystemUI for its preview again, for a setting it reads only as it builds one. */
    fun reload() {
        surface?.reload()
    }

    /** Whether SystemUI's preview shows the small clock, as the lock screen does while media plays. */
    var smallClock: Boolean
        get() = surface?.smallClock == true
        set(value) {
            surface?.smallClock = value
        }

    /** Told once the wallpaper is read. */
    protected open fun onPhoto() = Unit

    /** A preview, not a control: touches stay off SystemUI's surface. */
    override fun onInterceptTouchEvent(event: MotionEvent): Boolean = true

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // As tall as given, as wide as the screen's proportions make that.
        val height = MeasureSpec.getSize(heightMeasureSpec)
        val width = (height * screenWidth / screenHeight).roundToInt()
        setMeasuredDimension(resolveSize(width, widthMeasureSpec), height)
        surface?.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        // SystemUI's preview covers the screen's card exactly.
        val surface = surface ?: return
        val x = (right - left - surface.measuredWidth) / 2
        surface.layout(x, 0, x + surface.measuredWidth, surface.measuredHeight)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // The screen's card, its scale and its rounded outline, worked out once per size rather than per frame.
        val frameWidth = h * screenWidth / screenHeight
        val left = (w - frameWidth) / 2f
        frame.set(left, 0f, left + frameWidth, h.toFloat())
        scale = h / screenHeight
        corner = screenCorner * scale
        clip.reset()
        clip.addRoundRect(frame, corner, corner, Path.Direction.CW)
        surface?.invalidateOutline()
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (scale <= 0f) return
        canvas.save()
        canvas.clipPath(clip)
        canvas.drawRect(frame, black)
        canvas.translate(frame.left, frame.top)
        canvas.scale(scale, scale)
        drawScreen(canvas)
        canvas.restore()
        super.dispatchDraw(canvas)
    }

    /** Draws what lies under SystemUI's preview, over a screen of [screenWidth] by [screenHeight]: the wallpaper. */
    protected open fun drawScreen(canvas: Canvas) {
        val picture = photo ?: return
        photoPaint.shader = placed ?: PickerAodWallpaper.shader(picture, screenWidth, screenHeight).also { placed = it }
        canvas.drawRect(0f, 0f, screenWidth, screenHeight, photoPaint)
    }

    private companion object {
        const val DEFAULT_CORNER_DP = 40f
    }
}
