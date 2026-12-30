package my.github.MrxSiN.pixellockscreenevolved.host

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderNode
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.view.Display
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.ProgressBar

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

import my.github.MrxSiN.pixellockscreenevolved.motion.ExpressiveSpring
import my.github.MrxSiN.pixellockscreenevolved.motion.SystemMotion

/**
 * A value on an [ExpressiveSpring], worked out from the clock as it is drawn: nothing ticks while nothing draws, and
 * with animations removed it stands at its end.
 */
internal class Springy(private val spring: ExpressiveSpring, private var to: Float = 0f) {
    private val settle = spring.settleMillis / 1000f
    private var from = to
    private var since = 0L
    private var active = false
    private var kicked = false

    val moving: Boolean
        get() {
            if (active && (SystemMotion.isReduced || elapsed() >= settle)) active = false
            return active
        }

    fun value(): Float = when {
        !moving -> to
        kicked -> to + spring.kickAt(elapsed())
        else -> from + (to - from) * spring.valueAt(elapsed())
    }

    fun to(target: Float) {
        if (target == to) return
        val here = value()
        to = target
        from(here)
    }

    /** Sets off from [start] towards where it rests. */
    fun from(start: Float) {
        from = start
        kicked = false
        begin()
    }

    /** Swings out by one and comes back. */
    fun kick() {
        kicked = true
        begin()
    }

    fun snap(target: Float) {
        to = target
        active = false
    }

    private fun begin() {
        since = SystemClock.uptimeMillis()
        active = true
    }

    private fun elapsed(): Float = SystemMotion.scaled((SystemClock.uptimeMillis() - since) / 1000f)
}

