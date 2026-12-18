package my.github.MrxSiN.pixellockscreenevolved.host

import android.view.View

import java.lang.reflect.Method

/**
 * The root views of this process's windows, through `WindowManagerGlobal.getWindowViews`, which hands out a new
 * list each call. Looked up the first time only; main thread.
 */
internal object WindowRoots {

    private var windowViews: Method? = null
    private var windowManager: Any? = null

    @Suppress("UNCHECKED_CAST")
    fun all(): List<View> {
        val method = windowViews ?: Class.forName(WINDOW_MANAGER_GLOBAL).let { global ->
            windowManager = global.getMethod("getInstance").invoke(null)
            global.getMethod("getWindowViews").also { windowViews = it }
        }
        return method.invoke(windowManager) as? List<View> ?: emptyList()
    }

    /** The lock screen and shade's window root, or null before SystemUI has made it. */
    fun notificationShade(): View? = all().firstOrNull { it.isInNotificationShade() }

    private const val WINDOW_MANAGER_GLOBAL = "android.view.WindowManagerGlobal"
}
