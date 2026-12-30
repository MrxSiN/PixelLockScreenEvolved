package my.github.MrxSiN.pixellockscreenevolved.host

import android.animation.ValueAnimator
import android.app.KeyguardManager
import android.os.PowerManager
import android.view.Choreographer
import android.view.Display
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.animation.PathInterpolator

import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.lang.reflect.Proxy

import my.github.MrxSiN.pixellockscreenevolved.core.Logger
import my.github.MrxSiN.pixellockscreenevolved.hook.HostPatch
import my.github.MrxSiN.pixellockscreenevolved.hook.Hooks
import my.github.MrxSiN.pixellockscreenevolved.motion.ExpressiveSpring
import my.github.MrxSiN.pixellockscreenevolved.motion.SpringFollower
import my.github.MrxSiN.pixellockscreenevolved.motion.SystemMotion

/**
 * Grows the lock screen's media player into a large card filled with the album art, where the album art's style
 * asks for it ([NowPlayingArtStyle.largePlayer]): SystemUI's own player, in the presentation it already draws for
 * the Glanceable Hub, rather than anything drawn over it. The large card's controls are this module's unless turned
 * off ([LargePlayerControls]), and with several players each takes the whole width in turn ([LargePlayerDeck]).
 *
 * Android 17's player is Compose (`remedia`): the lock screen calls its `Media` composable with the `Default`
 * presentation at the `LOCKSCREEN` location, the hub with `Large`. Each call at the lock screen is handed `Large`
 * instead while the setting is on, read from [NowPlayingBackdrop.largePlayer], which follows it. The shade and Quick
 * Settings keep their own. The composable's parameters carry Dagger's generated provider types, renumbered from
 * build to build, so its overloads are found by the two enum types they take, not by signature.
 *
 * The large card is as tall as the screen is wide, and on a Pixel 8 Pro it ran down onto the lock icon. So its
 * modifier also reports where the card's top stands ([Fit]) and caps its height to end a little above the lock icon,
 * the art cropped to fit; where that leaves too little for a large card, it keeps SystemUI's `Default` one, as it does
 * once swiped up, to make way for the notifications, until swiped down again ([LargePlayerSwipe]). The room
 * is a Compose state read as `Media` is called, and the lock screen's own call marks the presentation and modifier as
 * never changing, so that mark is taken off: otherwise a new cap was passed over and the card stayed as tall as
 * before. Where any of that cannot be found the card is left as SystemUI sizes it.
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

        val compose = runCatching { ComposeHost(classLoader) }
            .onFailure { logger.warn("The large player cannot follow its settings or fit the lock icon", it) }
            .getOrNull()
        if (compose == null) {
            for (method in entries) {
                val styleAt = method.parameterTypes.indexOf(style)
                val locationAt = method.parameterTypes.indexOf(location)
                hooks.replaceArguments(method) { _, args ->
                    if (!NowPlayingBackdrop.largePlayer || args[locationAt] !== lockScreen) return@replaceArguments args
                    args.toMutableList().also { it[styleAt] = large }
                }
            }
            return
        }

        // Ticked as the settings change, so what read it is composed again. Made as first composed, not as SystemUI starts.
        val settings = lazy(LazyThreadSafetyMode.NONE) { compose.state(0) }
        NowPlayingBackdrop.onPlayerSettings = {
            if (settings.isInitialized()) compose.write(settings.value, (compose.read(settings.value) as Int) + 1)
        }
        val fit = runCatching { Fit(classLoader, compose) }
            .onFailure { logger.warn("The large player cannot be fitted above the lock icon", it) }
            .getOrNull()
        // Whether the `Media` now composing is the lock screen's; null outside any. Composition is on the main thread.
        var composing: Boolean? = null
        runCatching { LargePlayerControls(classLoader, logger, compose, { settings.value }, { composing }, { fit?.controlsAlpha() ?: 1f }).also { it.install(hooks) } }
            .onFailure { logger.warn("The large player keeps SystemUI's controls", it) }
            .onSuccess { controls ->
                runCatching { LargePlayerDeck(classLoader, logger, compose, controls).install(hooks) }
                    .onFailure { logger.warn("The large player keeps SystemUI's carousel", it) }
            }
        if (fit != null) {
            runCatching { LargePlayerSwipe(classLoader, fit).install(hooks) }
                .onFailure { logger.warn("The large player cannot be swiped smaller", it) }
            runCatching { shrinkFromShelf(classLoader, fit) }
                .onFailure { logger.warn("A tap on the notification icons cannot make the large player small", it) }
        }

        for (method in entries) {
            val styleAt = method.parameterTypes.indexOf(style)
            val locationAt = method.parameterTypes.indexOf(location)
            val composerAt = method.parameterTypes.indexOf(compose.composerType)
            val changedAt = composerAt + 1
            val modifierAt = fit?.let { method.parameterTypes.indexOf(it.modifierType) } ?: -1
            hooks.around(method) { args, proceed ->
                // One overload calls the other: the outer call has done all there is to do.
                if (composing != null) return@around proceed(args)
                val atLockScreen = args[locationAt] === lockScreen
                composing = atLockScreen
                try {
                    // The low bit is `Media` composing itself again, with what it was last handed: nothing to change.
                    if (!atLockScreen || (args[changedAt] as Int) and 1 != 0) return@around proceed(args)
                    compose.movable(args[composerAt]!!, GROUP) {
                        val passed = args.toMutableList()
                        var changed = args[changedAt] as Int and ComposeHost.unmarked(styleAt)
                        if (modifierAt >= 0) changed = changed and ComposeHost.unmarked(modifierAt)
                        passed[changedAt] = changed
                        runCatching {
                            compose.read(settings.value)
                            val isLarge = fit?.isLarge() ?: true
                            if (NowPlayingBackdrop.largePlayer) {
                                if (isLarge) passed[styleAt] = large
                                // Made small, it is capped too: SystemUI shrinks it from the height the large one would have had.
                                if (modifierAt >= 0) passed[modifierAt] = fit!!.apply(args[modifierAt], if (isLarge || fit.isSmall) fit.height() else Float.NaN)
                            }
                        }.onFailure { logger.warn("The large player could not be composed", it) }
                        proceed(passed)
                    }
                } finally {
                    composing = null
                }
            }
        }
        logger.info("Large media player ready on ${entries.size} entry points")
    }

    /**
     * A tap on the shelf, the notification icons under the card, makes the large card small where the setting asks for
     * it, and opens the shade as before once it is. SystemUI's click, which TalkBack's goes through too, asks for the
     * shade for no view in particular; a notification's own tap names its row, and a pulse asks only while dozing.
     */
    private fun shrinkFromShelf(classLoader: ClassLoader, fit: Fit) {
        val open = classLoader.hostClass(SHADE_TRANSITION).getDeclaredMethod("goToLockedShade", View::class.java, Boolean::class.javaPrimitiveType)
        hooks.around(open) { args, proceed ->
            if (args[0] != null || !NowPlayingBackdrop.shelfShrinksPlayer || !fit.canShrink()) return@around proceed(args)
            fit.settle(small = true)
            null
        }
    }

    /**
     * The room between the card's top and the lock icon, followed as either moves, and the modifier that reports the
     * card's place and caps it to that room.
     *
     * The card's top is read as it is positioned and again shortly after frames are drawn over the lock icon's window,
     * which hears of the moves no layout callback does, such as the wake animation's; a new value is believed only
     * once read twice running ([LargePlayerLayout.Room]). The top stays where it is whatever the card's height, so
     * capping the height cannot move it again.
     *
     * A card pushed down, as by the smartspace line appearing above it, cannot wait for that: at its old height it stood
     * on the lock icon until then. It is cut to what room there is as it is placed, and grows back the same way as it
     * moves up again ([hold]). Every wake does both: the card slides up from its always-on place, and grown only once
     * it stood still, it stopped short for about 0.4 s with a notification in the gap, then grew.
     *
     * Swiped small or large, it goes all the way between the two heights on one spring that takes on the finger's speed,
     * and turns into SystemUI's small one only once all but as short: changed on the way, SystemUI clipped the title as it moved.
     */
    internal class Fit(classLoader: ClassLoader, private val compose: ComposeHost) {
        val modifierType: Class<*> = classLoader.hostClass(MODIFIER)
        private val heightIn: Method = classLoader.hostClass(SIZE_KT)
            .getMethod("heightIn-VpY3zN4", modifierType, Float::class.javaPrimitiveType, Float::class.javaPrimitiveType)
        private val function1 = classLoader.hostClass(FUNCTION1)
        private val positioned: Method = classLoader.hostClass(POSITIONED_KT).getMethod("onGloballyPositioned", modifierType, function1)
        private val coordinatesType = classLoader.hostClass(COORDINATES)
        private val boundsInWindow: Method = classLoader.hostClass(COORDINATES_KT)
            .getMethod("boundsInWindow", coordinatesType, Boolean::class.javaPrimitiveType)
        private val rectTop = classLoader.hostClass(RECT).getField("top")
        private val rectLeft = classLoader.hostClass(RECT).getField("left")
        private val rectRight = classLoader.hostClass(RECT).getField("right")
        private val rectBottom = classLoader.hostClass(RECT).getField("bottom")

        private val measured = LargePlayerLayout.Room()
        private val state = lazy(LazyThreadSafetyMode.NONE) { compose.state(Float.NaN) }
        private var card: WeakReference<Any>? = null
        private var icon: WeakReference<View>? = null
        private val where = IntArray(2)
        private var due = false
        private var target = Float.NaN
        private var glide: ValueAnimator? = null

        /** SystemUI's own height for the small card, in dp. */
        private val smallHeight = classLoader.hostClass(MEDIA_OBJECT).field("DEFAULT_HEIGHT").getFloat(null)
        private val spring = SpringFollower(RESIZE)
        private var springAt = 0L
        private val springStep = Choreographer.FrameCallback(::spring)

        /** On its way to small, let go or tapped there. */
        private var shrinking = false

        /** Cut to a passing place's room, so it grows with that room until it has all it is to have. */
        private var following = false
        private val small = lazy(LazyThreadSafetyMode.NONE) { compose.state(false) }
        private var fits = true
        private var held = false
        private val check = Runnable { measure() }

        /** One listener for every call, so the modifier compares equal from one composition to the next. */
        private val watcher: Any = Proxy.newProxyInstance(classLoader, arrayOf(function1)) { proxy, method, args ->
            when (method.name) {
                "invoke" -> {
                    card = WeakReference(args[0])
                    runCatching { hold(args[0]) }
                    // Every frame of the wake animation places the card anew: once the icon is known, a look after it will do.
                    icon?.get()?.takeIf { it.isAttachedToWindow }?.let(::measureSoon) ?: measure()
                    null
                }
                "equals" -> proxy === args?.firstOrNull()
                "hashCode" -> System.identityHashCode(proxy)
                else -> "LockScreenLargePlayer.watcher"
            }
        }

        /** The card's height at most, in dp, or NaN until known; reading it has the composition run again as it changes. */
        fun height(): Float = compose.read(state.value) as Float

        /** Whether the card is to be large: there is room for it and it is not swiped small. Read as [height] is. */
        fun isLarge(): Boolean {
            height()
            fits = LargePlayerLayout.largeFits(fits, measured.believed)
            return fits && !isSmall
        }

        /** Whether the card has been swiped to SystemUI's own size. */
        var isSmall: Boolean
            get() = compose.read(small.value) as Boolean
            set(value) = compose.write(small.value, value)

        /** How opaque the large controls are: they go as the card gets too short for them. Read while drawing. */
        fun controlsAlpha(): Float = LargePlayerLayout.controlsAlpha(height(), smallHeight)

        /** Whether the large card is on the lit lock screen, to be made small. */
        fun canShrink(): Boolean = NowPlayingBackdrop.largePlayer && isLarge() && !measured.believed.isNaN() && !held && !shrinking && onLockScreen()

        /** Whether a card at ([x], [y]) in the window can be swiped to another height now, lit on the lock screen. */
        fun canResizeAt(x: Float, y: Float): Boolean {
            if (!NowPlayingBackdrop.largePlayer || !fits || measured.believed.isNaN()) return false
            // A card no longer on the screen has no bounds to give.
            val bounds = runCatching { boundsInWindow.invoke(null, card?.get() ?: return false, true) }
                .onFailure { card = null }.getOrNull() ?: return false
            if (x < rectLeft.getFloat(bounds) || x > rectRight.getFloat(bounds)) return false
            if (y < rectTop.getFloat(bounds) || y > rectBottom.getFloat(bounds)) return false
            return onLockScreen()
        }

        private fun onLockScreen(): Boolean {
            val icon = icon() ?: return false
            return lit(icon) && icon.isShown && icon.context.getSystemService(KeyguardManager::class.java).isKeyguardLocked
        }

        /** The root of the lock screen's window. */
        val window: View? get() = icon?.get()?.rootView

        /** Takes the card in hand where it stands, on its way or not, and answers its height in dp. */
        fun grab(): Float {
            held = true
            stop()
            // Small, it stands at SystemUI's own height, whatever this last was.
            if (isSmall) compose.write(state.value, smallHeight)
            return height()
        }

        /** Holds the card at [height] dp, within what it can be, as a finger drags it. */
        fun drag(height: Float) {
            val held = height.coerceAtMost(measured.believed).coerceAtLeast(smallHeight)
            isSmall = LargePlayerLayout.draggedSmall(isSmall, held, smallHeight)
            compose.write(state.value, held)
        }

        /**
         * Lets the card go at [speed] dp a second: it springs to all the room there is, or down to SystemUI's own height
         * where [small]. [felt] is whether that is a change to be felt.
         */
        fun settle(small: Boolean, speed: Float = 0f, felt: Boolean = true) {
            stop()
            held = false
            if (felt) icon?.get()?.performHapticFeedback(HapticFeedbackConstants.GESTURE_END)
            shrinking = small
            if (!small) isSmall = false
            target = if (small) smallHeight else measured.believed
            if (SystemMotion.isReduced) return arrive()
            spring.start(height(), speed)
            spring.target = target
            springAt = System.nanoTime()
            Choreographer.getInstance().postFrameCallback(springStep)
        }

        private fun spring(now: Long) {
            spring.advance((now - springAt) / NANOS)
            springAt = now
            val at = spring.value
            // A flick can carry it past either height, where there is no more card or no more room.
            if (spring.resting || if (shrinking) at <= target else at >= target) return arrive()
            if (shrinking && at < target + HANDOVER_DP) isSmall = true
            compose.write(state.value, at)
            Choreographer.getInstance().postFrameCallback(springStep)
        }

        private fun arrive() {
            springAt = 0L
            compose.write(state.value, target)
            if (shrinking) isSmall = true
            shrinking = false
        }

        /** Ends whatever moves the height, where it is. */
        private fun stop() {
            glide?.cancel()
            Choreographer.getInstance().removeFrameCallback(springStep)
            springAt = 0L
            target = Float.NaN
            following = false
            shrinking = false
        }

        /** Keeps the card just placed within the room it has there, and at all of it once cut: see the class. */
        private fun hold(coordinates: Any) {
            val shown = height()
            val icon = icon?.get()?.takeIf { it.isAttachedToWindow } ?: return
            if (shown.isNaN() || !NowPlayingBackdrop.largePlayer || isSmall || shrinking || !lit(icon)) return
            val room = room(coordinates, icon)
            val fitting = LargePlayerLayout.held(shown, room, if (measured.confirmed) measured.believed else Float.NaN, following && !held)
            if (fitting == shown) return
            stop()
            // Whatever is believed next is glided to, unless the card has grown to it by then.
            following = true
            target = fitting
            compose.write(state.value, fitting)
        }

        private fun room(coordinates: Any, icon: View): Float {
            val top = rectTop.getFloat(boundsInWindow.invoke(null, coordinates, false))
            icon.getLocationInWindow(where)
            return (where[1] - top) / icon.resources.displayMetrics.density - GAP_DP
        }

        private fun lit(view: View) = view.display?.state == Display.STATE_ON && power(view).isInteractive

        /** [modifier] reporting the card's place and, unless [most] is NaN, no taller than [most] dp. */
        fun apply(modifier: Any?, most: Float): Any? {
            val watched = positioned.invoke(null, modifier, watcher)
            return if (most.isNaN()) watched else heightIn.invoke(null, watched, Float.NaN, most)
        }

        private fun measure() {
            due = false
            if (!NowPlayingBackdrop.largePlayer) return
            runCatching {
                val coordinates = card?.get() ?: return
                val found = icon() ?: return
                // Dozing, the card and the icon stand elsewhere than on the lit lock screen, and already do on the way
                // there, while the display is still on: a room taken then had the next wake open the card too short.
                if (!lit(found)) return
                // Throws for a card no longer laid out: the room stays as last believed, until a card is placed again.
                val again = measured.read(room(coordinates, found))
                // While the card still moves, what was believed before says nothing of where it will stand.
                if (!held && springAt == 0L && !isSmall && state.isInitialized() && (!again || height().isNaN())) glideTo(measured.believed)
                if (again) measureSoon(found)
            }.onFailure { card = null }
        }

        /** Has the card grow or shrink to a new [room] rather than snap: it stands lit on the screen as this is found. */
        private fun glideTo(room: Float) {
            if (room.compareTo(target) == 0) return
            target = room
            glide?.cancel()
            val from = compose.read(state.value) as Float
            // The first room is that of a card still on its way up, as the lock screen first shows.
            following = from.isNaN()
            if (from.isNaN() || room.isNaN()) return compose.write(state.value, room)
            glide = ValueAnimator.ofFloat(from, room).apply {
                duration = GLIDE_MS
                interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
                addUpdateListener { step -> runCatching { compose.write(state.value, step.animatedValue as Float) } }
                start()
            }
        }

        private fun power(view: View) = view.context.getSystemService(PowerManager::class.java)

        private fun measureSoon(view: View) {
            if (due) return
            due = true
            view.postDelayed(check, SETTLE_MS)
        }

        private fun icon(): View? {
            icon?.get()?.takeIf { it.isAttachedToWindow }?.let { return it }
            val found = WindowRoots.notificationShade()?.let(::findIcon) ?: return null
            icon = WeakReference(found)
            // A frame drawn may have moved the card or the icon; at most one look every so often, the last one after.
            due = false
            BeforeEachDraw.follow(found) { if (icon?.get() === found) measureSoon(found) }
            return found
        }

        private fun findIcon(view: View): View? {
            if (view.javaClass.name == LockIconVisualizer.ICON_VIEW) return view
            if (view is ViewGroup) for (i in 0 until view.childCount) findIcon(view.getChildAt(i))?.let { return it }
            return null
        }
    }

    private companion object {
        const val MEDIA = "com.android.systemui.media.remedia.ui.compose.MediaKt"
        const val MEDIA_OBJECT = "com.android.systemui.media.remedia.ui.compose.Media"
        const val SHADE_TRANSITION = "com.android.systemui.statusbar.LockscreenShadeTransitionController"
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

        /** How long after a frame the card and the icon are looked at again, in milliseconds. */
        const val SETTLE_MS = 250L

        const val GLIDE_MS = 300L

        const val NANOS = 1e9f

        /** How far short of its end, in dp, a shrinking card starts to turn small, so it is not left bare as it lands. */
        const val HANDOVER_DP = 12f

        /** As expressive's default spatial spring, without its bounce: at either end there is nowhere to bounce to. */
        val RESIZE = ExpressiveSpring(dampingRatio = 1f, stiffness = ExpressiveSpring.DEFAULT_SPATIAL.stiffness)

        /** The key of the Compose group the lock screen's `Media` is composed in: any constant of our own. */
        const val GROUP = 0x504C534E
    }
}
