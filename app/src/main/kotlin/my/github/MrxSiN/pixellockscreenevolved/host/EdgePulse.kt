package my.github.MrxSiN.pixellockscreenevolved.host

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.Display
import android.view.RoundedCorner
import android.view.View
import android.view.WindowManager

import my.github.MrxSiN.pixellockscreenevolved.core.Logger
import my.github.MrxSiN.pixellockscreenevolved.hook.HostPatch
import my.github.MrxSiN.pixellockscreenevolved.hook.Hooks

/** Whether a new notification lights the screen's edge ([EdgePulse]); off until turned on. */
internal object EdgePulseSetting : SecureSwitch("pixel_lock_screen_evolved_edge_pulse")

/**
 * Lights the screen's edge in Material colours ([EdgeGlow]) as a notification that would alert arrives on the lock
 * screen or the always-on display ([onLockScreen]), never over apps or the home screen. Heard from SystemUI's own notification listener
 * (`NotificationListener.onNotificationPosted`); the light is a window of its own that touches cannot reach, made on
 * the first pulse and kept, its root gone (its surface hidden) between pulses.
 *
 * Not every post lights it ([shouldPulse]): not ongoing or foreground service ones, not silent or minimised ones,
 * not those Do Not Disturb holds back, not an update that asks to alert only once, not the half of a group that
 * does not alert; and not more than one each [GAP_MS]. On the always-on display a wake lock keeps the CPU up for
 * the one pulse; an unlock stops a pulse as it plays.
 *
 * Each post costs near nothing while it is off: the setting is followed into [on] and read on SystemUI's binder
 * thread first; only a post that would alert reaches the main thread.
 */
internal class EdgePulse(private val hooks: Hooks, private val logger: Logger, private val onFault: (Throwable) -> Unit) : HostPatch {

    private val main = Handler(Looper.getMainLooper())

    /** The setting as last heard: written on the main thread, read on the listener's. */
    @Volatile private var on = false

