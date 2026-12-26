package my.github.MrxSiN.pixellockscreenevolved.host

import android.annotation.SuppressLint
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup

/**
 * Where the charge is drawn on the always-on display ([ChargeEffects.drawAod]): over the whole lock screen window,
 * as SystemUI may hide the lock icon there, and [VisualizerRing] with it. Only there: awake it is gone, so it never
 * stands over the shade or an app. It takes no touches and is hidden from accessibility.
 *
 * It is drawn at the front, over SystemUI's black reveal scrim, by [onStage], which [VisualizerRing] owns and guards.
 */
@SuppressLint("ViewConstructor")
internal class ChargeStage(root: ViewGroup, private val onStage: (Canvas) -> Unit) : View(root.context) {

    private var shown = false

    init {
        tag = TAG
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        isClickable = false
        isFocusable = false
        visibility = GONE
        alpha = 0f
        // One a hot reload replaced is taken off.
        (0 until root.childCount).map(root::getChildAt).filter { it.tag == TAG }.forEach(root::removeView)
        root.addView(this, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    /** Fades in as the always-on display settles, and out, quicker, as the screen wakes; [atOnce] as an event is on screen, which the lock icon takes over from here or hands to here. */
    fun show(on: Boolean, atOnce: Boolean) {
        if (on == shown) return
        shown = on
        if (on) {
            visibility = VISIBLE
            if (atOnce) alpha = 1f
            animate().alpha(1f).setStartDelay(SETTLE_MS).setDuration(IN_MS).withEndAction(null)
        } else if (atOnce) {
            animate().cancel()
            alpha = 0f
            visibility = GONE
        } else {
            animate().alpha(0f).setStartDelay(0).setDuration(OUT_MS).withEndAction { visibility = GONE }
        }
    }

    fun dispose() {
        animate().cancel()
        (parent as? ViewGroup)?.removeView(this)
    }

    override fun onDraw(canvas: Canvas) = onStage(canvas)

    private companion object {
        const val TAG = "pixel_lock_screen_evolved_charge_stage"
        /** Lets SystemUI's own sleep animation lead. */
        const val SETTLE_MS = 350L
        const val IN_MS = 500L
        const val OUT_MS = 150L
    }
}
