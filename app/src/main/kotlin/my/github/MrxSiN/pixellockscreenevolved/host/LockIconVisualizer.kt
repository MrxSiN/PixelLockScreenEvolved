package my.github.MrxSiN.pixellockscreenevolved.host

import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup

import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap

import my.github.MrxSiN.pixellockscreenevolved.core.Logger
import my.github.MrxSiN.pixellockscreenevolved.hook.Hooks
import my.github.MrxSiN.pixellockscreenevolved.hook.HostPatch

/**
 * Turns SystemUI's lock icon (`DeviceEntryIconView`) into a music visualizer while media plays, by giving it a
 * [VisualizerRing] child: the icon's states, glyph, touch handling and accessibility stay SystemUI's, so the lock
 * state shown and fingerprint unlock under it never depend on this module; the ring only fades the circle and
 * shrinks the glyph through properties SystemUI leaves alone, and puts them back.
 *
 * The icon is found rather than hooked into being: SystemUI asks `DeviceEntryIconView.getIconState` each time the
 * icon changes (locked, unlocked, fingerprint, on the always-on display or not), and the lock screen's window is
 * searched for the icon then, until a ring stands on it. That also finds the icon already up after a hot reload.
 * A preview SystemUI draws for Wallpaper & style is left alone: nothing is captured outside the lock screen.
 *
 * Unlock steps come from the framework's receivers of SystemUI's own fingerprint and face authentication: a
 * touch or a face being looked for, success, failure, and lockout as a failure. They arrive on binder threads and
 * are handed to the rings on the main thread.
 */
internal class LockIconVisualizer(
    private val hooks: Hooks,
    private val onFault: (Throwable) -> Unit,
    private val logger: Logger,
) : HostPatch {

    private val main = Handler(Looper.getMainLooper())

    /** Rings put on icons, touched on the main thread only. */
    private val rings = Collections.newSetFromMap(WeakHashMap<VisualizerRing, Boolean>())
    private lateinit var iconType: Class<*>
    private var badge: java.lang.reflect.Field? = null
    private var glyph: java.lang.reflect.Field? = null
    private var windowViews: Method? = null
    private var windowManager: Any? = null
    private var indication: IndicationLine.Api? = null

    // Posted from hooks, often (a face being looked for reports many times a second): made once, not per call.
    private val adopt = Runnable { runCatching { adoptIcons() }.onFailure(onFault) }
    private val steps = UnlockStep.entries.associateWith { step -> Runnable { for (ring in rings) ring.onUnlockStep(step) } }

    override fun install(classLoader: ClassLoader) {
        iconType = classLoader.hostClass(ICON_VIEW)
        badge = runCatching { iconType.getField("bgView") }.getOrNull()
        glyph = runCatching { iconType.getField("iconView") }.getOrNull()
        indication = IndicationLine.Api.of(classLoader)
        if (indication == null) logger.warn("SystemUI's indication area not found; the charge's line stays off")
        val iconState = iconType.hostMethod(
            ICON_VIEW, "getIconState",
            classLoader.hostClass("$ICON_VIEW\$IconType"), Boolean::class.javaPrimitiveType!!,
        )
        hooks.after(iconState) { _, _ -> main.post(adopt) }
        listOf(FINGERPRINT_RECEIVER, FACE_RECEIVER).forEach { receiver(classLoader, it) }
        main.post(adopt)
    }

    private fun receiver(classLoader: ClassLoader, name: String) {
        val type = runCatching { Class.forName(name, false, classLoader) }
            .onFailure { logger.warn("$name not found; the visualizer shows no unlock steps from it", it) }
            .getOrNull() ?: return
        fun find(method: String, parameters: Int): Method? = type.declaredMethods.firstOrNull { it.name == method && it.parameterCount == parameters }
        find("onAcquired", 2)?.let { hooks.after(it) { _, _ -> send(UnlockStep.ACQUIRED) } }
        find("onAuthenticationSucceeded", 3)?.let { hooks.after(it) { _, _ -> send(UnlockStep.SUCCEEDED) } }
        find("onAuthenticationFailed", 0)?.let { hooks.after(it) { _, _ -> send(UnlockStep.FAILED) } }
        find("onError", 2)?.let { hooks.after(it) { _, args -> if (args.firstOrNull() in LOCKOUTS) send(UnlockStep.FAILED) } }
    }

    private fun send(step: UnlockStep) {
        main.post(steps.getValue(step))
    }

    /** Puts a ring on each lock screen icon that has none of this code's own; posted ([adopt]), so outside any hook's guard. */
    private fun adoptIcons() {
        if (rings.any { it.isAttachedToWindow }) return
        for (root in windowViews()) {
            if (!root.isInNotificationShade()) continue
            icons(root) { icon ->
                val children = (0 until icon.childCount).map(icon::getChildAt)
                // A ring of code a hot reload replaced takes itself off as it next draws ([BeforeEachDraw.retired]).
                children.filter { it.tag == VisualizerRing.TAG && it !is VisualizerRing }.forEach(View::invalidate)
                if (children.none { it is VisualizerRing }) {
                    val ring = VisualizerRing(icon.context, icon, badge?.get(icon) as? View, glyph?.get(icon) as? View, indication, onFault)
                    icon.addView(ring, 0)
                    rings += ring
                    logger.info("Music visualizer put on the lock icon")
                }
            }
        }
    }

    private fun icons(view: View, found: (ViewGroup) -> Unit) {
        if (iconType.isInstance(view)) return found(view as ViewGroup)
        if (view is ViewGroup) for (i in 0 until view.childCount) icons(view.getChildAt(i), found)
    }

    /** The process's window roots, through `WindowManagerGlobal`, looked up the first time only. */
    @Suppress("UNCHECKED_CAST")
    private fun windowViews(): List<View> {
        val method = windowViews ?: Class.forName(WINDOW_MANAGER_GLOBAL).let { global ->
            windowManager = global.getMethod("getInstance").invoke(null)
            global.getMethod("getWindowViews").also { windowViews = it }
        }
        // A copy already: getWindowViews hands out a new list.
        return method.invoke(windowManager) as? List<View> ?: emptyList()
    }

    private companion object {
        const val ICON_VIEW = "com.android.systemui.keyguard.ui.view.DeviceEntryIconView"
        const val FINGERPRINT_RECEIVER = "android.hardware.fingerprint.FingerprintManager\$FingerprintServiceReceiver"
        const val FACE_RECEIVER = "android.hardware.face.FaceManager\$FaceServiceReceiver"
        const val WINDOW_MANAGER_GLOBAL = "android.view.WindowManagerGlobal"

        /** `FINGERPRINT_ERROR_LOCKOUT` and `_LOCKOUT_PERMANENT`, and the same codes for face. */
        val LOCKOUTS = setOf(7, 9)
    }
}
