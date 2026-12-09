package my.github.MrxSiN.pixellockscreenevolved.host

import android.view.View
import android.view.ViewGroup

import java.util.Collections
import java.util.WeakHashMap

import my.github.MrxSiN.pixellockscreenevolved.core.Logger
import my.github.MrxSiN.pixellockscreenevolved.hook.Hooks
import my.github.MrxSiN.pixellockscreenevolved.hook.HostPatch

/**
 * Draws a lock screen preview the Always-on display page asks for ([PickerPreviewSurface]) as the always-on
 * display shows the lock screen: SystemUI's own preview, the one Wallpaper & style shows, with its clock dozing and
 * without what only the awake lock screen shows.
 * The page marks its request with [REQUEST_KEY]; every other preview is left as it is.
 *
 * The Depth effect's Motion page marks its own with [MOTION_KEY]: that preview shows the lock screen as it stands,
 * so its clock follows the tilt as the lock screen's does ([TiltPreviews], [DepthLayer]).
 */
internal class KeyguardAodPreview(private val hooks: Hooks, private val logger: Logger) : HostPatch {

    private val followed = Collections.newSetFromMap(WeakHashMap<View, Boolean>())

    override fun install(classLoader: ClassLoader) {
        val api = try {
            KeyguardPreviewApi(classLoader)
        } catch (error: ReflectiveOperationException) {
            logger.warn("Lock screen preview renderer not found; the Always-on display page previews an awake clock", error)
            return
        }
        val clocks = ClockPluginApi.of(classLoader)
        // The renderer sets its clock's look as it sets the clock up, so the doze goes on once that is done.
        hooks.after(api.clockAppearanceUpdated) { renderer, args ->
            val preview = renderer ?: return@after
            val controller = args.firstOrNull() ?: return@after
            val request = api.request(preview)
            if (request?.getBoolean(MOTION_KEY) == true) api.handler(preview).post { api.hostView(preview)?.let(TiltPreviews::mark) }
            if (request?.getBoolean(REQUEST_KEY) != true) return@after
            api.handler(preview).post {
                clocks.doze(controller)
                val root = api.hostView(preview) ?: return@post
                hideAwakeOnly(root)
                // The shortcuts are bound after the clock; each layout hides what has come since. A preview whose
                // clock is set up again keeps the one listener.
                if (followed.add(root)) root.viewTreeObserver.addOnGlobalLayoutListener { hideAwakeOnly(root) }
            }
        }
    }

    /**
     * Hides what the always-on display does not show: the shortcuts, found by SystemUI's resource names, and the disc
     * behind the fingerprint icon, the background of the layout that holds it. A renamed one is simply left shown.
     */
    private fun hideAwakeOnly(view: View) {
        if (view.id != View.NO_ID && view.visibility == View.VISIBLE) {
            val name = runCatching { view.resources.getResourceEntryName(view.id) }.getOrNull()
            if (name in AWAKE_ONLY) view.visibility = View.INVISIBLE
        }
        if (view !is ViewGroup) return
        for (i in 0 until view.childCount) {
            val child = view.getChildAt(i)
            if (child.javaClass.simpleName == FINGERPRINT_ICON) view.background = null
            hideAwakeOnly(child)
        }
    }

    companion object {
        /** The key that marks a preview request as the always-on display's. */
        const val REQUEST_KEY = "pixel_lock_screen_evolved_aod"

        /** The key that marks a preview request as the Motion page's, whose clock follows the tilt. */
        const val MOTION_KEY = "pixel_lock_screen_evolved_motion"

        /** SystemUI's names for the views shown only while awake. */
        private val AWAKE_ONLY = setOf("start_button", "end_button")

        /** SystemUI's fingerprint icon in a preview, whose parent draws the disc behind it. */
        private const val FINGERPRINT_ICON = "UdfpsLottieViewWrapper"
    }
}

/** The lock screen previews whose clock follows the tilt as the lock screen's does ([KeyguardAodPreview.MOTION_KEY]). */
internal object TiltPreviews {
    private val roots = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<View, Boolean>()))

    fun mark(root: View) {
        roots += root
    }

    /** Whether [view] is drawn in such a preview. */
    fun contains(view: View): Boolean = roots.isNotEmpty() && generateSequence(view) { it.parent as? View }.any { it in roots }
}
