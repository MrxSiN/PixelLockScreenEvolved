package my.github.MrxSiN.pixellockscreenevolved.host

import android.annotation.SuppressLint
import android.content.Context

/**
 * The Notification pulse page's preview: SystemUI's lock screen preview with the edge light ([EdgeGlow]) drawn over
 * it at the screen's size and scaled into the card, so it looks as it will. It plays as the page opens and at each tap.
 */
@SuppressLint("ViewConstructor")
internal class PickerEdgePulsePreview(context: Context) : ScreenPreview(context, dozing = false) {

    private val glow = EdgeGlow(context) { screenCorner }

    init {
        addView(glow)
        contentDescription = DESCRIPTION
        setOnClickListener { glow.pulse() }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        postDelayed(glow::pulse, FIRST_PULSE_MS)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        glow.measure(MeasureSpec.makeMeasureSpec(screenWidth.toInt(), MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(screenHeight.toInt(), MeasureSpec.EXACTLY))
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        val scale = (bottom - top) / screenHeight
        glow.layout(0, 0, screenWidth.toInt(), screenHeight.toInt())
        glow.pivotX = 0f
        glow.pivotY = 0f
        glow.scaleX = scale
        glow.scaleY = scale
        glow.translationX = (right - left - screenWidth * scale) / 2f
    }

    private companion object {
        const val DESCRIPTION = "Notification pulse preview. Tap to play it."
        const val FIRST_PULSE_MS = 600L
    }
}
