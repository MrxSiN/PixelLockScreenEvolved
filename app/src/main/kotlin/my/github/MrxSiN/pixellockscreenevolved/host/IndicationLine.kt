package my.github.MrxSiN.pixellockscreenevolved.host

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.TimeInterpolator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.text.Editable
import android.text.TextWatcher
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator
import android.widget.LinearLayout
import android.widget.TextView

import java.lang.reflect.Constructor
import java.lang.reflect.Method

/**
 * One more line in SystemUI's indication area at the bottom of the lock screen (`KeyguardIndicationArea`), above its
 * own: a `KeyguardIndicationTextView` made the way the area makes its own lines (centred, live region,
 * `TextAppearance.Keyguard.BottomArea`, their side padding and text size). So it has SystemUI's colour, shadow and
 * type, and goes wherever the area goes: burn-in moves, the always-on display, unlock. Its text changes with the
 * choreography of the view's `switchIndication` (timings, SystemUI's own interpolators and distance), turned the
 * other way: the old line drops away, the new one comes down from above ([switchDown]). Where those interpolators
 * cannot be read it calls `switchIndication` itself, which rises.
 *
 * The area is looked for in [anchor]'s window when a line is first shown, and again when SystemUI takes the area
 * away (a new one is bound in its place). Lines a hot reload left ([TAG]) are taken out on the way.
 */
internal class IndicationLine(private val api: Api, private val anchor: View) {

    /**
     * SystemUI's indication area and text view types, the text view's `switchIndication`, and the interpolators it
     * moves with (`com.android.app.animation.Interpolators`, null where missing); [of] is null where the rest are.
     */
    class Api(val area: Class<*>, text: Class<*>, motion: Class<*>?) {
        val make: Constructor<*> = text.getConstructor(Context::class.java, AttributeSet::class.java)
        // (message, KeyguardIndication, end callback): the callback's type is a synthetic lambda, so found by shape.
        val switch: Method = text.declaredMethods.single {
            it.name == "switchIndication" && it.parameterCount == 3 && it.parameterTypes[0] == CharSequence::class.java
        }

        val emphasized = motion?.interpolator("EMPHASIZED")
        val linearOutSlowIn = motion?.interpolator("LINEAR_OUT_SLOW_IN")

        private fun Class<*>.interpolator(name: String): TimeInterpolator? =
            runCatching { getField(name).get(null) as TimeInterpolator }.getOrNull()

        companion object {
            fun of(classLoader: ClassLoader): Api? = runCatching {
                val motion = runCatching { classLoader.hostClass(INTERPOLATORS) }.getOrNull()
                Api(classLoader.hostClass(AREA), classLoader.hostClass(TEXT_VIEW), motion)
            }.getOrNull()
        }
    }

    private var line: TextView? = null
    private var shown: CharSequence? = null
    private var wanted: CharSequence? = null
    private var switching: Animator? = null

