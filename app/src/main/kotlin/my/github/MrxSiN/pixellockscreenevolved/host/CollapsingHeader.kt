package my.github.MrxSiN.pixellockscreenevolved.host

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout

import kotlin.math.roundToInt

/**
 * A page's pinned preview ([PickerPage.pinPreview]), [fullHeight] tall, that shrinks as the page scrolls under it
 * ([collapse]), as Wallpaper & style's own previews shrink: the [preview] in [holder] is scaled down about its top
 * middle rather than laid out again, so SystemUI's preview surface in it keeps its size, and [beside] it keeps its
 * size and stays level with the preview's middle; only the part the header still covers draws and takes touches. Nothing under it moves while it shrinks: the page's content is padded by [fullHeight] and
 * scrolls up exactly as the header gives way.
 */
@SuppressLint("ViewConstructor")
internal class CollapsingHeader(
    context: Context,
    holder: View,
    private val preview: View,
    private val beside: View?,
    private val fullHeight: Int,
) : FrameLayout(context) {

    private val minHeight = (fullHeight * MIN_SHARE).roundToInt()
    private val shownArea = Rect()

    /** How much of [fullHeight] the header covers now. */
    private var shown = fullHeight

    init {
        addView(holder, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, fullHeight))
    }

    /** Shrinks the header for content scrolled [scrollY] up. */
    fun collapse(scrollY: Int) {
        val next = (fullHeight - scrollY).coerceIn(minHeight, fullHeight)
        if (next == shown) return
        shown = next
        apply()
    }

    /** Applied once the children are laid out, as the preview's own width sets its pivot. */
    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        apply()
    }

    private fun apply() {
        val scale = shown / fullHeight.toFloat()
        preview.pivotX = preview.width / 2f
        preview.pivotY = 0f
        preview.scaleX = scale
        preview.scaleY = scale
        beside?.translationY = (shown - fullHeight) / 2f
        shownArea.set(0, 0, width, shown)
        clipBounds = shownArea
    }

    /** Touches below the part still shown fall through to the content scrolled under it. */
    override fun dispatchTouchEvent(event: MotionEvent): Boolean =
        if (event.actionMasked == MotionEvent.ACTION_DOWN && event.y > shown) false else super.dispatchTouchEvent(event)

    companion object {
        /** The smallest the header goes, as a share of its full height: enough to keep watching a change. */
        const val MIN_SHARE = 0.55f
    }
}
