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
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.icu.text.DateFormat
import android.icu.text.DisplayContext
import android.view.View
import android.view.animation.PathInterpolator

import java.util.Date
import java.util.Locale

import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The person's lock screen wallpaper (the home screen's where the lock screen has none of its own) as the lock screen
 * shows it: its crop for the screen ([LockWallpaperApi.crop]) filling a screen-shaped picture at [SHARE] of the
 * screen's size, read once off the main thread for the Always-on display page's previews. Each caller hears it once
 * it is read.
 */
internal object PickerAodWallpaper {

    /** The picture's share of the screen's width and height; the previews draw it at most this sharp. */
    const val SHARE = 0.5f

    private var screen: Bitmap? = null
    private var reading = false
    private val waiting = mutableListOf<(Bitmap) -> Unit>()

    /** Hands [onRead] the screen-shaped picture on the main thread, now if it is read already. */
    fun read(context: Context, onRead: (Bitmap) -> Unit) {
        screen?.let { return onRead(it) }
        waiting += onRead
        if (reading) return
        reading = true
        val app = context.applicationContext ?: context
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        Thread {
            val read = runCatching { place(app) }.getOrNull()
            main.post {
                reading = false
                if (read != null) {
                    screen = read
                    waiting.forEach { it(read) }
                }
                waiting.clear()
            }
        }.apply { isDaemon = true }.start()
    }

    private fun place(context: Context): Bitmap? {
        val wallpapers = WallpaperManager.getInstance(context)
        val lock = wallpapers.getDrawable(WallpaperManager.FLAG_LOCK)
        val which = if (lock != null) WallpaperManager.FLAG_LOCK else WallpaperManager.FLAG_SYSTEM
        val drawable = lock ?: wallpapers.getDrawable(WallpaperManager.FLAG_SYSTEM) ?: return null
        val w = drawable.intrinsicWidth
        val h = drawable.intrinsicHeight
        if (w <= 0 || h <= 0) return null
        val metrics = context.resources.displayMetrics
        val screenWidth = minOf(metrics.widthPixels, metrics.heightPixels)
        val screenHeight = maxOf(metrics.widthPixels, metrics.heightPixels)
        val crop = LockWallpaperApi.crop(context, which, screenWidth, screenHeight)?.takeIf { !it.isEmpty } ?: android.graphics.Rect(0, 0, w, h)
        val outWidth = (screenWidth * SHARE).roundToInt()
        val outHeight = (screenHeight * SHARE).roundToInt()
        // The crop fills the screen's height or width, as the lock screen shows it: a crop wider than the screen
        // holds the room the home screen scrolls across, and the lock screen shows its start, as the home screen's
        // first page does; the crop's height is centred.
        val scale = max(outWidth.toFloat() / crop.width(), outHeight.toFloat() / crop.height())
        return Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888).also { bitmap ->
            Canvas(bitmap).apply {
                translate(0f, outHeight / 2f)
                scale(scale, scale)
                translate(-crop.left.toFloat(), -crop.exactCenterY())
                drawable.setBounds(0, 0, w, h)
                (drawable as? android.graphics.drawable.BitmapDrawable)?.paint?.isFilterBitmap = true
                drawable.draw(this)
            }
        }
    }

    /** A shader of [picture] over a screen of [screenWidth] by [screenHeight], moved by [dx], [dy]. */
    fun shader(picture: Bitmap, screenWidth: Float, screenHeight: Float, dx: Float = 0f, dy: Float = 0f): Shader =
        BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply {
                setScale(screenWidth / picture.width, screenHeight / picture.height)
                postTranslate(dx, dy)
            })
        }
}

/**
 * What the Always-on display page previews: everything the always-on display draws from the page's settings, and
 * whether the battery is previewed as low.
 */
internal data class AodPreviewState(
    val wallpaper: Boolean,
    val style: AodWallpaperStyle,
    val brightness: Float,
    val cellDp: Float,
    val subjectOnly: Boolean,
    val lowBattery: AodLowBattery,
    val batteryLow: Boolean,
) {
    /** The look drawn, the battery taken into account as the always-on display does ([AodLook.of]). */
    val look: AodLook get() = AodLook.of(style.takeIf { wallpaper }, brightness, subjectOnly, batteryLow, lowBattery)
}

/**
 * The always-on display in miniature, at the top of its page: the lock screen's [ScreenPreview], which SystemUI
 * draws dozing, over the wallpaper as the always-on display draws it, by its own shader at its real size and scaled
 * down with the screen. Every change to it eases in as the always-on display itself would show it: a new appearance
 * grows out of the photo from the middle of the screen; brightness, dot size and the subject ease to their new
 * values; the wallpaper fades away and back.
 *
 * Where SystemUI gives no preview, a thin time and date stand in. Where the subject is to be drawn alone, the picker
 * has no cut-out of it (the depth effect finds it in SystemUI), so a soft oval round the middle stands in.
 */