    /** SystemUI dropped the area: the line goes into the one it binds next, once laid out. */
    private val moved = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: View) = Unit
        override fun onViewDetachedFromWindow(view: View) {
            anchor.post { if (line === view && wanted != null) runCatching { show(wanted) } }
        }
    }

    /**
     * Brings the line down onto SystemUI's line under it. On the lock screen SystemUI shows its text in its second
     * line, which stands two lines tall with the text centred, so a line laid on top of it would float half a line
     * above; on the always-on display it uses the first, as tall as its text. Either way this line keeps the gap the
     * always-on display shows: it is pulled down by how far SystemUI's text sits below that line's top.
     */
    private val gap = View.OnLayoutChangeListener { area, _, _, _, _, _, _, _, _ -> runCatching { closeGap(area as ViewGroup) } }

    /** SystemUI's text may wrap or unwrap inside its two lines' height, which lays nothing out ("Extreme charging" does on a Pixel 11 Pro). */
    private val rewrapped = object : TextWatcher {
        override fun beforeTextChanged(text: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(text: CharSequence?, start: Int, before: Int, count: Int) {
            runCatching { (line?.parent as? ViewGroup)?.let(::closeGap) }
        }
        override fun afterTextChanged(text: Editable?) = Unit
    }
    private var followed = emptyList<TextView>()

    private fun closeGap(area: ViewGroup) {
        val view = line ?: return
        val below = (0 until area.childCount).map(area::getChildAt)
            .firstOrNull { it !== view && it.visibility == View.VISIBLE && api.make.declaringClass.isInstance(it) } as? TextView
        // A TextView's total top padding includes how far its gravity moves the text down.
        val shift = below?.let { it.totalPaddingTop - it.paddingTop } ?: 0
        val params = view.layoutParams as? LinearLayout.LayoutParams ?: return
        val moved = -shift - params.bottomMargin
        if (moved == 0) return
        params.bottomMargin = -shift
        view.layoutParams = params
        // Glides to its new place, unless its own text is on the move already.
        val glide = api.emphasized ?: return
        if (shown == null || switching?.isRunning == true) return
        switching = ObjectAnimator.ofFloat(view, View.TRANSLATION_Y, moved.toFloat(), 0f).setDuration(MOVE_MS).apply {
            interpolator = glide
            start()
        }
    }

    /** Shows [text] above SystemUI's lines, or takes the line away where null, as SystemUI changes its own. */
    fun show(text: CharSequence?) {
        wanted = text
        val view = line?.takeIf { it.isAttachedToWindow } ?: if (text == null) null else attach()
        if (view == null) {
            shown = null
            return
        }
        if (text?.toString() == shown?.toString()) return
        shown = text
        followSize(view)
        val emphasized = api.emphasized
        val linearOutSlowIn = api.linearOutSlowIn
        if (emphasized != null && linearOutSlowIn != null) switchDown(view, text, emphasized, linearOutSlowIn)
        else api.switch.invoke(view, text, null, null)
    }

    /**
     * `switchIndication`'s choreography, upside down: the old text fades in [FADE_OUT_MS] while it drops by SystemUI's
     * `keyguard_indication_y_translation` over [MOVE_MS]; then the new text comes down from that far above over
     * [MOVE_MS] and fades in over [FADE_IN_MS] after [FADE_IN_DELAY_MS]. Nothing new where the text goes away.
     */
    private fun switchDown(view: TextView, text: CharSequence?, emphasized: TimeInterpolator, linearOutSlowIn: TimeInterpolator) {
        switching?.cancel()
        val res = view.resources
        val id = res.getIdentifier(DISTANCE, "dimen", view.context.packageName)
        val distance = if (id != 0) res.getDimensionPixelSize(id).toFloat() else 0f
        val fadeOut = ObjectAnimator.ofFloat(view, View.ALPHA, 0f).setDuration(FADE_OUT_MS).apply { interpolator = FADE_OUT }
        val dropOut = ObjectAnimator.ofFloat(view, View.TRANSLATION_Y, 0f, distance).setDuration(MOVE_MS).apply { interpolator = emphasized }
        fadeOut.addListener(object : AnimatorListenerAdapter() {
            private var cancelled = false
            override fun onAnimationCancel(animation: Animator) {
                cancelled = true
            }
            override fun onAnimationEnd(animation: Animator) {
                if (cancelled) return
                view.text = text
                // As in SystemUI, the old text's drop gives way to the new text's arrival.
                if (!text.isNullOrEmpty()) dropOut.cancel()
            }
        })
        val set = AnimatorSet()
        if (text.isNullOrEmpty()) {
            set.playTogether(fadeOut, dropOut)
        } else {
            val comeIn = ObjectAnimator.ofFloat(view, View.TRANSLATION_Y, -distance, 0f).setDuration(MOVE_MS).apply { interpolator = emphasized }
            val fadeIn = ObjectAnimator.ofFloat(view, View.ALPHA, 1f).setDuration(FADE_IN_MS).apply {
                startDelay = FADE_IN_DELAY_MS
                interpolator = linearOutSlowIn
            }
            val arrive = AnimatorSet().apply { playTogether(comeIn, fadeIn) }
            set.playTogether(AnimatorSet().apply { playSequentially(fadeOut, arrive) }, dropOut)
        }
        set.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationCancel(animation: Animator) {
                view.translationY = 0f
            }
        })
        switching = set
        set.start()
    }

    /** Takes the line out of the area. */
    fun remove() {
        wanted = null
        line?.let {
            it.removeOnAttachStateChangeListener(moved)
            (it.parent as? View)?.removeOnLayoutChangeListener(gap)
            (it.parent as? ViewGroup)?.removeView(it)
        }
        follow(emptyList())
        switching?.cancel()
        switching = null
        line = null
        shown = null
    }

    private fun attach(): TextView? {
        val area = find(anchor.rootView) ?: return null
        (0 until area.childCount).map(area::getChildAt).filter { it.tag == TAG }.forEach(area::removeView)
        val lines = (0 until area.childCount).map(area::getChildAt).filter { api.make.declaringClass.isInstance(it) }.filterIsInstance<TextView>()
        val stock = lines.firstOrNull()
        val view = api.make.newInstance(area.context, null) as TextView
        view.tag = TAG
        view.gravity = android.view.Gravity.CENTER
        view.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        styleLikeStock(view)
        stock?.let { view.setPaddingRelative(it.paddingStart, 0, it.paddingEnd, 0) }
        area.addView(view, 0, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        view.addOnAttachStateChangeListener(moved)
        area.addOnLayoutChangeListener(gap)
        follow(lines)
        line = view
        shown = null
        return view
    }

    private fun follow(lines: List<TextView>) {
        followed.forEach { it.removeTextChangedListener(rewrapped) }
        followed = lines
        lines.forEach { it.addTextChangedListener(rewrapped) }
    }

    /**
     * The look SystemUI gives its own lines: the area's style, then the theme's `wallpaperTextColor`, which
     * `KeyguardIndicationController` colours them with, and where that is light (as `KeyguardIndicationTextView`
     * decides, by luminance over a half), the double-shadow style in that colour.
     */
    private fun styleLikeStock(view: TextView) {
        val res = view.resources
        val pkg = view.context.packageName
        val base = res.getIdentifier(STYLE, "style", pkg)
        if (base == 0) return
        view.setTextAppearance(base)
        val value = TypedValue()
        val attr = res.getIdentifier(TEXT_COLOUR, "attr", pkg)
        val colour = if (attr != 0 && view.context.theme.resolveAttribute(attr, value, true)) {
            ColorStateList.valueOf(if (value.resourceId != 0) view.context.getColor(value.resourceId) else value.data)
        } else {
            view.textColors
        }
        val shadowed = res.getIdentifier("$STYLE.DoubleShadow", "style", view.context.packageName)
        if (shadowed != 0 && Color.luminance(colour.defaultColor) > 0.5f) view.setTextAppearance(shadowed)
        view.setTextColor(colour)
    }

    /** SystemUI sizes its lines' text for the configuration (`KeyguardIndicationAreaBinder`); this one follows them. */
    private fun followSize(view: TextView) {
        val area = view.parent as? ViewGroup ?: return
        val stock = (0 until area.childCount).map(area::getChildAt).firstOrNull { it !== view && api.make.declaringClass.isInstance(it) } as? TextView ?: return
        if (stock.textSize != view.textSize) view.setTextSize(TypedValue.COMPLEX_UNIT_PX, stock.textSize)
    }

    private fun find(view: View): ViewGroup? {
        if (api.area.isInstance(view)) return view as ViewGroup
        if (view is ViewGroup) for (i in 0 until view.childCount) find(view.getChildAt(i))?.let { return it }
        return null
    }

    companion object {
        /** Marks the line in the area, this code's or one a hot reload replaced. */
        const val TAG = "pixel_lock_screen_evolved_indication_line"

        const val AREA = "com.android.systemui.keyguard.ui.view.KeyguardIndicationArea"
        const val TEXT_VIEW = "com.android.systemui.statusbar.phone.KeyguardIndicationTextView"
        const val INTERPOLATORS = "com.android.app.animation.Interpolators"
        private const val STYLE = "TextAppearance.Keyguard.BottomArea"
        private const val TEXT_COLOUR = "wallpaperTextColor"
        private const val DISTANCE = "keyguard_indication_y_translation"

        /** `KeyguardIndicationTextView.switchIndication`'s timings, in ms, and its fade-out curve. */
        private const val FADE_OUT_MS = 216L
        private const val MOVE_MS = 1000L
        private const val FADE_IN_DELAY_MS = 166L
        private const val FADE_IN_MS = 833L
        private val FADE_OUT = PathInterpolator(0f, 0f, 0.5f, 1f)
    }
}
