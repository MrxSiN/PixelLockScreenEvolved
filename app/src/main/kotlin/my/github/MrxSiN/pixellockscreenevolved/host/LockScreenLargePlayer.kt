package my.github.MrxSiN.pixellockscreenevolved.host

import android.view.View
import android.view.ViewGroup

import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.lang.reflect.Proxy

import my.github.MrxSiN.pixellockscreenevolved.core.Logger
import my.github.MrxSiN.pixellockscreenevolved.hook.HostPatch
import my.github.MrxSiN.pixellockscreenevolved.hook.Hooks

/**
 * Grows the lock screen's media player into a large card filled with the album art, where the album art's style
 * asks for it ([NowPlayingArtStyle.largePlayer]): SystemUI's own player, in the presentation it already draws for
 * the Glanceable Hub, rather than anything drawn over it.
 *
 * Android 17's player is Compose (`remedia`): the lock screen calls its `Media` composable with the `Default`
 * presentation at the `LOCKSCREEN` location, the hub with `Large`. Each call at the lock screen is handed `Large`
 * instead while the setting is on, read from [NowPlayingBackdrop.largePlayer], which follows it. The shade and Quick
 * Settings keep their own. The composable's parameters carry Dagger's generated provider types, renumbered from
 * build to build, so its overloads are found by the two enum types they take, not by signature.
 *
 * The large card is as tall as the screen is wide, and on a Pixel 8 Pro it ran down onto the lock icon. So its
 * modifier also reports where the card's top stands ([Fit]) and, from then on, caps its height to end a little above
 * the lock icon, the art cropped to fit. Where any of that cannot be found the card is left as SystemUI sizes it.
 */
internal class LockScreenLargePlayer(private val hooks: Hooks, private val logger: Logger) : HostPatch {

    override fun install(classLoader: ClassLoader) {
        val style = classLoader.hostClass(STYLE)
        val location = classLoader.hostClass(LOCATION)
        val large = style.enumConstants.single { (it as Enum<*>).name == "Large" }
        val lockScreen = location.enumConstants.single { (it as Enum<*>).name == "LOCKSCREEN" }
        val entries = classLoader.hostClass(MEDIA).declaredMethods.filter { method ->
            method.name == "Media" && method.parameterTypes.count { it == style } == 1 && method.parameterTypes.count { it == location } == 1
        }
        check(entries.isNotEmpty()) { "No Media composable takes a presentation and a location" }
        // Looked up as the lock screen first shows the large player, not as SystemUI starts.
        val fit by lazy(LazyThreadSafetyMode.NONE) {
            runCatching { Fit(classLoader) }.onFailure { logger.warn("The large player cannot be fitted above the lock icon", it) }.getOrNull()
        }
        for (method in entries) {
            val styleAt = method.parameterTypes.indexOf(style)
            val locationAt = method.parameterTypes.indexOf(location)
            val modifierAt by lazy(LazyThreadSafetyMode.NONE) { fit?.let { method.parameterTypes.indexOf(it.modifierType) } ?: -1 }
            hooks.replaceArguments(method) { _, args ->
                if (!NowPlayingBackdrop.largePlayer || args[locationAt] !== lockScreen) return@replaceArguments args
                args.toMutableList().also {
                    it[styleAt] = large
                    val at = modifierAt
                    if (at >= 0) fit?.let { f -> it[at] = f.apply(it[at]) }
                }
            }
        }
        logger.info("Large media player ready on ${entries.size} entry points")
    }

    /** Caps the large card's height so it ends [GAP_DP] above the lock icon, from where the card's top last stood. */
    private class Fit(classLoader: ClassLoader) {
        val modifierType: Class<*> = classLoader.hostClass(MODIFIER)
        private val heightIn: Method = classLoader.hostClass(SIZE_KT)
            .getMethod("heightIn-VpY3zN4", modifierType, Float::class.javaPrimitiveType, Float::class.javaPrimitiveType)
        private val function1 = classLoader.hostClass(FUNCTION1)
        private val positioned: Method = classLoader.hostClass(POSITIONED_KT).getMethod("onGloballyPositioned", modifierType, function1)
        private val boundsInWindow: Method = classLoader.hostClass(COORDINATES_KT)
            .getMethod("boundsInWindow", classLoader.hostClass(COORDINATES), Boolean::class.javaPrimitiveType)
        private val rectTop = classLoader.hostClass(RECT).getField("top")

