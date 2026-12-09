package my.github.MrxSiN.pixellockscreenevolved.host

import android.annotation.SuppressLint
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout

/**
 * Where the preview's clock is moved by hand while the clock sheet's Position
 * tab is open: the whole band of the screen the lock screen preview stands in,
 * its empty sides included, not just the clock, which the preview draws at
 * about half its size.
 *
 * The zone is a plain transparent view over the activity's content, added as
 * the drag hint is ([PickerDragHint]); a touch landing in the preview's band
 * goes to the drag of the clock shown in the preview ([PickerClockDrag.shownIn]),
 * and one outside it, or one the clock does not take, falls through. Outside
 * the Position tab it is gone, and the preview takes its touches as the picker
 * made it.
 *
 * It covers the whole content and only remembers where the band is before each
 * draw: resizing it to the band laid the activity out again on every frame the
 * sheet animated, which made the tabs stutter going to and from Position.
 */
internal class PickerGestureZone(
    private val sheet: View,
    private val state: PickerClockState,
) {

    private val context = sheet.context
    private var root: FrameLayout? = null
    private var card: View? = null
    private val cardBounds = RectF()

    @SuppressLint("ClickableViewAccessibility")
    private val zone = View(context).apply {
        visibility = View.GONE
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        setOnTouchListener { view, event ->
            if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN && event.y !in cardBounds.top..cardBounds.bottom) return@setOnTouchListener false
            val drag = root?.let { PickerClockDrag.shownIn(it.rootView) } ?: return@setOnTouchListener false
            val taken = drag.onTouch(event)
            if (taken) view.parent?.requestDisallowInterceptTouchEvent(true)
            taken
        }
    }

    private val placing = ViewTreeObserver.OnPreDrawListener { place(); true }

    init {
        sheet.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) = attach()

            override fun onViewDetachedFromWindow(view: View) = detach()
        })
        if (sheet.isAttachedToWindow) attach()
    }

    private fun attach() {
        if (root != null) return
        val root = sheet.rootView.findViewById<View>(android.R.id.content) as? FrameLayout ?: return
        card = sheet.rootView.findViewById(PickerRows.resource(context, "id", PREVIEW_CARD)) ?: return
        this.root = root
        (zone.parent as? ViewGroup)?.removeView(zone)
        root.addView(zone, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.viewTreeObserver.addOnPreDrawListener(placing)
    }

    private fun detach() {
        val root = root ?: return
        root.viewTreeObserver.takeIf { it.isAlive }?.removeOnPreDrawListener(placing)
        root.removeView(zone)
        this.root = null
        card = null
    }

    /** Shows the zone while the Position tab is open, noting where the preview's band is; otherwise takes it away. */
    private fun place() {
        val root = root ?: return
        val card = card ?: return
        val open = state.isEditingPosition && sheet.isShown && card.isShown
        val wanted = if (open) View.VISIBLE else View.GONE
        if (zone.visibility != wanted) zone.visibility = wanted
        if (!open) return
        ViewBounds.inAncestor(root, card, cardBounds)
    }

    private companion object {
        const val PREVIEW_CARD = "lock_preview_card"
    }
}
