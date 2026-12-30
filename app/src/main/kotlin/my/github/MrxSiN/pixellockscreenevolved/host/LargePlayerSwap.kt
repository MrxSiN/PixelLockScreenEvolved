package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.res.Resources
import android.view.Choreographer

import java.lang.ref.WeakReference
import java.lang.reflect.Proxy
import java.util.WeakHashMap

import my.github.MrxSiN.pixellockscreenevolved.core.Logger
import my.github.MrxSiN.pixellockscreenevolved.hook.Hooks
import my.github.MrxSiN.pixellockscreenevolved.motion.ExpressiveSpring
import my.github.MrxSiN.pixellockscreenevolved.motion.SpringFollower
import my.github.MrxSiN.pixellockscreenevolved.motion.SystemMotion

/**
 * How one large card gives way to the next, in the manner of Material 3 Expressive. SystemUI's carousel alone draws a
 * straight curtain across two still cards. Here both let go of their edges as soon as they move, and stand apart as
 * containers of their own that narrow to a pill and grow out of one; what is on them fades and shrinks away with the
 * room it has; and as they land a spring brings the card back to its full size with a little bounce. The carousel's own
 * scrolling moves by the expressive spatial spring too.
 *
 * It also hands over between the large card and SystemUI's small one ([changed]), whose scenes would otherwise be drawn
 * over each other while the card is resized: the old controls fade first, and the sliver of the next player eases in.
 * The app's icon, the title and the output chip are on both, and SystemUI draws them on the large one all the way, so
 * only what this module adds to the large card fades ([LargePlayerControls.fade]); faded whole, it took the title with it until the card had landed.
 *
 * All of it follows from how far the carousel has scrolled, so a finger can hold it anywhere. It is drawn, not laid
 * out: nothing composes again on the way, and the notifications below stay put. Anything thrown turns this alone off for
 * the process, and leaves the curtain.
 */
