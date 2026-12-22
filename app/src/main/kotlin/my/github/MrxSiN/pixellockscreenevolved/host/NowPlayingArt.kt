package my.github.MrxSiN.pixellockscreenevolved.host

import android.os.Handler
import android.os.Looper
import android.view.ViewGroup

import my.github.MrxSiN.pixellockscreenevolved.core.Logger
import my.github.MrxSiN.pixellockscreenevolved.hook.HostPatch

/** Whether the lock screen fills with the album art of what plays ([NowPlayingArt]); off until turned on. */
internal object NowPlayingArtSetting : SecureSwitch("pixel_lock_screen_evolved_now_playing_art")

/**
 * Fills the lock screen with the album art of what plays: puts one [NowPlayingBackdrop] at the back of the lock
 * screen and shade's window, under everything SystemUI draws there and over the wallpaper. It hooks nothing:
 * the window is found through `WindowManagerGlobal` ([WindowRoots]), and the view itself follows the media
 * sessions, the keyguard and the display through public APIs SystemUI holds the permissions for.
 *
 * The window may not be made yet as the module loads; it is looked for again a few times, then left.
 */
internal class NowPlayingArt(
    private val onFault: (Throwable) -> Unit,
    private val logger: Logger,
) : HostPatch {

    private val main = Handler(Looper.getMainLooper())
    private var tries = 0

    private val adopt = object : Runnable {
        override fun run() {
            runCatching { if (!place() && ++tries < MAX_TRIES) main.postDelayed(this, RETRY_MS) }.onFailure(onFault)
        }
    }

    override fun install(classLoader: ClassLoader) {
        main.post(adopt)
    }

    /** Puts the backdrop at the back of the shade's window; false while the window is not there yet. */
    private fun place(): Boolean {
        val root = WindowRoots.notificationShade() as? ViewGroup ?: return false
        // One a hot reload replaced is taken off: the new code cannot reach its listeners.
        (0 until root.childCount).map(root::getChildAt).filter { it.tag == NowPlayingBackdrop.TAG }.forEach(root::removeView)
        root.addView(
            NowPlayingBackdrop(root.context, onFault),
            0,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        logger.info("Album art backdrop put behind the lock screen")
        return true
    }

    private companion object {
        const val MAX_TRIES = 30
        const val RETRY_MS = 2_000L
    }
}
