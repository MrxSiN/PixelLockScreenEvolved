package my.github.MrxSiN.pixellockscreenevolved.host

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.format.DateFormat

import java.util.Calendar
import java.util.Locale

import my.github.MrxSiN.pixellockscreenevolved.motion.ExpressiveSpring

/**
 * The At a Glance page's preview: the lock screen, or as chosen the always-on display ([dozing]), with a large clock,
 * a sample At a Glance card under it and, awake, notifications under that. Drawn here rather than by SystemUI, whose
 * preview shows the card only while it has something to say, so the card is always there to hide: hidden
 * ([show]), it fades away and the notifications move up under the clock, as on the lock screen.
 */
internal class PickerGlancePreview(context: Context) : ScreenPreview(context, dozing = false, live = false) {

    /** Whether the always-on display is shown rather than the lock screen. */
    var dozing = false
        set(value) {
            if (field == value) return
            field = value
            dozeTo.animate(if (value) 1f else 0f)
        }

    private var lockHidden = false
    private var aodHidden = false
    private var doze = 0f
    private var lockCard = 1f
    private var aodCard = 1f

    private val dozeTo = Eased(ExpressiveSpring.DEFAULT_EFFECTS, { doze }) { doze = it }
    private val lockTo = Eased(ExpressiveSpring.DEFAULT_SPATIAL, { lockCard }) { lockCard = it }
    private val aodTo = Eased(ExpressiveSpring.DEFAULT_SPATIAL, { aodCard }) { aodCard = it }

    private val time = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(CLOCK_FONT, Typeface.NORMAL)
    }
    private val headline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.create(Typeface.DEFAULT, MEDIUM, false)
    }
    private val detail = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
    private val notification = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()

    init {
        contentDescription = DESCRIPTION
    }

    /** Shows the card as the settings stand: hidden on the lock screen, on the always-on display, or neither. */
    fun show(lockHidden: Boolean, aodHidden: Boolean, animate: Boolean) {
        this.lockHidden = lockHidden
        this.aodHidden = aodHidden
        val lockTarget = if (lockHidden) 0f else 1f
        val aodTarget = if (aodHidden) 0f else 1f
        if (animate && isAttachedToWindow) {
            lockTo.animate(lockTarget)
            aodTo.animate(aodTarget)
        } else {
            lockCard = lockTarget
            aodCard = aodTarget
            invalidate()
        }
    }

    private var formattedMinute = -1L
    private var clock = ""
    private var headlineText = ""

    override fun drawScreen(canvas: Canvas) {
        super.drawScreen(canvas)
        val w = screenWidth
        val h = screenHeight
        // The always-on display: the photo gone to black.
        shade.color = Color.argb((doze * OPAQUE).toInt(), 0, 0, 0)
        canvas.drawRect(0f, 0f, w, h, shade)

        // Formatted once a minute, not on every frame of an easing change.
        val minute = System.currentTimeMillis() / MS_PER_MINUTE
        if (minute != formattedMinute) {
            formattedMinute = minute
            val now = Calendar.getInstance()
            clock = DateFormat.format(if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm", now).toString()
            val date = DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEMMMd"), now)
            headlineText = "$date · $SAMPLE_WEATHER"
        }
        time.textSize = h * TIME_SIZE
        time.alpha = (OPAQUE * (1f - doze * (1f - AOD_TIME))).toInt()
        canvas.drawText(clock, w / 2, h * TIME_BASELINE, time)

        // The card, fading with how far it is shown on the screen in view.
        val shown = (lockCard + (aodCard - lockCard) * doze).coerceIn(0f, 1f)
        val left = w * MARGIN
        val top = h * CARD_TOP
        headline.textSize = h * HEADLINE_SIZE
        detail.textSize = h * DETAIL_SIZE
        headline.alpha = (OPAQUE * shown).toInt()
        detail.alpha = (OPAQUE * shown * DETAIL_ALPHA).toInt()
        canvas.drawText(headlineText, left, top - headline.ascent(), headline)
        canvas.drawText(SAMPLE_EVENT, left, top - headline.ascent() + headline.descent() - detail.ascent() + h * LINE_GAP, detail)

        // Notifications, awake only, moving up into the card's place as it goes.
        val awake = 1f - doze
        if (awake <= 0f) return
        val cardHeight = h * CARD_HEIGHT
        var y = top + cardHeight * shown
        val radius = h * NOTIFICATION_RADIUS
        notification.color = Color.argb((OPAQUE * awake * NOTIFICATION_ALPHA).toInt(), 0x2B, 0x2B, 0x2F)
        line.color = Color.argb((OPAQUE * awake * LINE_ALPHA).toInt(), 0xFF, 0xFF, 0xFF)
        repeat(NOTIFICATIONS) {
            box.set(w * NOTIFICATION_MARGIN, y, w * (1f - NOTIFICATION_MARGIN), y + h * NOTIFICATION_HEIGHT)
            canvas.drawRoundRect(box, radius, radius, notification)
            val lineHeight = h * TEXT_LINE
            val lineLeft = box.left + w * NOTIFICATION_PADDING
            box.set(lineLeft, box.top + h * NOTIFICATION_HEIGHT * 0.3f, lineLeft + w * 0.42f, box.top + h * NOTIFICATION_HEIGHT * 0.3f + lineHeight)
            canvas.drawRoundRect(box, lineHeight / 2, lineHeight / 2, line)
            box.offset(0f, lineHeight * 2)
            box.right = lineLeft + w * 0.62f
            canvas.drawRoundRect(box, lineHeight / 2, lineHeight / 2, line)
            y += h * (NOTIFICATION_HEIGHT + NOTIFICATION_GAP)
        }
    }

    /** One value of the drawing, moved to a target on [spring], drawing again each frame. */
    private inner class Eased(private val spring: ExpressiveSpring, private val get: () -> Float, private val set: (Float) -> Unit) {
        private var running: ValueAnimator? = null

        fun animate(target: Float) {
            running?.cancel()
            val from = get()
            if (from == target) return
            running = spring.animator(update = { seconds ->
                set(from + (target - from) * spring.valueAt(seconds))
                invalidate()
            }, end = {
                set(target)
                invalidate()
            }).apply { start() }
        }
    }

    private companion object {
        const val DESCRIPTION = "At a Glance preview, with a sample card"
        const val CLOCK_FONT = "google-sans-flex-clock"
        const val SAMPLE_WEATHER = "24°"
        const val SAMPLE_EVENT = "Lunch with Alex · 12:30 PM"
        const val OPAQUE = 255
        const val MEDIUM = 500

        // Shares of the screen's width (margins) and height (everything else), as the lock screen lays them out.
        const val TIME_SIZE = 0.115f
        const val TIME_BASELINE = 0.25f
        const val AOD_TIME = 0.85f
        const val MARGIN = 0.08f
        const val CARD_TOP = 0.29f
        const val CARD_HEIGHT = 0.085f
        const val HEADLINE_SIZE = 0.022f
        const val DETAIL_SIZE = 0.018f
        const val DETAIL_ALPHA = 0.8f
        const val LINE_GAP = 0.006f
        const val NOTIFICATIONS = 2
        const val NOTIFICATION_MARGIN = 0.04f
        const val NOTIFICATION_HEIGHT = 0.075f
        const val NOTIFICATION_GAP = 0.008f
        const val NOTIFICATION_RADIUS = 0.022f
        const val NOTIFICATION_PADDING = 0.06f
        const val NOTIFICATION_ALPHA = 0.92f
        const val TEXT_LINE = 0.009f
        const val LINE_ALPHA = 0.35f
        const val MS_PER_MINUTE = 60_000L
    }
}