internal class LargePlayerSwap(
    classLoader: ClassLoader,
    private val logger: Logger,
    private val compose: ComposeHost,
    private val controls: LargePlayerControls,
    private val deckOn: () -> Boolean,
) {
    private val function1 = classLoader.hostClass("kotlin.jvm.functions.Function1")
    private val modifierType = classLoader.hostClass("androidx.compose.ui.Modifier")
    private val then = modifierType.getMethod("then", modifierType)
    private val graphicsLayer = classLoader.hostClass("androidx.compose.ui.graphics.GraphicsLayerModifierKt")
        .getMethod("graphicsLayer", modifierType, function1)
    private val layerType = classLoader.hostClass("androidx.compose.ui.graphics.ReusableGraphicsLayerScope")
    private val float = Float::class.javaPrimitiveType
    private val setAlpha = layerType.getMethod("setAlpha", float)
    private val setScaleX = layerType.getMethod("setScaleX", float)
    private val setScaleY = layerType.getMethod("setScaleY", float)

    private val rectType = classLoader.hostClass("androidx.compose.ui.geometry.Rect")
    private val newRect = rectType.getConstructor(float, float, float, float)
    private val left = rectType.field("left")
    private val top = rectType.field("top")
    private val right = rectType.field("right")
    private val bottom = rectType.field("bottom")

    private val itemType = classLoader.hostClass("$CAROUSEL.CarouselItemDrawInfoImpl")
    private val maskRect = itemType.getMethod("getMaskRect")
    private val smallest = itemType.field("minSizeState\$delegate")
    private val largest = itemType.field("maxSizeState\$delegate")
    private val floatValue = smallest.type.getMethod("getFloatValue")

    private val pagerState = classLoader.hostClass("$CAROUSEL.CarouselState").field("pagerState")
    private val pagerType = classLoader.hostClass("androidx.compose.foundation.pager.PagerState")
    private val page = pagerType.getMethod("getCurrentPage")
    private val pageOffset = pagerType.getMethod("getCurrentPageOffsetFraction")
    /** What `scroll` hands on to; that one is short enough for its callers to have it built in, past any hook. */
    private val scroll = pagerType.declaredMethods.single { it.name == "scroll\$suspendImpl" }
    private val toItem = classLoader.hostClass("$CAROUSEL.CarouselState\$animateScrollToItem\$2\$1")
    private val toItemSpring = toItem.field("\$animationSpec")
    private val flingBehavior = classLoader.hostClass("$CAROUSEL.CarouselDefaults")
        .declaredMethods.single { it.name == "singleAdvanceFlingBehavior" }
    private val flingSpring = classLoader.hostClass("androidx.compose.foundation.gestures.snapping.SnapFlingBehavior").field("snapAnimationSpec")
    private val spatial: Any = classLoader.hostClass("androidx.compose.animation.core.SpringSpec")
        .getConstructor(float, float, Any::class.java)
        .newInstance(ExpressiveSpring.DEFAULT_SPATIAL.dampingRatio, ExpressiveSpring.DEFAULT_SPATIAL.stiffness, null)

    private val content = controls.composable("CardForegroundContent", controls.scopeType)
    private val viewModelAt = content.parameterTypes.indexOf(controls.viewModelType)
    private val modifierAt = content.parameterTypes.indexOf(modifierType)
    private val changedArgument = content.parameterTypes.indexOf(compose.composerType) + 1

    init {
        check(modifierAt >= 0 && content.parameterTypes[viewModelAt + 1] == Int::class.javaPrimitiveType) {
            "CardForegroundContent no longer takes a card index and a modifier"
        }
    }

    private var broken = false

    private fun on() = !broken && deckOn()

    private fun fail(error: Throwable) {
        if (broken) return
        broken = true
        logger.warn("The large player's cards change as SystemUI has them", error)
        controls.composeAgain()
    }

    /** The lock screen carousels' pagers by view model, and each card's layer by its index in them, the small one's by that inverted. */
    private val pagers = WeakHashMap<Any, WeakReference<Any>>()
    private val layers = WeakHashMap<Any, HashMap<Int, Any>>()

    /** How far the cards have let go of their edges: 0 at rest, 1 on the way, and a little under 0 as they land. */
    private val apart = SpringFollower(ExpressiveSpring.FAST_SPATIAL)
    private val shown = lazy(LazyThreadSafetyMode.NONE) { compose.state(0f) }
    private var frameAt = 0L

    /** Whether each lock screen carousel was last large; which way one last changed, and the seconds since, or NaN. */
    private val wereLarge = WeakHashMap<Any, Boolean>()
    private var toLarge = true
    private var changedAt = 0L
    private val age = lazy(LazyThreadSafetyMode.NONE) { compose.state(Float.NaN) }
    private val inset = INSET_DP * Resources.getSystem().displayMetrics.density
    private val frame = Choreographer.FrameCallback(::step)

    /** The lock screen carousel of [viewModel] is composing with [carouselState]. */
    fun composing(viewModel: Any, carouselState: Any) {
        val pager = pagerState.get(carouselState)!!
        if (pagers[viewModel]?.get() !== pager) pagers[viewModel] = WeakReference(pager)
    }

    /** The lock screen carousel of [viewModel] is composing, [large] or not: where that is a change, hands over, or is there at once with animations off. */
    fun changed(viewModel: Any, large: Boolean) {
        val was = wereLarge.put(viewModel, large)
        if (was == null || was == large || broken || SystemMotion.isReduced) return
        toLarge = large
        changedAt = System.nanoTime()
        compose.write(age.value, 0f)
        run()
    }

    /** The share of SystemUI's gap and small sizes a [large] carousel, or a small one, takes now. Read while composing. */
    fun sliver(large: Boolean): Float {
        val seconds = compose.read(age.value) as Float
        return LargePlayerLayout.sliver(large, if (large == toLarge) seconds else Float.NaN)
    }

    fun install(hooks: Hooks, paging: () -> Boolean) {
        controls.fade = layer { setAlpha.invoke(it, controls.heightAlpha() * if (on()) handover(large = true) else 1f) }
        hooks.replaceResult(maskRect) { item, _, rect -> if (on()) guarded(rect) { mask(item!!, rect!!) } else rect }
        hooks.replaceResult(flingBehavior) { _, _, fling ->
            if (paging() && flingSpring.declaringClass.isInstance(fling)) guarded(Unit) { flingSpring.set(fling, spatial) }
            fling
        }
        hooks.before(scroll) { _, args ->
            // The pager, the priority, what scrolls it, ...
            if (toItem.isInstance(args[2]) && on() && pagers.values.any { it.get() === args[0] }) {
                guarded(Unit) { toItemSpring.set(args[2], spatial) }
            }
        }
        hooks.replaceArguments(content) { _, args ->
            // Only the large presentation sets both flags. The low bit is the content composing itself again, with what
            // it was last handed.
            val large = args[viewModelAt + 2] == true && args[viewModelAt + 3] == true
            if ((args[changedArgument] as Int) and 1 != 0 || args[viewModelAt]!! !in controls.lockViewModels || !on()) return@replaceArguments args
            guarded(args) {
                val layer = layer(args[viewModelAt]!!, args[viewModelAt + 1] as Int, large)
                args.toMutableList().also {
                    it[modifierAt] = then.invoke(it[modifierAt], layer)
                    it[changedArgument] = (it[changedArgument] as Int) and ComposeHost.unmarked(modifierAt)
                }
            }
        }
    }

    private inline fun <T> guarded(otherwise: T, body: () -> T): T =
        runCatching(body).onFailure(::fail).getOrDefault(otherwise)

    /** What of a card shows: all the carousel lets show, less what the cards have let go of. */
    private fun mask(item: Any, rect: Any): Any {
        // Only the large player's carousel has cards narrow to nothing.
        val whole = floatValue.invoke(largest.get(item)) as Float
        if (whole <= 0f || floatValue.invoke(smallest.get(item)) as Float > 0f) return rect
        val from = left.getFloat(rect)
        val to = right.getFloat(rect)
        // A card out of sight says nothing of those in it.
        if (to - from <= 0f) return rect
        // The wider of the moving pair speaks for both: with more players, one further off keeps a sliver of its own.
        if (to - from >= whole / 2) lead(LargePlayerLayout.apart((to - from) / whole))
        val by = inset * (compose.read(shown.value) as Float).coerceAtLeast(0f)
        if (by == 0f) return rect
        val across = by.coerceAtMost((to - from) / 2)
        return newRect.newInstance(from + across, top.getFloat(rect) + by, to - across, bottom.getFloat(rect) - by)
    }

    /** One modifier for a card's presentation for good, so it compares equal from one composition to the next. */
    private fun layer(viewModel: Any, index: Int, large: Boolean): Any = layers.getOrPut(viewModel, ::HashMap).getOrPut(if (large) index else index.inv()) {
        val owner = WeakReference(viewModel)
        layer { layer -> owner.get()?.let { draw(it, index, large, layer) } }
    }

    /** A modifier that has [draw] set up the layer it draws in, equal only to itself. */
    private fun layer(draw: (Any) -> Unit): Any {
        val block = Proxy.newProxyInstance(function1.classLoader, arrayOf(function1)) { proxy, method, args ->
            when (method.name) {
                "invoke" -> {
                    guarded(Unit) { draw(args[0]) }
                    Unit
                }
                "equals" -> proxy === args?.firstOrNull()
                "hashCode" -> System.identityHashCode(proxy)
                else -> "LargePlayerSwap.layer"
            }
        }
        return graphicsLayer.invoke(null, controls.modifierCompanion, block)!!
    }

    private fun handover(large: Boolean) = LargePlayerLayout.handover(large == toLarge, compose.read(age.value) as Float)

    private fun draw(viewModel: Any, index: Int, large: Boolean, layer: Any) {
        if (!on()) return
        if (!large) {
            setAlpha.invoke(layer, handover(large = false))
            return
        }
        val pager = pagers[viewModel]?.get() ?: return
        val away = index - (page.invoke(pager) as Int) - (pageOffset.invoke(pager) as Float)
        setAlpha.invoke(layer, LargePlayerLayout.contentAlpha(away))
        val scale = 1f - SHRINK * (compose.read(shown.value) as Float)
        setScaleX.invoke(layer, scale)
        setScaleY.invoke(layer, scale)
    }

    /** Sends the spring after [target], a frame at a time until it rests there. Main thread, as drawing is. */
    private fun lead(target: Float) {
        apart.target = target
        if (!apart.resting) run()
    }

    private fun run() {
        if (frameAt != 0L) return
        frameAt = System.nanoTime()
        Choreographer.getInstance().postFrameCallback(frame)
    }

    private fun step(now: Long) {
        if (SystemMotion.isReduced) apart.snap() else apart.advance((now - frameAt) / NANOS)
        guarded(Unit) {
            compose.write(shown.value, apart.value)
            if (changedAt != 0L) {
                val seconds = (now - changedAt) / NANOS
                if (seconds >= LargePlayerLayout.HANDOVER) changedAt = 0L
                compose.write(age.value, if (changedAt == 0L) Float.NaN else seconds.coerceAtLeast(0f))
            }
        }
        frameAt = if (broken || apart.resting && changedAt == 0L) 0L else now
        if (frameAt != 0L) Choreographer.getInstance().postFrameCallback(frame)
    }

    private companion object {
        const val CAROUSEL = "androidx.compose.material3.carousel"

        /** How far a moving card stands off every edge; two of them make the gap between the cards. */
        const val INSET_DP = 7f

        /** How much smaller what is on a card is drawn as it moves. */
        const val SHRINK = 0.12f

        const val NANOS = 1e9f
    }
}
