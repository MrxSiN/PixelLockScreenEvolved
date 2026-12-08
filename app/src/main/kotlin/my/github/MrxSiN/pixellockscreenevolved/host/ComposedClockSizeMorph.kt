package my.github.MrxSiN.pixellockscreenevolved.host

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.animation.AnimationUtils

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

import my.github.MrxSiN.pixellockscreenevolved.motion.ExpressiveSpring
import my.github.MrxSiN.pixellockscreenevolved.motion.SystemMotion

/**
 * Resizes one clock into the other as Android 17's composed lock screen changes clock size, when the first
 * notification arrives or the last one goes.
 *
 * The scene fades the face being left out where it stands and slides the other in from above (its holder runs
 * from above the screen to its place in 0.25 s on a Pixel 8 Pro, over 0.5 s on a Pixel 11 Pro), fading it in
 * through a Compose layer of its own that views can neither see nor undo, and clipping it to its own bounds. So
 * the time vanished in one place and, once that fade was done, popped in at another. Here the face being left is
 * hidden at once and the arriving face's time is drawn where, and as large as, the time just left, then carried to
 * its own place on the expressive spatial spring; its place is read afresh before every frame, so the scene's
 * slide is followed rather than added to, and the move waits while the scene still slides the face in fast, so
 * the time never heads for a place still on its way. The rest of the face, its date, fades in around it.
 *
 * The arriving face is drawn meanwhile in the window's overlay, above the scene's fade, in a layer of its own so
 * the depth effect's eraser (its foreground) still cuts the subject out of the time as it moves; the face itself
 * is hidden. It goes back to drawing itself only once the spring has settled and the scene has stopped moving it,
 * the two then drawing the same pixels, so the hand-over shows nothing.
 *
 * A face turned by its position ([ClockLayout.rotation]) turns on the way, as it moves and resizes.
 */
internal class ComposedClockSizeMorph {

    private var running: Run? = null

    fun start(from: ClockFaceAdapter, to: ClockFaceAdapter) {
        running?.finish()
        to.view.transitionAlpha = 1f
        if (SystemMotion.isReduced) return
        run(Box.of(from.timeView) ?: return, from, to)
    }

    private fun run(origin: Box, from: ClockFaceAdapter, to: ClockFaceAdapter) {
        running = Run(origin, from, to).also { it.begin() }
    }

    /** Where a time stands in the window: its middle, its size there, and how far it is turned. */
    private class Box(var x: Float, var y: Float, var width: Float, var height: Float, var degrees: Float) {
        companion object {
            private val matrix = Matrix()
            private val values = FloatArray(9)
            private val point = FloatArray(2)

            /** [view]'s box in the window, as drawn this frame; null before it is laid out. */
            fun of(view: View): Box? {
                if (view.width == 0 || view.height == 0) return null
                ViewBounds.toWindow(view, matrix, beforeDraw = true)
                return box(matrix, view.width / 2f, view.height / 2f, view.width.toFloat(), view.height.toFloat(), Box(0f, 0f, 0f, 0f, 0f))
            }

            /** Writes into [out] the box a [width] by [height] rectangle centred on ([x], [y]) is drawn as through [matrix]. */
            fun box(matrix: Matrix, x: Float, y: Float, width: Float, height: Float, out: Box): Box {
                matrix.getValues(values)
                point[0] = x
                point[1] = y
                matrix.mapPoints(point)
                val scaleX = hypot(values[Matrix.MSCALE_X], values[Matrix.MSKEW_Y])
                val scaleY = hypot(values[Matrix.MSKEW_X], values[Matrix.MSCALE_Y])
                out.x = point[0]
                out.y = point[1]
                out.width = width * scaleX
                out.height = height * scaleY
                out.degrees = Math.toDegrees(atan2(values[Matrix.MSKEW_Y], values[Matrix.MSCALE_X]).toDouble()).toFloat()
                return out
            }
        }
    }