/** Replaces this path with the play button's outline: [PlayerShapes.morph] round ([cx], [cy]). */
internal fun Path.morphShape(cx: Float, cy: Float, width: Float, height: Float, radius: Float, depth: Float, turn: Float, at: Float) {
    rewind()
    for (i in 0 until OUTLINE_STEPS) {
        val angle = (2 * PI).toFloat() * i / OUTLINE_STEPS
        val out = PlayerShapes.morph(angle, width, height, radius, depth, turn, at)
        val x = cx + out * cos(angle)
        val y = cy + out * sin(angle)
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

/** Replaces this path with half of a split button: [outer] corners on the side away from play, [inner] ones facing it. */
internal fun Path.splitShape(rect: RectF, outer: Float, inner: Float, previous: Boolean, radii: FloatArray) {
    for (corner in 0 until 4) {
        // Top left, top right, bottom right, bottom left.
        val leftSide = corner == 0 || corner == 3
        val radius = if (leftSide == previous) outer else inner
        radii[2 * corner] = radius
        radii[2 * corner + 1] = radius
    }
    rewind()
    addRoundRect(rect, radii, Path.Direction.CW)
}

private const val OUTLINE_STEPS = 160

/**
 * A button of the large player, drawn by itself: a shape that gives under the finger and springs back, makes way
 * for a pressed neighbour. Only its drawing moves; its touch target stays put. It runs frames only while something of
 * it moves on a lit screen.
 */
@SuppressLint("ViewConstructor")
internal abstract class PlayerButtonView(context: Context, private val onFault: (Throwable) -> Unit) : View(context) {

    protected val density = resources.displayMetrics.density
    protected val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = FILL_TONAL }
    protected val shape = Path()
    private val over = Paint(Paint.ANTI_ALIAS_FLAG)
    private val press = Springy(ExpressiveSpring.FAST_SPATIAL)
    private var click: (() -> Unit)? = null
    private var key: Any? = null
    private var ink = 0
    protected var picture: Drawable? = null
        private set

    /** The buttons to the left and right in the row, which move over while this is pressed and it while they are. */
    var before: PlayerButtonView? = null
    var after: PlayerButtonView? = null

    init {
        isFocusable = true
        setOnClickListener { click?.let { run -> runCatching(run).onFailure(onFault) } }
    }

    /** Takes [button]'s press, label and state, or hides for none; false then. */
    protected fun bind(button: PlayerButton?): Boolean {
        visibility = if (button == null) INVISIBLE else VISIBLE
        if (button == null) return false
        click = button.onClick
        contentDescription = button.description(context)
        isEnabled = click != null
        alpha = if (click != null) 1f else DISABLED
        invalidate()
        return true
    }

    /** Shows the picture told apart by [wanted], made by [make] where it is new, in [colour]; true where it changed. */
    protected fun take(wanted: Any, colour: Int, make: () -> Drawable?): Boolean {
        val changed = wanted != key
        if (changed) {
            key = wanted
            (picture as? Animatable)?.stop()
            picture = make()
            picture?.callback = this
            (picture as? Animatable)?.start()
        }
        if (changed || ink != colour) {
            ink = colour
            picture?.setTint(colour)
        }
        return changed
    }

    /** A copy of [button]'s own picture, so tinting it leaves SystemUI's alone. */
    protected fun copy(button: PlayerButton): Drawable? =
        button.drawable(context)?.let { it.constantState?.newDrawable(resources)?.mutate() ?: it }

    protected abstract fun paint(canvas: Canvas, pressed: Float)

    protected open val animating: Boolean get() = false

    /** What a tap sets moving, ahead of the action itself. */
    protected abstract fun tapped()

    protected open val haptic: Int get() = HapticFeedbackConstants.CONTEXT_CLICK

    /** Press and keyboard focus, over the shape as last drawn. */
    protected fun stateLayer(canvas: Canvas, pressed: Float) {
        val lit = (pressed.coerceIn(0f, 1f) * PRESS_ALPHA).toInt()
        if (lit > 0) {
            over.style = Paint.Style.FILL
            over.color = Color.WHITE
            over.alpha = lit
            canvas.drawPath(shape, over)
        }
        if (isFocused) {
            over.style = Paint.Style.STROKE
            over.strokeWidth = FOCUS * density
            over.color = Color.WHITE
            canvas.drawPath(shape, over)
        }
    }

    protected fun drawCentred(canvas: Canvas, drawable: Drawable?, x: Float, y: Float, size: Float, opacity: Float = 1f) {
        if (drawable == null || size <= 0f) return
        val half = (size / 2).toInt()
        drawable.alpha = (opacity.coerceIn(0f, 1f) * 255).toInt()
        drawable.setBounds(x.toInt() - half, y.toInt() - half, x.toInt() + half, y.toInt() + half)
        drawable.draw(canvas)
    }

    override fun onDraw(canvas: Canvas) {
        runCatching { frame(canvas) }.onFailure(onFault)
    }

    private fun frame(canvas: Canvas) {
        canvas.save()
        canvas.translate(((before?.press?.value() ?: 0f) - (after?.press?.value() ?: 0f)) * GIVE * density, 0f)
        paint(canvas, press.value())
        canvas.restore()
        val moving = press.moving || before?.press?.moving == true || after?.press?.moving == true || animating
        if (moving && isShown && windowVisibility == VISIBLE && display?.state == Display.STATE_ON) postInvalidateOnAnimation()
    }

    override fun setPressed(pressed: Boolean) {
        val changed = pressed != isPressed
        super.setPressed(pressed)
        if (!changed) return
        press.to(if (pressed) 1f else 0f)
        invalidate()
        before?.invalidate()
        after?.invalidate()
    }

    /**
     * Clicks as the finger lifts, where a plain view would post its click. SystemUI's guard against pocket touches
     * asks about a tap while its touch is still going on; one it hears of later counts as a stray touch, and a few of
     * those have it turn real taps down. A thumb may also drift this far off the button, as it does on a run, before
     * the press is let go and the lock screen may take the gesture.
     */
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return true
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(true)
                isPressed = true
            }
            MotionEvent.ACTION_MOVE -> if (isPressed && !near(event)) release()
            MotionEvent.ACTION_UP -> {
                val taken = isPressed
                release()
                if (taken) performClick()
            }
            MotionEvent.ACTION_CANCEL -> release()
        }
        return true
    }

    private fun near(event: MotionEvent): Boolean {
        val slack = DRIFT * density
        return event.x in -slack..width + slack && event.y in -slack..height + slack
    }

    private fun release() {
        parent.requestDisallowInterceptTouchEvent(false)
        isPressed = false
    }

    override fun performClick(): Boolean {
        if (click != null) {
            performHapticFeedback(haptic)
            runCatching(::tapped).onFailure(onFault)
            invalidate()
        }
        return super.performClick()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        picture?.setVisible(isVisible, false)
        invalidate()
    }

    override fun onScreenStateChanged(screenState: Int) {
        super.onScreenStateChanged(screenState)
        invalidate()
    }

    override fun verifyDrawable(who: Drawable): Boolean = who === picture || super.verifyDrawable(who)

    override fun getAccessibilityClassName(): CharSequence = Button::class.java.name

    protected companion object {
        const val FILL_TONAL = 0x33FFFFFF
        private const val DISABLED = 0.38f
        private const val PRESS_ALPHA = 56f
        private const val FOCUS = 2f

        /** How far off the button a finger may drift and still press it, in dp: less than half of the least gap. */
        private const val DRIFT = 10f

        /** How far a neighbour moves over, in dp. */
        private const val GIVE = 4f
    }
}