        /** Where the card's top stood in the window as last laid out, in pixels; NaN until it has been. Main thread. */
        private var cardTop = Float.NaN
        private var icon: WeakReference<View>? = null
        private val where = IntArray(2)

        /** One listener for every call, so the modifier compares equal from one composition to the next. */
        private val watcher: Any = Proxy.newProxyInstance(classLoader, arrayOf(function1)) { proxy, method, args ->
            when (method.name) {
                "invoke" -> {
                    runCatching { cardTop = rectTop.getFloat(boundsInWindow.invoke(null, args[0], false)) }
                    null
                }
                "equals" -> proxy === args?.firstOrNull()
                "hashCode" -> System.identityHashCode(proxy)
                else -> "LockScreenLargePlayer.watcher"
            }
        }

        /** The last call's modifier, cap and answer: a composition that brings the same pair is answered again. */
        private var lastIn: Any? = null
        private var lastMost = Float.NaN
        private var lastOut: Any? = null

        /** [modifier] reporting the card's place and, once that is known, capped to end above the lock icon. */
        fun apply(modifier: Any?): Any? {
            val most = mostHeightDp()
            // NaN never equals NaN, so the uncapped answer is matched by its own test.
            if (modifier === lastIn && lastOut != null && (most == lastMost || most.isNaN() && lastMost.isNaN())) return lastOut
            val watched = positioned.invoke(null, modifier, watcher)
            val out = if (most.isNaN()) watched else heightIn.invoke(null, watched, Float.NaN, most)
            lastIn = modifier
            lastMost = most
            lastOut = out
            return out
        }

        /** The most the card may be tall, in dp, or NaN while its place or the lock icon's is not known. */
        private fun mostHeightDp(): Float {
            val top = cardTop
            if (top.isNaN()) return Float.NaN
            val found = icon?.get()?.takeIf { it.isAttachedToWindow } ?: (WindowRoots.notificationShade()?.let(::findIcon) ?: return Float.NaN)
                .also { icon = WeakReference(it) }
            found.getLocationInWindow(where)
            val density = found.resources.displayMetrics.density
            return ((where[1] - top) / density - GAP_DP).coerceAtLeast(LEAST_DP)
        }

        private fun findIcon(view: View): View? {
            if (view.javaClass.name == LockIconVisualizer.ICON_VIEW) return view
            if (view is ViewGroup) for (i in 0 until view.childCount) findIcon(view.getChildAt(i))?.let { return it }
            return null
        }
    }

    private companion object {
        const val MEDIA = "com.android.systemui.media.remedia.ui.compose.MediaKt"
        const val STYLE = "com.android.systemui.media.remedia.ui.compose.MediaPresentationStyle"
        const val LOCATION = "com.android.systemui.media.remedia.ui.compose.Media\$Location"
        const val MODIFIER = "androidx.compose.ui.Modifier"
        const val SIZE_KT = "androidx.compose.foundation.layout.SizeKt"
        const val POSITIONED_KT = "androidx.compose.ui.layout.OnGloballyPositionedModifierKt"
        const val COORDINATES_KT = "androidx.compose.ui.layout.LayoutCoordinatesKt"
        const val COORDINATES = "androidx.compose.ui.layout.LayoutCoordinates"
        const val RECT = "androidx.compose.ui.geometry.Rect"
        const val FUNCTION1 = "kotlin.jvm.functions.Function1"

        /**
         * The room left between the card and the lock icon's view, in dp: the visualizer's ring stands some 10 dp
         * beyond the view and its bars further with the music (MEASURED on a Pixel 8 Pro: a 24 dp gap left the ring
         * 11 dp from the card).
         */
        const val GAP_DP = 48f

        /** The card is never capped shorter than this, in dp: past it, it is no longer a large player. */
        const val LEAST_DP = 180f
    }
}
