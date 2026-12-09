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
 * The Depth effect pages mark theirs with [DEPTH_KEY]: those previews show the lock screen as it stands, the
 * subject in front of the clock and the clock following the tilt as on the lock screen ([DepthPreviews], [DepthLayer]).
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
            if (request?.getBoolean(DEPTH_KEY) == true) api.handler(preview).post {
                val root = api.hostView(preview)
                if (root != null) DepthPreviews.mark(root) else logger.warn("A Depth effect preview has no view to mark; it shows no depth")
            }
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

        /** The key that marks a preview request as a Depth effect page's, showing the subject in front and the tilt. */
        const val DEPTH_KEY = "pixel_lock_screen_evolved_depth"

        /** SystemUI's names for the views shown only while awake. */
        private val AWAKE_ONLY = setOf("start_button", "end_button")

        /** SystemUI's fingerprint icon in a preview, whose parent draws the disc behind it. */
        private const val FINGERPRINT_ICON = "UdfpsLottieViewWrapper"
    }
}

/** The lock screen previews that show the depth effect as the lock screen does ([KeyguardAodPreview.DEPTH_KEY]). */
internal object DepthPreviews {
    private val roots = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<View, Boolean>()))

    fun mark(root: View) {
        roots += root
    }

    /** Whether [view] is drawn in such a preview. */
    fun contains(view: View): Boolean = roots.isNotEmpty() && generateSequence(view) { it.parent as? View }.any { it in roots }
}