/**
 * Play or pause: a slowly turning scalloped cookie while playing, a wide pill while paused, each morphing into the
 * other; the glyph on it never turns.
 */
@SuppressLint("ViewConstructor")
internal class PlayButtonView(context: Context, onFault: (Throwable) -> Unit) : PlayerButtonView(context, onFault) {

    private val glyph = PlayPauseGlyph()
    private val spinner by lazy(LazyThreadSafetyMode.NONE) { ProgressBar(context).indeterminateDrawable }
    private val cookied = Springy(ExpressiveSpring.FAST_SPATIAL)
    private val pop = Springy(ExpressiveSpring.FAST_SPATIAL)
    private var playing = false
    private var shown = false
    private var turn = 0f
    private var spin = 0f
    private var lastFrame = 0L
    private var source: Any? = null

    /**
     * The whole cookie as a picture on the GPU, made anew only as its size or colour changes and merely turned from
     * frame to frame: its outline has to be worked out on the CPU for every angle it is drawn at.
     */
    private val cookie = RenderNode("cookie").apply { setUseCompositingLayer(true, null) }
    private var cookieInk = 0

    /** Holds the slow turn, while the screen wakes. */
    var held = false
        set(value) {
            field = value
            lastFrame = 0L
            invalidate()
        }

    /** Whether the picture is SystemUI's own play or pause, not one an app brought, such as a stop. */
    private var standard = false

    fun show(button: PlayerButton?, playing: Boolean, buffering: Boolean, primary: Int, onPrimary: Int) {
        if (!bind(button) || button == null) return
        if (button.icon != source) {
            source = button.icon
            // SystemUI's are animated vectors, which stay on their first frame, the other picture, in a plain view.
            standard = button.drawable(context) is Animatable
        }
        fill.color = primary
        take(if (buffering) SPINNER else if (standard) GLYPH else button.icon, onPrimary) {
            if (buffering) spinner else if (standard) glyph else copy(button)
        }
        glyph.show(playing, animate = shown && isShown)
        this.playing = playing
        if (shown) cookied.to(if (playing) 1f else 0f) else cookied.snap(if (playing) 1f else 0f)
        shown = true
    }

    /** A skip flicks the cookie round the way it went, dying back into its slow turn. */
    fun kick(direction: Int) {
        if (SystemMotion.isReduced) return
        spin = direction * KICK
        invalidate()
    }

    override val haptic: Int
        get() = if (playing) HapticFeedbackConstants.TOGGLE_OFF else HapticFeedbackConstants.TOGGLE_ON

    override fun tapped() = pop.kick()

