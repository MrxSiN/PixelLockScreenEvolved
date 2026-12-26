package my.github.MrxSiN.pixellockscreenevolved.host

import android.annotation.SuppressLint
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.os.BatteryManager
import android.os.SystemClock
import android.util.TypedValue
import android.view.View
import android.view.ViewOutlineProvider

import my.github.MrxSiN.pixellockscreenevolved.motion.SystemMotion

/**
 * The Charging effects page's live preview: the lock icon drawn by the lock screen's own [ChargePainter], at the
 * phone's own battery level, plugged in over and over, to each [ChargeSource] this phone has in turn; with the detailed line under it
 * where that is on ([ChargingDetailsSetting]), and as the always-on display draws it, a dim still outline, where
 * [dozing]. A tap plays the unlock's success round the icon, a long press its
 * failure, drawn by the music visualizer's own [VisualizerPainter] as on the lock screen. The power and readings in the line are made up: Wallpaper & style is not
 * charging the phone. It runs only while shown.
 */
@SuppressLint("ViewConstructor")
internal class PickerChargingPreview(context: Context) : View(context) {

    private val painter = ChargePainter(context)
    private val stepsPainter = VisualizerPainter(context)
    private val steps = UnlockSteps()
    private val icon = PreviewLockIcon()
    private val density = resources.displayMetrics.density
    private val started = SystemClock.uptimeMillis()
    private var lastFrame = 0L
    private val pose = ChargePose()
    private var line: String? = null
    private var aodOn = false

    /** Whether the always-on display is previewed. */
    var dozing = false
        set(value) {
            if (field == value) return
            field = value
            switchedAt = if (isLaidOut) SystemClock.uptimeMillis() else 0L
            invalidate()
        }

    /** When [dozing] last changed on screen: the two looks cross-fade from then, rather than cut. */
    private var switchedAt = 0L

    private val state = ChargeState(
        plugged = true, level = batteryLevel(context), charging = true, full = false, watts = SAMPLE_WATTS,
        warning = null, amps = SAMPLE_AMPS, celsius = SAMPLE_CELSIUS,
        peakWatts = SAMPLE_PEAK_WATTS, chargerWatts = SAMPLE_CHARGER_WATTS,
    )
    private val states = ChargeSource.entries
        .filter { it != ChargeSource.EXTREME || ExtremeCharging.exists(context.contentResolver) }
        .map { state.copy(source = it) }

    /** A sample USB link, so the USB detail shows as it would. */
    private val usb = UsbLink("File transfer", SAMPLE_MBPS, false)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, TEXT_SP, resources.displayMetrics)
    }

    init {
        setBackgroundColor(PreviewLockIcon.BACKGROUND)
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, CORNER_DP * density)
        }
        contentDescription = DESCRIPTION
        setOnClickListener {
            steps.hear(UnlockStep.SUCCEEDED, SystemClock.uptimeMillis())
            invalidate()
        }
        setOnLongClickListener {
            steps.hear(UnlockStep.FAILED, SystemClock.uptimeMillis())
            invalidate()
            true
        }
    }

    /** Takes the settings as they stand now. */
    fun read(resolver: ContentResolver) {
        stepsPainter.read(resolver)
        line = ChargeText.line(state, usb, ChargeDetail.shown(resolver))
        fitLine()
        aodOn = ChargingAodSetting.isOn(resolver)
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        fitLine()
    }

    /** Every detail on is a long line: narrowed to fit rather than cut at the card's edges; worked out as it changes, not per frame. */
    private fun fitLine() {
        val shown = line ?: return
        text.textScaleX = 1f
        if (width > 0) text.textScaleX = ((width - 2 * TEXT_SIDE_DP * density) / text.measureText(shown)).coerceAtMost(1f)
    }

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        val dt = VisualizerLevels.frameStep(now, lastFrame)
        lastFrame = now
        val switched = if (switchedAt == 0L) 1f else ((now - switchedAt).toFloat() / SWITCH_MS).coerceAtMost(1f)
        val doze = if (dozing) switched else 1f - switched
        if (doze < 1f) drawAwake(canvas, now, dt)
        if (doze > 0f) {
            // Over the lock screen look while they cross; a layer only for those few frames.
            val layer = if (doze < 1f) canvas.saveLayerAlpha(0f, 0f, width.toFloat(), height.toFloat(), (255 * doze).toInt()) else -1
            drawDozing(canvas)
            if (layer >= 0) canvas.restoreToCount(layer)
        }
        if (isShown && (doze < 1f)) postInvalidateOnAnimation()
    }

    private fun drawDozing(canvas: Canvas) {
        canvas.drawColor(Color.BLACK)
        val cx = width / 2f
        val cy = height * ICON_HEIGHT_SHARE
        val radius = PreviewLockIcon.RADIUS_DP * density
        icon.draw(canvas, cx, cy, radius, withCircle = false)
        if (aodOn) painter.rest(canvas, cx, cy, radius, sourceNow(SystemClock.uptimeMillis()), 1f)
    }

    private fun drawAwake(canvas: Canvas, now: Long, dt: Float) {
        val cx = width / 2f
        val cy = height * ICON_HEIGHT_SHARE
        val radius = PreviewLockIcon.RADIUS_DP * density
        val t = ((now - started) % CYCLE_MS).toFloat()
        ChargeShow.pose(ChargeAct.CONNECT, t, SystemMotion.isReduced, pose)
        steps.apply(stepsPainter, now)
        val burst = VisualizerPainter.burstSeconds(stepsPainter.ripple)
        painter.draw(
            canvas, cx, cy, radius, sourceNow(now), pose, t, dt,
            VisualizerPainter.burstLeft(burst), radius * VisualizerPainter.burstThrow(burst), hollow = false,
        )
        icon.draw(canvas, cx, cy, radius)
        stepsPainter.drawSteps(canvas, cx, cy, radius, painter.coreRadius(radius))
        line?.let { canvas.drawText(it, cx, height - TEXT_BOTTOM_DP * density, text) }
    }

    /** Each source in turn, a cycle each. */
    private fun sourceNow(now: Long) = states[((now - started) / CYCLE_MS % states.size).toInt()]

    private companion object {
        const val SWITCH_MS = 200f
        const val DESCRIPTION = "Charging effects preview"
        const val CORNER_DP = 24f
        const val ICON_HEIGHT_SHARE = 0.45f
        const val TEXT_SP = 13f
        const val TEXT_BOTTOM_DP = 20f
        const val CYCLE_MS = 5000L
        const val SAMPLE_WATTS = 18f
        const val SAMPLE_PEAK_WATTS = 22f
        const val SAMPLE_CHARGER_WATTS = 30f
        const val SAMPLE_AMPS = 2.1f
        const val SAMPLE_CELSIUS = 31
        const val SAMPLE_MBPS = 5000
        const val TEXT_SIDE_DP = 16f

        /** The phone's battery level now, 0 to 1; half where it cannot be read. */
        fun batteryLevel(context: Context): Float {
            val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return 0.5f
            val level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            return if (level >= 0 && scale > 0) level.toFloat() / scale else 0.5f
        }
    }
}