internal class AodScreenPreview(context: Context) : ScreenPreview(context, dozing = true) {

    private val renderer = AodWallpaperPaint(context.resources)
    private val metrics = context.resources.displayMetrics
    private val density = metrics.density
    private val ease = PathInterpolator(0.2f, 0f, 0f, 1f)

    private var placed: Shader? = null
    private var fallback: Shader? = null
    private var subject: Shader? = null

    private var state: AodPreviewState? = null

    // What is drawn now, on its way to [state].
    private var shownStyle = AodWallpaperStyle.COLOUR
    private var progress = 1f
    private var brightness = AodBrightness.level(AodBrightness.default)
    private var subjectAmount = 0f
    private var wallpaperAmount = 1f
    private val animators = mutableMapOf<String, ValueAnimator>()

    private val time = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = CLOCK_STROKE_DP * density
        textSize = sp(CLOCK_SP)
        typeface = Typeface.create("google-sans-flex", Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
        color = Color.WHITE
    }
    private val date = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sp(DATE_SP)
        typeface = Typeface.create("google-sans-text", Typeface.NORMAL)
        textAlign = Paint.Align.CENTER
        color = Color.WHITE
    }
    private fun sp(value: Float) = android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, value, metrics)

    private val tick = Runnable {
        if (surfaceFailed) invalidate()
        scheduleTick()
    }

    override fun onPhoto() {
        placed = null
    }

    /** Shows [next], easing everything that changed. */
    fun show(next: AodPreviewState) {
        val previous = state
        state = next
        val look = next.look
        if (previous == null || !ValueAnimator.areAnimatorsEnabled()) {
            shownStyle = look.style ?: next.style
            progress = 1f
            brightness = look.brightness
            renderer.cellDp = next.cellDp
            subjectAmount = if (look.subjectOnly) 1f else 0f
            wallpaperAmount = if (look.style != null) 1f else 0f
        } else {
            val style = look.style
            if (style != null && style != shownStyle) {
                shownStyle = style
                animate("progress", 0f, 1f, STYLE_MS) { progress = it }
            }
            if (look.brightness != brightness) animate("brightness", brightness, look.brightness, EASE_MS) { brightness = it }
            if (next.cellDp != renderer.cellDp) animate("cell", renderer.cellDp, next.cellDp, EASE_MS) { renderer.cellDp = it }
            val subjectTarget = if (look.subjectOnly) 1f else 0f
            if (subjectTarget != subjectAmount) animate("subject", subjectAmount, subjectTarget, EASE_MS) { subjectAmount = it }
            val wallpaperTarget = if (style != null) 1f else 0f
            if (wallpaperTarget != wallpaperAmount) animate("wallpaper", wallpaperAmount, wallpaperTarget, EASE_MS) { wallpaperAmount = it }
        }
        contentDescription = describe(next)
        invalidate()
    }

    private fun animate(name: String, from: Float, to: Float, duration: Long, set: (Float) -> Unit) {
        animators.remove(name)?.cancel()
        animators[name] = ValueAnimator.ofFloat(from, to).apply {
            this.duration = duration
            interpolator = ease
            addUpdateListener {
                set(it.animatedValue as Float)
                invalidate()
            }
            start()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        scheduleTick()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(tick)
        animators.values.forEach { it.cancel() }
        super.onDetachedFromWindow()
    }

    private fun scheduleTick() {
        removeCallbacks(tick)
        postDelayed(tick, MS_PER_MINUTE - System.currentTimeMillis() % MS_PER_MINUTE)
    }

    override fun drawScreen(canvas: Canvas) {
        val current = state
        if (wallpaperAmount > 0f && current != null) {
            // An offscreen layer only while the wallpaper fades; at rest it is drawn straight on.
            val checkpoint = if (wallpaperAmount < 1f) canvas.saveLayerAlpha(0f, 0f, screenWidth, screenHeight, (wallpaperAmount * OPAQUE).roundToInt()) else -1
            renderer.preview(
                canvas, source(), screenWidth, screenHeight, shownStyle, brightness, progress,
                subject = if (subjectAmount > 0f) standIn() else null, subjectAmount = subjectAmount,
            )
            if (checkpoint >= 0) canvas.restoreToCount(checkpoint)
        }
        if (surfaceFailed) drawClock(canvas)
    }

    /** The time and date where a large clock stands, thin as the always-on display draws it. */
    private fun drawClock(canvas: Canvas) {
        // Formatted once a minute, not on every frame of an easing change.
        val minute = System.currentTimeMillis() / MS_PER_MINUTE
        if (minute != formattedMinute) {
            formattedMinute = minute
            val now = Date()
            val pattern = if (android.text.format.DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm"
            timeText = android.text.format.DateFormat.format(pattern, now).toString()
            dateText = DateFormat.getInstanceForSkeleton("EEEMMMd", Locale.getDefault())
                .apply { setContext(DisplayContext.CAPITALIZATION_FOR_STANDALONE) }
                .format(now)
        }
        val x = screenWidth / 2f
        val y = screenHeight * CLOCK_TOP
        canvas.drawText(timeText, x, y, time)
        canvas.drawText(dateText, x, y + date.textSize * DATE_GAP, date)
    }

    private var formattedMinute = -1L
    private var timeText = ""
    private var dateText = ""

    /** The photo placed over the phone's screen as the lock screen shows it, kept while it does not change. */
    private fun source(): Shader {
        placed?.let { return it }
        val picture = photo ?: return fallback ?: RadialGradient(
            screenWidth / 2f, screenHeight * 0.55f, screenHeight * 0.45f, Color.WHITE, Color.BLACK, Shader.TileMode.CLAMP,
        ).also { fallback = it }
        return PickerAodWallpaper.shader(picture, screenWidth, screenHeight).also { placed = it }
    }

    /** The oval standing in for the subject: opaque in the middle of the screen's lower part, fading out. */
    private fun standIn(): Shader = subject ?: RadialGradient(
        0f, 0f, 1f, intArrayOf(Color.BLACK, Color.BLACK, Color.TRANSPARENT), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP,
    ).apply {
        setLocalMatrix(Matrix().apply {
            setScale(screenWidth * SUBJECT_WIDTH, screenHeight * SUBJECT_HEIGHT)
            postTranslate(screenWidth / 2f, screenHeight * SUBJECT_MIDDLE)
        })
    }.also { subject = it }

    private fun describe(state: AodPreviewState): String {
        val look = state.look
        val wallpaper = look.style?.let { "${it.title} wallpaper" } ?: "No wallpaper"
        val battery = if (state.batteryLow) ", as with a low battery" else ""
        return "Always-on display preview: $wallpaper$battery"
    }

    private companion object {
        const val OPAQUE = 255f
        const val STYLE_MS = 900L
        const val EASE_MS = 320L
        const val MS_PER_MINUTE = 60_000L
        const val CLOCK_SP = 96f
        const val CLOCK_STROKE_DP = 1.5f
        const val DATE_SP = 16f
        const val DATE_GAP = 1.8f
        const val CLOCK_TOP = 0.24f

        /** The stand-in subject's oval, as shares of the screen. */
        const val SUBJECT_WIDTH = 0.42f
        const val SUBJECT_HEIGHT = 0.42f
        const val SUBJECT_MIDDLE = 0.6f
    }
}

/**
 * One appearance as a tile to choose: a square of the person's wallpaper drawn in that appearance at its real size,
 * round the part of the photo where faces usually are, at the brightness and dot size chosen, with its name under it.
 */
@SuppressLint("ViewConstructor")
internal class AodStyleSwatch(context: Context, val style: AodWallpaperStyle) : View(context) {

    private val renderer = AodWallpaperPaint(context.resources)
    private var photo: Bitmap? = null
    private var placed: Shader? = null
    private var placedFor = 0f
    private val clip = android.graphics.Path()
    private val bounds = RectF()
    private val corner = CORNER_DP * resources.displayMetrics.density

    var brightness = AodBrightness.level(AodBrightness.default)
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    var cellDp: Float
        get() = renderer.cellDp
        set(value) {
            if (renderer.cellDp == value) return
            renderer.cellDp = value
            if (style.dotted) invalidate()
        }

    init {
        contentDescription = style.title
        PickerAodWallpaper.read(context) {
            photo = it
            placedFor = 0f
            invalidate()
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        bounds.set(0f, 0f, w, h)
        clip.reset()
        clip.addRoundRect(bounds, corner, corner, android.graphics.Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clip)
        canvas.drawColor(Color.BLACK)
        renderer.preview(canvas, source(w, h), w, h, style, brightness)
        canvas.restore()
    }

    private fun source(w: Float, h: Float): Shader {
        if (placedFor == w * h) placed?.let { return it }
        placedFor = w * h
        val picture = photo ?: return RadialGradient(w / 2f, h / 2f, max(w, h) * 0.6f, Color.WHITE, Color.BLACK, Shader.TileMode.CLAMP)
        // The screen at its real size, so dots are drawn as large as on the phone, round where faces usually are.
        val metrics = resources.displayMetrics
        val screenWidth = minOf(metrics.widthPixels, metrics.heightPixels).toFloat()
        val screenHeight = maxOf(metrics.widthPixels, metrics.heightPixels).toFloat()
        return PickerAodWallpaper.shader(picture, screenWidth, screenHeight, (w - screenWidth) / 2f, h / 2f - screenHeight * FOCUS).also { placed = it }
    }

    private companion object {
        const val CORNER_DP = 16f

        /** Where in the photo, from its top, the tile is centred. */
        const val FOCUS = 0.45f
    }
}
