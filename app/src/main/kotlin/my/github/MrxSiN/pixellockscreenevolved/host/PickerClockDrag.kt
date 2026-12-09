package my.github.MrxSiN.pixellockscreenevolved.host

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction

import kotlin.math.abs

/**
 * Moves the large clock itself in Wallpaper & style's preview while the clock
 * sheet's Position tab is open ([PickerClockState.isEditingPosition]) and the
 * position is placed, not adaptive.
 *
 * One finger drags it up and down: the real face follows the finger one to
 * one ([ClockLayout.dragTo]), within the band the lock screen allows,
 * stretching a little and no further past its ends. Near an anchor
 * ([ClockPosition.ANCHORS]: the top, the quarters, the bottom) it snaps to
 * it, with the system's segment tick and a guide across the preview where
 * the clock's middle lands.
 *
 * The drag is taken anywhere in the band the preview stands in, its sides
 * included ([PickerGestureZone], which hands its touches to [onTouch]), not
 * only on the clock: the preview is small.
 *
 * Let go, the clock settles on the spatial spring where it was left, and the
 * position is chosen ([PickerClockState.choosePosition]) until Apply or Back.
 * TalkBack and switch access move it from anchor to anchor, and hear where it
 * landed.
 */
internal class PickerClockDrag(
    private val face: ClockFaceAdapter,
    private val state: PickerClockState,
) {

    private val view = face.view
    private val layout = face.clockLayout
    private val guide = Guide()
    private val touchSlop = ViewConfiguration.get(view.context).scaledTouchSlop

    private var moving = false

    // A one-finger drag.
    private var startY = 0f
    private var startTop = 0f
    private var snapped = -1

    private var downY = 0f
    private var moved = false

    /** The preview's drawn scale against its own pixels, read as a gesture starts. */
    private var scale = 1f
    private val parentBounds = RectF()

    /** Whether the clock answers touch: the Position tab is open, the face can be placed, and it is not adaptive. */
    private val canMove: Boolean
        get() = state.isEditingPosition && layout.isMovable && layout.faceHeight > 0f && !state.shownPosition().adaptive

    fun install() {
        view.accessibilityDelegate = Accessibility()
        synchronized(drags) { drags[view] = this }
    }

    /** Takes a touch of the preview's band ([PickerGestureZone]); whether it is the clock's. */
    fun onTouch(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!canMove) return false
                val parent = view.parent as? View ?: return false
                ViewBounds.inWindow(parent, parentBounds)
                scale = if (parent.height > 0) (parentBounds.height() / parent.height).takeIf { it > 0f } ?: 1f else 1f
                moving = true
                startY = event.rawY
                downY = event.rawY
                startTop = view.top + view.translationY
                snapped = -1
                moved = false
                return true
            }
            MotionEvent.ACTION_MOVE -> if (moving) {
                if (abs(event.rawY - downY) > touchSlop) moved = true
                layout.dragTo(follow(startTop + (event.rawY - startY) / scale))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (moving) finishMove()
        }
        return true
    }

    private fun finishMove() {
        moving = false
        val share = if (snapped >= 0) ClockPosition.ANCHORS[snapped] else layout.shareAt(view.top + view.translationY).coerceIn(0f, 1f)
        guide.hide()
        val before = state.shownPosition()
        state.choosePosition(before.copy(share = share, adaptive = false))
        layout.endDrag()
        if (moved) view.announceForAccessibility(ClockPosition.nameOf(share))
    }

    /** Where the face's top goes for a finger asking for [wanted]: snapped to an anchor near it, held back past the ends. */
    private fun follow(wanted: Float): Float {
        val top = layout.topAt(0f)
        val bottom = layout.topAt(1f)
        val snapDistance = SNAP_DP * view.resources.displayMetrics.density
        var nearest = -1
        for (i in ClockPosition.ANCHORS.indices) {
            if (abs(layout.topAt(ClockPosition.ANCHORS[i]) - wanted) < snapDistance) nearest = i
        }
        if (nearest != snapped) {
            snapped = nearest
            if (nearest >= 0) view.performHapticFeedback(HapticFeedbackConstants.SEGMENT_TICK)
        }
        if (nearest >= 0) {
            val anchorTop = layout.topAt(ClockPosition.ANCHORS[nearest])
            guide.showLevel(anchorTop + layout.faceHeight / 2f)
            return anchorTop
        }
        guide.hide()
        return when {
            wanted < top -> top - (top - wanted) * OVERSTRETCH
            wanted > bottom -> bottom + (wanted - bottom) * OVERSTRETCH
            else -> wanted
        }
    }

    /** Moves the clock one anchor up or down, for those who cannot drag. */
    private fun step(by: Int): Boolean {
        if (!canMove) return false
        val position = state.shownPosition()
        val anchors = ClockPosition.ANCHORS
        var index = anchors.indices.minByOrNull { abs(anchors[it] - position.share) } ?: return false
        index = (index + by).coerceIn(0, anchors.lastIndex)
        state.choosePosition(position.copy(share = anchors[index]))
        view.announceForAccessibility(ClockPosition.nameOf(anchors[index]))
        return true
    }

    private inner class Accessibility : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            if (!canMove) return
            info.addAction(AccessibilityAction(AccessibilityAction.ACTION_SCROLL_UP.id, MOVE_UP))
            info.addAction(AccessibilityAction(AccessibilityAction.ACTION_SCROLL_DOWN.id, MOVE_DOWN))
        }

        override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean = when (action) {
            AccessibilityAction.ACTION_SCROLL_UP.id -> step(-1)
            AccessibilityAction.ACTION_SCROLL_DOWN.id -> step(1)
            else -> super.performAccessibilityAction(host, action, args)
        }
    }

    /**
     * A level line across the preview where a dragged clock's middle stands on
     * an anchor, in the preview's overlay, in the system's accent. The overlay
     * is drawn at the preview's scale, about half the screen's, so the line is
     * drawn that much thicker, to read at its size.
     */
    private inner class Guide : Drawable() {
        private val density = view.resources.displayMetrics.density
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = view.context.getColor(android.R.color.system_accent1_300)
            strokeCap = Paint.Cap.ROUND
            alpha = LEVEL_ALPHA
        }
        private var y = 0f
        private var shown = false

        /** A level line where a dragged clock's middle stands, at [at]. */
        fun showLevel(at: Float) {
            y = at
            val parent = view.parent as? View ?: return
            if (!shown) {
                shown = true
                setBounds(0, 0, parent.width, parent.height)
                parent.overlay.add(this)
            }
            invalidateSelf()
        }

        fun hide() {
            if (!shown) return
            shown = false
            (view.parent as? View)?.overlay?.remove(this)
        }

        override fun draw(canvas: Canvas) {
            // Screen pixels in the preview's: what the preview's scale takes away is given back.
            line.strokeWidth = GUIDE_DP * density / scale
            val inset = bounds.width() * GUIDE_INSET
            canvas.drawLine(bounds.left + inset, y, bounds.right - inset, y, line)
        }

        override fun setAlpha(alpha: Int) = Unit

        override fun setColorFilter(colorFilter: ColorFilter?) = Unit

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    companion object {
        /** Every preview clock's drag, by its face, without keeping either alive. */
        private val drags = java.util.WeakHashMap<View, PickerClockDrag>()

        /** The drag of the clock shown in the preview of the window whose root view is [root], if one is. */
        fun shownIn(root: View): PickerClockDrag? = synchronized(drags) {
            drags.entries.firstOrNull { (face, _) -> face.isAttachedToWindow && face.isShown && face.rootView === root }?.value
        }

        /** How near an anchor, in dp of the preview, the clock snaps to it. */
        private const val SNAP_DP = 12f

        /** How far the clock follows a finger past the band's ends: a rubber band, not a wall. */
        private const val OVERSTRETCH = 0.25f


        private const val GUIDE_DP = 1.5f
        private const val GUIDE_INSET = 0.06f
        private const val LEVEL_ALPHA = 160

        private const val MOVE_UP = "Move clock up"
        private const val MOVE_DOWN = "Move clock down"
    }
}