    override val animating: Boolean
        get() = !SystemMotion.isReduced && (playing && !held || spin != 0f) || cookied.moving || pop.moving

    private fun advance() {
        if (SystemMotion.isReduced) {
            turn = 0f
            spin = 0f
            return
        }
        val now = SystemClock.uptimeMillis()
        val step = SystemMotion.scaled(if (lastFrame == 0L) 0f else ((now - lastFrame) / 1000f).coerceAtMost(MAX_STEP_S))
        turn = (turn + ((if (playing && !held) TURN else 0f) + spin) * step) % (2 * PI).toFloat()
        spin *= exp(-KICK_DECAY * step)
        if (abs(spin) < TURN) spin = 0f
        lastFrame = if (playing && !held || spin != 0f) now else 0L
    }

    override fun paint(canvas: Canvas, pressed: Float) {
        advance()
        val x = width / 2f
        val y = height / 2f
        val diameter = min(width, height).toFloat()
        val popped = pop.value() * if (pop.moving) POP else 0f
        canvas.save()
        canvas.scale(1f + SQUASH * pressed + popped, 1f - SQUASH * pressed + popped, x, y)
        val at = cookied.value()
        if (at == 1f && pressed == 0f && !isFocused && canvas.isHardwareAccelerated) {
            cookie(canvas, diameter)
        } else {
            shape.morphShape(
                x, y, min(width.toFloat(), diameter * PILL_WIDTH), diameter * PILL_HEIGHT, diameter / 2,
                PlayerShapes.DEPTH * (1f - pressed).coerceIn(0f, 1f), turn, at,
            )
            canvas.drawPath(shape, fill)
            stateLayer(canvas, pressed)
        }
        canvas.restore()
        val size = (diameter * GLYPH_SHARE).coerceAtLeast(LEAST_GLYPH * density)
        drawCentred(canvas, picture, x, y, size * (1f + popped))
    }

    private fun cookie(canvas: Canvas, diameter: Float) {
        val side = diameter.toInt()
        val left = (width - side) / 2
        val top = (height - side) / 2
        if (cookie.setPosition(left, top, left + side, top + side) || cookieInk != fill.color || !cookie.hasDisplayList()) {
            cookieInk = fill.color
            val middle = side / 2f
            shape.morphShape(middle, middle, diameter, diameter, middle, PlayerShapes.DEPTH, 0f, 1f)
            cookie.beginRecording().drawPath(shape, fill)
            cookie.endRecording()
        }
        cookie.setRotationZ(Math.toDegrees(turn.toDouble()).toFloat())
        canvas.drawRenderNode(cookie)
    }

    private companion object {
        const val GLYPH = "glyph"
        const val SPINNER = "spinner"

        /** The pill and the glyph as shares of the cookie's diameter. */
        const val PILL_WIDTH = 1.5f
        const val PILL_HEIGHT = 5f / 6f
        const val GLYPH_SHARE = 44f / 96f
        const val LEAST_GLYPH = 28f
        const val SQUASH = 0.08f
        const val POP = 0.07f

        /** Radians a second: the slow turn, a skip's flick, and how fast the flick dies. */
        const val TURN = 0.26f
        const val KICK = 8f
        const val KICK_DECAY = 6f
        const val MAX_STEP_S = 0.1f
    }
}

/**
 * Previous or next, as half of a Material split button: round on the outside, tighter cornered toward play. Its
 * glyph is this module's skip glyph where the action is SystemUI's own previous or next; an app's action in its
 * place, such as back ten seconds, keeps its own icon.
 */
