package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.res.Resources
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration

import kotlin.math.abs

import my.github.MrxSiN.pixellockscreenevolved.hook.Hooks

/**
 * Swiping the large player up makes it SystemUI's own, small one, so the notifications under it have room to be read
 * where they are; swiping that down makes it large again. The card follows the finger between the two.
 *
 * Touches are watched as they enter the lock screen's window. One that starts on the card and first moves up or down,
 * the way the card can go, is taken from SystemUI, which is told it was cancelled; it would have unlocked the phone or
 * pulled the shade down. Every other is SystemUI's as before: sideways to the next player or along the seek bar, a tap,
 * a long press, up on the small card or down on the large one.
 */
internal class LargePlayerSwipe(classLoader: ClassLoader, private val fit: LockScreenLargePlayer.Fit) {

    private val root = classLoader.hostClass("com.android.systemui.scene.ui.view.SceneWindowRootView")
    private val dispatch = root.getDeclaredMethod("dispatchTouchEvent", MotionEvent::class.java)

    // What SystemUI shows over the lock screen, the unlock screen above all, by way of what its window hands touches to.
    private val handler = root.getDeclaredField("motionEventHandler").apply { isAccessible = true }
    private val viewModel = handler.type.getDeclaredField("this$0").apply { isAccessible = true }
    private val scenes = viewModel.type.getDeclaredField("sceneInteractor").apply { isAccessible = true }
    private val overlays = classLoader.hostClass("com.android.systemui.scene.domain.interactor.SceneInteractor")
        .getMethod("getCurrentOverlaysAsState")
    private val density = Resources.getSystem().displayMetrics.density

    private enum class Touch { SYSTEMS, UNDECIDED, OURS, OVER }

    private var touch = Touch.SYSTEMS
    private var wasSmall = false
    private var downX = 0f
    private var downY = 0f
    private var heldY = 0f
    private var heldHeight = 0f
    private var velocity: VelocityTracker? = null

    fun install(hooks: Hooks) {
        hooks.around(dispatch) { args, proceed ->
            val event = args[0] as MotionEvent
            if (event.actionMasked == MotionEvent.ACTION_DOWN) down(event)
            if (touch == Touch.UNDECIDED && event.actionMasked == MotionEvent.ACTION_MOVE && isOurs(event)) {
                val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                proceed(listOf(cancel))
                cancel.recycle()
                take(event)
            }
            if (touch != Touch.OURS && touch != Touch.OVER) return@around proceed(args)
            if (touch == Touch.OURS) follow(event)
            true
        }
    }

    private fun down(event: MotionEvent) {
        // The last touch's end never came.
        if (touch == Touch.OURS) finish(wasSmall)
        touch = Touch.SYSTEMS
        downX = event.x
        downY = event.y
        if (fit.canResizeAt(downX, downY) && !isCovered()) touch = Touch.UNDECIDED
    }

    /** Whether anything stands over the lock screen, whose card stays where it is, unseen, behind the unlock screen. */
    private fun isCovered(): Boolean {
        val window = fit.window?.takeIf(root::isInstance) ?: return true
        val shown = overlays.invoke(scenes.get(viewModel.get(handler.get(window)))) as Collection<*>
        return shown.isNotEmpty()
    }

    /** Whether the touch has just turned out to be a swipe for the card; one that is anything else is let go for good. */
    private fun isOurs(event: MotionEvent): Boolean {
        val across = abs(event.x - downX)
        val along = event.y - downY
        if (event.pointerCount > 1 || event.eventTime - event.downTime > ViewConfiguration.getLongPressTimeout()) {
            touch = Touch.SYSTEMS
            return false
        }
        if (maxOf(across, abs(along)) < SLOP_DP * density) return false
        touch = Touch.SYSTEMS
        return abs(along) > across && (along > 0) == fit.isSmall
    }

    private fun take(event: MotionEvent) {
        touch = Touch.OURS
        wasSmall = fit.isSmall
        heldY = event.y
        heldHeight = if (wasSmall) LargePlayerLayout.LEAST_ROOM else fit.height()
        velocity = VelocityTracker.obtain()
        fit.isSmall = false
        fit.drag(heldHeight)
    }

    private fun follow(event: MotionEvent) {
        velocity?.addMovement(event)
        val moved = (event.y - heldY) / density
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> fit.drag(heldHeight + moved)
            MotionEvent.ACTION_UP -> {
                velocity?.computeCurrentVelocity(1000)
                val speed = (velocity?.yVelocity ?: 0f) / density
                finish(LargePlayerLayout.endsSmall(wasSmall, moved, speed))
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> finish(wasSmall)
        }
    }

    private fun finish(small: Boolean) {
        // What is left of it, as after a second finger, is no news to SystemUI, which was told it was cancelled.
        touch = Touch.OVER
        velocity?.recycle()
        velocity = null
        fit.settle(small)
    }

    private companion object {
        /** How far a finger goes before it is a swipe; the shade itself waits for no less. */
        const val SLOP_DP = 8f
    }
}