    /** Keys already seen, the latest last, so an update that alerts only once is told from a new notification. Main thread. */
    private val seen = object : LinkedHashMap<String, Unit>(SEEN_MAX, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Unit>?) = size > SEEN_MAX
    }
    private var lastAt = -GAP_MS
    private var context: Context? = null
    private var shade: View? = null
    private var power: PowerManager? = null
    private var keyguard: KeyguardManager? = null
    private var wake: PowerManager.WakeLock? = null
    private var glow: EdgeGlow? = null
    private var tries = 0

    /** Followed only while a pulse plays. */
    private val unlocked = KeyguardManager.KeyguardLockedStateListener { locked ->
        if (!locked) runCatching { glow?.stop() }.onFailure(onFault)
    }

    /** Finds the shade's window, whose context SystemUI's listener lacks, and follows the setting from it. */
    private val adopt = object : Runnable {
        override fun run() {
            runCatching {
                val shade = WindowRoots.notificationShade()
                if (shade == null) {
                    if (++tries < MAX_TRIES) main.postDelayed(this, RETRY_MS)
                    return
                }
                this@EdgePulse.shade = shade
                val found = shade.context
                context = found
                power = found.getSystemService(PowerManager::class.java)
                keyguard = found.getSystemService(KeyguardManager::class.java)
                wake = power?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_TAG)?.apply { setReferenceCounted(false) }
                removeStale()
                EdgePulseSetting.watch(found.contentResolver) { on = it }
            }.onFailure(onFault)
        }
    }

    override fun install(classLoader: ClassLoader) {
        val listener = classLoader.hostClass(LISTENER)
        val posted = listener.getDeclaredMethod("onNotificationPosted", StatusBarNotification::class.java, NotificationListenerService.RankingMap::class.java)
        hooks.after(posted) { _, args ->
            if (!on) return@after
            val sbn = args[0] as? StatusBarNotification ?: return@after
            val n = sbn.notification
            val ranking = (args[1] as? NotificationListenerService.RankingMap)?.let { map ->
                NotificationListenerService.Ranking().takeIf { map.getRanking(sbn.key, it) }
            }
            val alerts = mayPulse(
                ongoing = sbn.isOngoing || n.flags and Notification.FLAG_FOREGROUND_SERVICE != 0,
                importance = ranking?.importance ?: NotificationManager.IMPORTANCE_DEFAULT,
                allowed = ranking?.let { it.matchesInterruptionFilter() && !it.isSuspended } ?: true,
                groupQuiet = groupQuiet(n),
            )
            if (!alerts) return@after
            val key = sbn.key
            val alertsOnce = n.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0
            main.post { runCatching { onAlerting(key, alertsOnce) }.onFailure(onFault) }
        }
        main.post(adopt)
        logger.info("Notification pulse ready")
    }

    private fun onAlerting(key: String, alertsOnce: Boolean) {
        val seenBefore = seen.put(key, Unit) != null
        val now = SystemClock.uptimeMillis()
        if (!later(alertsOnce, seenBefore, now - lastAt)) return
        val context = context ?: return
        val shade = shade?.takeIf { it.isAttachedToWindow } ?: WindowRoots.notificationShade().also { shade = it } ?: return
        val keyguard = keyguard ?: return
        val state = shade.display?.state ?: Display.STATE_UNKNOWN
        if (!onLockScreen(keyguard.isKeyguardLocked, shade.visibility == View.VISIBLE, state)) return
        lastAt = now
        val glow = glow ?: makeWindow(context) ?: return
        if (power?.isInteractive == false) wake?.acquire(glow.lasts + WAKE_SPARE_MS)
        keyguard.addKeyguardLockedStateListener(context.mainExecutor, unlocked)
        glow.pulse()
    }

    private fun makeWindow(context: Context): EdgeGlow? {
        val display = context.display ?: return null
        val window = context.createWindowContext(display, OVERLAY, null)
        val manager = window.getSystemService(WindowManager::class.java) ?: return null
        // Read as the light is sized, not as it draws.
        val view = EdgeGlow(window) { window.display?.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.radius?.toFloat() ?: 0f }
        view.tag = TAG
        view.onEnd = {
            keyguard?.removeKeyguardLockedStateListener(unlocked)
            wake?.release()
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            title = WINDOW_TITLE
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            fitInsetsTypes = 0
        }
        manager.addView(view, params)
        glow = view
        return view
    }

    /** Takes away a light window an earlier copy of this code left, as a hot reload replaces it. */
    private fun removeStale() {
        for (root in WindowRoots.all()) {
            if (root.tag != TAG) continue
            runCatching { root.context.getSystemService(WindowManager::class.java)?.removeViewImmediate(root) }
        }
    }

    companion object {
        const val LISTENER = "com.android.systemui.statusbar.NotificationListener"
        private const val WINDOW_TITLE = "PixelLockScreenEvolvedEdgePulse"
        private const val TAG = "pixel_lock_screen_evolved_edge_pulse"
        private const val SEEN_MAX = 256
        private const val WAKE_TAG = "PixelLockScreenEvolved:EdgePulse"

        /** How much longer than the pulse its wake lock may be held, should its end go unheard. */
        private const val WAKE_SPARE_MS = 500L
        private const val MAX_TRIES = 30
        private const val RETRY_MS = 2_000L

        /**
         * `TYPE_SECURE_SYSTEM_OVERLAY`, hidden from the SDK: above apps, the lock screen and the shade, as SystemUI's
         * own screen decorations are; SystemUI holds the permission it needs.
         */
        private const val OVERLAY = WindowManager.LayoutParams.FIRST_SYSTEM_WINDOW + 15

        /** The least time between two pulses, so a burst of notifications lights the edge once. */
        const val GAP_MS = 1500L

        /**
         * Whether the lock screen or the always-on display is what shows: the keyguard up, SystemUI's shade window
         * [shown] (it is invisible while an app occludes the lock screen), and [display], a `Display.STATE_*`, lit
         * or dozing.
         */
        fun onLockScreen(locked: Boolean, shown: Boolean, display: Int): Boolean =
            locked && shown && display != Display.STATE_OFF && display != Display.STATE_UNKNOWN

        /** Whether [n] is the half of its group that does not alert, as its group's alert behaviour says. */
        private fun groupQuiet(n: Notification): Boolean {
            if (n.group == null) return false
            val summary = n.flags and Notification.FLAG_GROUP_SUMMARY != 0
            return when (n.groupAlertBehavior) {
                Notification.GROUP_ALERT_CHILDREN -> summary
                Notification.GROUP_ALERT_SUMMARY -> !summary
                else -> false
            }
        }

        /** What a post alone says: whether it would alert at all. */
        private fun mayPulse(ongoing: Boolean, importance: Int, allowed: Boolean, groupQuiet: Boolean): Boolean =
            !ongoing && importance >= NotificationManager.IMPORTANCE_DEFAULT && allowed && !groupQuiet

        /** What the posts before it say: not an update that alerts once, not too soon after the last pulse. */
        private fun later(alertsOnce: Boolean, seenBefore: Boolean, sinceLast: Long): Boolean =
            !(alertsOnce && seenBefore) && sinceLast >= GAP_MS

        /** Whether a notification posted with these traits lights the edge: the two checks, as the hook runs them. */
        fun shouldPulse(
            ongoing: Boolean,
            importance: Int,
            allowed: Boolean,
            alertsOnce: Boolean,
            seenBefore: Boolean,
            groupQuiet: Boolean,
            sinceLast: Long,
        ): Boolean = mayPulse(ongoing, importance, allowed, groupQuiet) && later(alertsOnce, seenBefore, sinceLast)
    }
}