@SuppressLint("ViewConstructor")
internal class SkipButtonView(context: Context, onFault: (Throwable) -> Unit, private val direction: Int) :
    PlayerButtonView(context, onFault) {

    var onSkip: (() -> Unit)? = null
    private val slide = Springy(ExpressiveSpring.DEFAULT_SPATIAL, 1f)
    private val rect = RectF()
    private val radii = FloatArray(8)
    private val label by lazy(LazyThreadSafetyMode.NONE) {
        systemString(if (direction < 0) "controls_media_button_prev" else "controls_media_button_next")
    }

    fun show(button: PlayerButton?) {
        if (!bind(button) || button == null) return
        val standard = label != null && contentDescription?.toString() == label
        take(if (standard) GLYPH else button.icon, Color.WHITE) { if (standard) SkipGlyph(direction) else copy(button) }
    }

    /** SystemUI's string of that [name], by name as its ids change between builds; null where it has none. */
    @SuppressLint("DiscouragedApi")
    private fun systemString(name: String): String? = runCatching {
        context.getString(resources.getIdentifier(name, "string", context.packageName))
    }.getOrNull()

    override fun tapped() {
        slide.from(0f)
        onSkip?.invoke()
    }

    override val animating: Boolean get() = slide.moving

    override fun paint(canvas: Canvas, pressed: Float) {
        val across = INSET * density - WIDEN * density * pressed
        val down = INSET * density
        rect.set(across, down, width - across, height - down)
        val round = rect.height() / 2
        val outer = (round + (TIGHT * density - round) * pressed).coerceIn(0f, round)
        val inner = ((INNER + (INNER_PRESSED - INNER) * pressed) * density).coerceIn(0f, round)
        shape.splitShape(rect, outer, inner, direction < 0, radii)
        canvas.drawPath(shape, fill)
        stateLayer(canvas, pressed)
        val x = width / 2f
        val y = height / 2f
        val size = (height * GLYPH_SHARE).coerceIn(LEAST_GLYPH * density, MOST_GLYPH * density)
        if (!slide.moving) return drawCentred(canvas, picture, x, y, size)
        // The glyph leaves the way it skips and a fresh one follows it in.
        val at = slide.value()
        val travel = (rect.width() + size) / 2
        canvas.save()
        canvas.clipPath(shape)
        drawCentred(canvas, picture, x + direction * at * travel, y, size)
        drawCentred(canvas, picture, x - direction * (1f - at) * travel, y, size)
        canvas.restore()
    }

    private companion object {
        const val GLYPH = "glyph"
        const val INSET = 4f
        const val WIDEN = 4f
        const val TIGHT = 20f
        const val INNER = 16f
        const val INNER_PRESSED = 10f
        const val GLYPH_SHARE = 0.45f
        const val LEAST_GLYPH = 24f
        const val MOST_GLYPH = 32f
    }
}

/** An additional action: a tonal circle that pops into a cookie and back when tapped, its icon swapping in place. */
@SuppressLint("ViewConstructor")
internal class ExtraButtonView(context: Context, onFault: (Throwable) -> Unit) : PlayerButtonView(context, onFault) {

    private val pop = Springy(ExpressiveSpring.FAST_SPATIAL)
    private val swap = Springy(ExpressiveSpring.FAST_SPATIAL, 1f)
    private var leaving: Drawable? = null

    fun show(button: PlayerButton) {
        // An app hands the same picture over anew with each change of its state: only a new meaning is worth a swap.
        val renamed = contentDescription?.toString() != button.description(context)?.toString()
        bind(button)
        val old = picture
        if (take(button.icon, Color.WHITE) { copy(button) } && old != null && renamed) {
            leaving = old
            swap.from(0f)
        }
    }

    override fun tapped() = pop.kick()

    override val animating: Boolean get() = pop.moving || swap.moving

    override fun paint(canvas: Canvas, pressed: Float) {
        val x = width / 2f
        val y = height / 2f
        val popped = if (pop.moving) pop.value() else 0f
        val diameter = min(CIRCLE * density, min(width, height).toFloat()) * (1f + POP * popped - PRESS * pressed)
        shape.morphShape(x, y, diameter, diameter, diameter / 2, PlayerShapes.DEPTH, 0f, popped)
        canvas.drawPath(shape, fill)
        stateLayer(canvas, pressed)
        val size = ICON * density
        if (!swap.moving) {
            leaving = null
            return drawCentred(canvas, picture, x, y, size)
        }
        val at = swap.value()
        drawCentred(canvas, leaving, x, y, size * (1f - at), 1f - at)
        drawCentred(canvas, picture, x, y, size * at, at)
    }