    private inner class Run(private val origin: Box, private val from: ClockFaceAdapter, private val to: ClockFaceAdapter) {
        private val face = to.view
        private val time = to.timeView
        private val host: View = face.rootView
        private val toWindow = Matrix()
        private val fromWindow = Matrix()
        private val hostFromWindow = Matrix()
        private val point = FloatArray(2)

        /** Where the time's own face puts it this frame, written again before every frame. */
        private val place = Box(0f, 0f, 0f, 0f, 0f)
        private var lastY = Float.NaN

        /** Frames the scene has drawn, where the scene first put the time, and the farthest it has carried it from there. */
        private var frames = 0
        private var firstY = 0f
        private var farthest = 0f

        /** Where the time was drawn last frame, for a morph back from there. */
        private val drawn = Box(0f, 0f, 0f, 0f, 0f)
        private var progress = 0f

        /** How far the move along has run, in seconds of its spring, and the frame it was last advanced at. */
        private var moveSeconds = 0f
        private var lastFrameMillis = -1L
        private var faded = 0f
        private var settled = false
        private var animator: ValueAnimator? = null
        private val around: List<View> = (face as? ViewGroup)
            ?.let { group -> (0 until group.childCount).map(group::getChildAt) }.orEmpty()
            .filter { it !== time }

        /**
         * The face's own groups between the time and the face that clip their children: the time drawn as large
         * as, and where, the time just left lies mostly outside the face, and was cut away. Unclipped meanwhile.
         */
        private val clipping: List<ViewGroup> = generateSequence(time.parent as? ViewGroup) { group ->
            if (group === face) null else group.parent as? ViewGroup
        }.filter { it.clipChildren }.toList()

        /** The face as drawn in the overlay this frame: its own pixels to the host's; set once it is laid out. */
        private val drawing = Matrix()
        private var placed = false

        /** Draws the face through [drawing], in a layer of its own so its eraser cuts only the face. */
        private val stand = object : Drawable() {
            override fun draw(canvas: Canvas) {
                if (!placed) return
                val checkpoint = canvas.saveLayer(null, null)
                canvas.concat(drawing)
                face.draw(canvas)
                canvas.restoreToCount(checkpoint)
            }

            override fun setAlpha(alpha: Int) = Unit
            override fun setColorFilter(colorFilter: ColorFilter?) = Unit
            @Deprecated("Deprecated in Java")
            override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
        }

        private val placing = ViewTreeObserver.OnPreDrawListener {
            frames++
            apply()
            true
        }

        /**
         * The window's observer [placing] is added to, kept to take it off again: the scene can detach [to] before
         * the morph ends (a notification gone as soon as it came), and a detached view hands out a floating observer
         * instead, so the listener stayed and hid [from] before every frame, the large clock missing until rebuilt.
         */
        private var observer: ViewTreeObserver? = null

        fun begin() {
            clipping.forEach { it.clipChildren = false }
            stand.setBounds(0, 0, host.width, host.height)
            host.overlay.add(stand)
            observer = face.viewTreeObserver.also { it.addOnPreDrawListener(placing) }
            animator = MOVE.animator(
                update = { seconds ->
                    progress = MOVE.valueAt(seconds)
                    faded = FADE.valueAt(seconds).coerceIn(0f, 1f)
                    face.invalidate()
                },
                end = {
                    progress = 1f
                    faded = 1f
                    settled = true
                    face.invalidate()
                },
            ).apply { start() }
            apply()
        }

        /**
         * Draws the time between the box of the time just left and the box its own face puts it in this frame:
         * its middle, its size and its turn each part of the way. Worked out in the face's own pixels, as the
         * time's view properties are, so the scene's moves of the face are taken out. Once the spring has settled
         * and the scene has left the face where it was the frame before, the face draws itself again.
         */
        private fun apply() {
            if (!face.isAttachedToWindow) return if (from.view.isAttachedToWindow) turnBack() else finish()
            for (view in around) view.alpha = faded
            val parent = time.parent as? View ?: return
            val width = time.width.toFloat()
            val height = time.height.toFloat()
            if (width == 0f || height == 0f) return
            // Hidden as the time arriving is first drawn over it, not before: hidden at once, nothing showed a frame.
            from.view.transitionAlpha = 0f
            face.transitionAlpha = 0f
            ViewBounds.toWindow(parent, toWindow, beforeDraw = true)
            if (!toWindow.invert(fromWindow)) return
            val middleX = time.left + width / 2
            val middleY = time.top + height / 2
            Box.box(toWindow, middleX, middleY, width, height, place)
            val parentScale = place.width / width
            if (!(parentScale > 0f)) return
            if (turnedBack()) return turnBack()
            val step = abs(place.y - lastY)
            val resting = step < SETTLED_PX
            lastY = place.y
            // The move's own clock runs only while the scene is not sliding the face in: carried toward a place still
            // on its way down from above, the time rose toward it, then dropped as the slide caught up.
            val now = AnimationUtils.currentAnimationTimeMillis()
            if (lastFrameMillis >= 0L && !(step > SLIDE_DP * face.resources.displayMetrics.density)) {
                moveSeconds += (now - lastFrameMillis) / MILLIS_PER_SECOND
            }
            lastFrameMillis = now
            val moved = MOVE.valueAt(moveSeconds)
            val moveDone = moveSeconds * MILLIS_PER_SECOND >= MOVE.settleMillis
            if (settled && moveDone && resting) return finish()
            // A spring is not done or the scene still moves the face: look again next frame, whatever else redraws.
            if (settled || !moveDone) face.postInvalidateOnAnimation()
            point[0] = lerp(origin.x, place.x, moved)
            point[1] = lerp(origin.y, place.y, moved)
            fromWindow.mapPoints(point)
            time.pivotX = width / 2
            time.pivotY = height / 2
            time.translationX = point[0] - middleX
            time.translationY = point[1] - middleY
            time.scaleX = lerp(origin.width, place.width, progress) / (width * parentScale)
            time.scaleY = lerp(origin.height, place.height, progress) / (height * parentScale)
            time.rotation = (origin.degrees - place.degrees) * (1f - progress)
            drawn.x = lerp(origin.x, place.x, moved)
            drawn.y = lerp(origin.y, place.y, moved)
            drawn.width = lerp(origin.width, place.width, progress)
            drawn.height = lerp(origin.height, place.height, progress)
            drawn.degrees = lerp(origin.degrees, place.degrees, progress)

            ViewBounds.toWindow(face, drawing, beforeDraw = true)
            ViewBounds.toWindow(host, hostFromWindow, beforeDraw = true)
            if (!hostFromWindow.invert(hostFromWindow)) return
            drawing.postConcat(hostFromWindow)
            placed = true
            stand.invalidateSelf()
        }

        /**
         * Whether the scene has carried the time back more than halfway to where it first put it. Counted from the
         * second frame: the scene lays the arriving face out only then, and before it the face stands wherever it
         * stood last, which looked like the slide coming back.
         */
        private fun turnedBack(): Boolean {
            if (frames <= FIRST_PLACED_FRAME) {
                firstY = place.y
                return false
            }
            val travelled = abs(place.y - firstY)
            farthest = maxOf(farthest, travelled)
            return farthest > MOVED_DP * face.resources.displayMetrics.density && travelled < farthest / 2
        }

        /**
         * The scene changed its mind before this morph was done (the notification went as soon as it came, or one
         * came as the last went): it brings [from] back without attaching it anew, carries [to] back the way it came
         * and drops it. Seen as [to] dropped while [from] stays, or [to] carried back more than halfway to where it came from; the
         * time is then carried from where it was drawn back into [from], rather than left on its way out with [from]
         * hidden until [to] went, when the clock popped in.
         */
        private fun turnBack() {
            if (!placed) return finish()
            val origin = Box(drawn.x, drawn.y, drawn.width, drawn.height, drawn.degrees)
            finish()
            run(origin, to, from)
        }

        fun finish() {
            if (running !== this) return
            running = null
            animator?.cancel()
            observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(placing)
            host.overlay.remove(stand)
            time.translationX = 0f
            time.translationY = 0f
            time.scaleX = 1f
            time.scaleY = 1f
            time.rotation = 0f
            time.resetPivot()
            for (view in around) view.alpha = 1f
            clipping.forEach { it.clipChildren = true }
            face.transitionAlpha = 1f
            // Hidden only while the scene fades it out, well inside the morph: the scene can show the same view
            // again without attaching it anew, and kept hidden, a clock went missing.
            from.view.transitionAlpha = 1f
        }
    }

    private companion object {
        val MOVE = ExpressiveSpring.DEFAULT_SPATIAL
        val FADE = ExpressiveSpring.DEFAULT_EFFECTS

        /** How little the scene may move the face between two frames for it to count as at rest, in pixels. */
        const val SETTLED_PX = 0.5f

        /** How far the scene must move the face in one frame, in dp, for it to count as sliding it in. */
        const val SLIDE_DP = 2f

        const val MILLIS_PER_SECOND = 1000f

        /**
         * How far the scene must have carried the arriving time, in dp, before carrying it back more than halfway to
         * where it started counts as the change undone. Its slide in runs one way; waking from the always-on display
         * it overshoots and comes back, but never halfway.
         */
        const val MOVED_DP = 16f

        /** The frame the scene first lays the arriving face out in: placing it before then is the morph's own. */
        const val FIRST_PLACED_FRAME = 2

        fun lerp(from: Float, to: Float, t: Float): Float = from + (to - from) * t
    }
}
