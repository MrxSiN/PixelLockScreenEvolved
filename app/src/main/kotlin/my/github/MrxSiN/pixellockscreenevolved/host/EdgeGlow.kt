package my.github.MrxSiN.pixellockscreenevolved.host

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.SweepGradient
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.FrameLayout

import kotlin.math.sin

import my.github.MrxSiN.pixellockscreenevolved.motion.SystemMotion

/**
 * A soft band of light round the screen's edge in the wallpaper's Material colours, played once by [pulse]: it rises
 * from the bottom up both sides to the top, its colours turning round the screen, then fades. A blurred wide band
 * for the glow, a thin line over it for the edge itself. Corners follow the display's own rounded corners, or
 * [corner] where it is drawn smaller (the picker's preview). With animations off it shows still, then goes.
 */
internal class EdgeGlow(context: Context, private val corner: () -> Float) : FrameLayout(context) {

    private val density = resources.displayMetrics.density
    private val colours = intArrayOf(
        // The palette's own hues, made vivid: as they are, its tones read as grey round a dark screen (MEASURED, v305, v306).
        android.R.color.system_accent1_400, android.R.color.system_accent3_400, android.R.color.system_accent1_600,
        android.R.color.system_accent3_500, android.R.color.system_accent2_400, android.R.color.system_accent1_400,
    ).map { vivid(context.getColor(it)) }.toIntArray()

    private val glow = Band(GLOW_DP, GLOW_ALPHA, onEdge = true).apply { setRenderEffect(RenderEffect.createBlurEffect(BLUR_DP * density, BLUR_DP * density, Shader.TileMode.DECAL)) }
    private val line = Band(LINE_DP, 1f, onEdge = false)
    private val finishing = Runnable { finish() }

    /** One animator for every pulse, made on the first: a pulse allocates nothing after it. */
    private val animator by lazy(LazyThreadSafetyMode.NONE) {
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = PULSE_MS
            interpolator = null
            addUpdateListener { progress = it.animatedFraction; redraw() }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationStart(animation: android.animation.Animator) { cancelled = false }
                override fun onAnimationCancel(animation: android.animation.Animator) { cancelled = true }
                override fun onAnimationEnd(animation: android.animation.Animator) { if (!cancelled) finish() }
            })
        }
    }

    /** 0 to 1 through a pulse. */
    private var progress = 1f
    var onEnd: () -> Unit = {}

    /** The longest a pulse plays, in ms. */
    val lasts: Long get() = PULSE_MS

    init {
        addView(glow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(line, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        // Gone, not invisible, while idle: a window whose root is gone has its surface hidden, so costs nothing.
        visibility = GONE
    }

    /** Plays the pulse once from the start; [onEnd] hears when it has gone. */
    fun pulse() {
        removeCallbacks(finishing)
        visibility = VISIBLE
        if (SystemMotion.isReduced) {
            animator.cancel()
            progress = STILL
            redraw()
            postDelayed(finishing, STILL_MS)
            return
        }
        // Started again from its start, if it plays already.
        animator.start()
    }

    /** Takes the light away at once. */
    fun stop() {
        removeCallbacks(finishing)
        animator.cancel()
        finish()
    }

    private fun finish() {
        visibility = GONE
        onEnd()
    }

    private fun redraw() {
        glow.invalidate()
        line.invalidate()
    }

    override fun onDetachedFromWindow() {
        // Heard here too: a hot reload takes the window away in the middle of a pulse.
        stop()
        super.onDetachedFromWindow()
    }

    /** One stroke round the edge, [widthDp] wide at its fullest: centred on the edge, half off screen, or just inside it. */
    private inner class Band(private val widthDp: Float, private val strength: Float, private val onEdge: Boolean) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val path = Path()
        private val turn = Matrix()
        private val rise = Matrix()
        private var sweep: SweepGradient? = null
        private var front: LinearGradient? = null

        /**
         * The shaders and the outline, made once per size: each frame only moves the shaders' matrices (a
         * [ComposeShader] picks up its children's new matrices) and sets the width and alpha.
         */
        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            val sweep = SweepGradient(w / 2f, h / 2f, colours, null).also { sweep = it }
            // Opaque below the front, clear above it, with a soft edge between: moved up the screen as it rises.
            val front = LinearGradient(0f, 0f, 0f, FRONT_SOFT * h, 0, -0x1000000, Shader.TileMode.CLAMP).also { front = it }
            paint.shader = ComposeShader(sweep, front, PorterDuff.Mode.DST_IN)
            // Inset by the resting width: the breath's few per cent beyond it stay inside the rounded corner.
            val inset = if (onEdge) 0f else widthDp * density / 2f
            val r = (corner() - inset).coerceAtLeast(0f)
            path.rewind()
            path.addRoundRect(RectF(inset, inset, w - inset, h - inset), r, r, Path.Direction.CW)
        }

        override fun onDraw(canvas: Canvas) {
            val sweep = sweep ?: return
            val front = front ?: return
            val t = progress
            val shown = envelope(t)
            if (shown <= 0f) return
            val h = height.toFloat()
            turn.setRotate(TURNS * 360f * t, width / 2f, h / 2f)
            sweep.setLocalMatrix(turn)
            // The front climbs from below the screen to above it.
            rise.setTranslate(0f, h - decelerate((t / RISE).coerceIn(0f, 1f)) * h * (1f + FRONT_SOFT))
            front.setLocalMatrix(rise)
            paint.strokeWidth = widthDp * density * (1f + BREATH * sin(t * BREATHS * 2f * Math.PI.toFloat()))
            paint.alpha = (255 * strength * shown).toInt().coerceIn(0, 255)
            canvas.drawPath(path, paint)
        }
    }

    private companion object {
        const val PULSE_MS = 2200L
        const val STILL_MS = 1500L
        const val STILL = 0.5f

        /** The share of the pulse spent rising to the top, and from where it starts to fade. */
        const val RISE = 0.4f
        const val FADE_FROM = 0.55f

        /** How many times the colours turn round the screen in a pulse. */
        const val TURNS = 0.6f
        const val BREATH = 0.12f
        const val BREATHS = 2f

        /** The soft edge of the rising front, as a share of the screen's height. */
        const val FRONT_SOFT = 0.35f

        const val GLOW_DP = 44f
        const val GLOW_ALPHA = 1f
        const val BLUR_DP = 28f
        const val LINE_DP = 4f

        private val EASE = PathInterpolator(0.05f, 0.7f, 0.1f, 1f)

        fun decelerate(t: Float): Float = EASE.getInterpolation(t)

        /** [colour]'s hue, at least [LEAST_SATURATION] saturated and [LEAST_VALUE] bright: a light, not a tint. */
        fun vivid(colour: Int): Int {
            val hsv = FloatArray(3)
            android.graphics.Color.colorToHSV(colour, hsv)
            hsv[1] = maxOf(hsv[1], LEAST_SATURATION)
            hsv[2] = maxOf(hsv[2], LEAST_VALUE)
            return android.graphics.Color.HSVToColor(hsv)
        }

        const val LEAST_SATURATION = 0.7f
        const val LEAST_VALUE = 0.95f

        /** How strongly the light shows at [t]: in quickly, held, then out. */
        fun envelope(t: Float): Float = when {
            t < 0.12f -> decelerate(t / 0.12f)
            t < FADE_FROM -> 1f
            else -> 1f - EASE.getInterpolation(((t - FADE_FROM) / (1f - FADE_FROM)).coerceIn(0f, 1f))
        }
    }
}