    private companion object {
        const val CIRCLE = 40f
        const val ICON = 24f
        const val POP = 0.12f
        const val PRESS = 0.08f
    }
}

/** A glyph of this module's on a 24 grid, filled with round joins. */
internal abstract class GridGlyph : Drawable() {
    protected val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL_AND_STROKE
        strokeJoin = Paint.Join.ROUND
    }
    protected val path = Path()

    override fun setTint(tint: Int) {
        paint.color = tint
        invalidateSelf()
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun getIntrinsicWidth(): Int = GRID.toInt()
    override fun getIntrinsicHeight(): Int = GRID.toInt()
    override fun setColorFilter(filter: ColorFilter?) = Unit

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    protected companion object {
        const val GRID = 24f
    }
}

/** A rounded triangle against a bar: skip to the next, or mirrored for [direction] below zero, to the previous. */
internal class SkipGlyph(private val direction: Int) : GridGlyph() {
    override fun draw(canvas: Canvas) {
        val unit = bounds.width() / GRID
        paint.strokeWidth = 2f * unit
        canvas.save()
        if (direction < 0) canvas.scale(-1f, 1f, bounds.exactCenterX(), bounds.exactCenterY())
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat())
        path.rewind()
        path.moveTo(5f * unit, 6f * unit)
        path.lineTo(14f * unit, 12f * unit)
        path.lineTo(5f * unit, 18f * unit)
        path.close()
        path.addRect(17f * unit, 6f * unit, 19f * unit, 18f * unit, Path.Direction.CW)
        canvas.drawPath(path, paint)
        canvas.restore()
    }
}

/** Material's rounded play triangle, which parts into the two bars of pause. */
internal class PlayPauseGlyph : GridGlyph() {
    private var playing = false
    private var pause = 0f
    private var morph: ValueAnimator? = null

    /** What [path] was made for: the turning cookie under it is drawn every frame, the glyph mostly the same. */
    private var madeAt = Float.NaN
    private val madeIn = Rect()

    fun show(playing: Boolean, animate: Boolean) {
        if (this.playing == playing) return
        this.playing = playing
        morph?.cancel()
        val to = if (playing) 1f else 0f
        if (!animate) return stand(to)
        morph = ValueAnimator.ofFloat(pause, to).apply {
            duration = MORPH_MS
            addUpdateListener { stand(it.animatedValue as Float) }
            start()
        }
    }

    private fun stand(at: Float) {
        pause = at
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        if (madeAt != pause || madeIn != bounds) make()
        canvas.drawPath(path, paint)
    }

    private fun make() {
        madeAt = pause
        madeIn.set(bounds)
        val unit = bounds.width() / GRID
        paint.strokeWidth = 2f * unit
        path.rewind()
        for (half in 0 until PLAY.size / HALF) {
            for (corner in 0 until HALF / 2) {
                val at = half * HALF + 2 * corner
                val x = bounds.left + unit * (PLAY[at] + (PAUSE[at] - PLAY[at]) * pause)
                val y = bounds.top + unit * (PLAY[at + 1] + (PAUSE[at + 1] - PLAY[at + 1]) * pause)
                if (corner == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
        }
    }

    private companion object {
        const val MORPH_MS = 200L

        /** Both pictures on the grid, as two four-cornered halves, x then y. */
        const val HALF = 8
        val PLAY = floatArrayOf(8f, 5.5f, 13.5f, 8.75f, 13.5f, 15.25f, 8f, 18.5f, 13.5f, 8.75f, 19f, 12f, 19f, 12f, 13.5f, 15.25f)
        val PAUSE = floatArrayOf(7f, 6f, 9.5f, 6f, 9.5f, 18f, 7f, 18f, 14.5f, 6f, 17f, 6f, 17f, 18f, 14.5f, 18f)
    }
}
