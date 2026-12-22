package my.github.MrxSiN.pixellockscreenevolved.host

import kotlin.math.cos
import kotlin.math.sin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionParallaxTest {

    /** The last row of a rotation matrix: where "up" points in the phone's frame. */
    private fun up(x: Float, y: Float, z: Float) = FloatArray(9).also { it[6] = x; it[7] = y; it[8] = z }

    @Test
    fun leanIsReadTheSameUprightAndFlat() {
        val lean = 0.2f
        // Held upright, screen to the face, turned like a wheel with the right side down: up tips toward -x.
        assertEquals(lean, sideTilt(up(-sin(lean), cos(lean), 0f)), 1e-5f)
        // Flat on its back, right side down.
        assertEquals(lean, sideTilt(up(-sin(lean), 0f, cos(lean))), 1e-5f)
    }

    @Test
    fun uprightLeanStaysSmallPastVertical() {
        // Leaning a little past upright, where roll from getOrientation wrapped through ±π.
        assertEquals(-0.05f, sideTilt(up(sin(0.05f), 0.99f, -0.1f)), 1e-3f)
    }

    @Test
    fun aClockAskFollowsBrieflyAndHomeFollowsWhileHeld() {
        assertTrue(followsTilt(listening = true, homeHeld = false, sinceAsk = 100, centred = true))
        assertFalse(followsTilt(listening = true, homeHeld = false, sinceAsk = 5_000, centred = true))
        // The home screen has no clock asking: held, the layers follow however long ago the last ask was.
        assertTrue(followsTilt(listening = true, homeHeld = true, sinceAsk = Long.MAX_VALUE / 2, centred = true))
    }

    @Test
    fun heldHomeNeedsTheSensorAndItsCentre() {
        assertFalse(followsTilt(listening = false, homeHeld = true, sinceAsk = 0, centred = true))
        assertFalse(followsTilt(listening = true, homeHeld = true, sinceAsk = 0, centred = false))
    }

    @Test
    fun sensorStopsAfterTheLastAskUnlessHomeHolds() {
        assertTrue(keepsListening(homeHeld = false, sinceAsk = 1_000))
        assertFalse(keepsListening(homeHeld = false, sinceAsk = 1_500))
        assertTrue(keepsListening(homeHeld = true, sinceAsk = 60_000))
    }

    @Test
    fun homeMovesOnlyWithTheSamePhotoOnShowAndTheKeyguardGone() {
        assertTrue(homeMotionWanted(ready = true, sharedWithHome = true, visible = true, interactive = true, keyguardLocked = false))
        // The home screen has a wallpaper of its own: the layers belong to the lock screen's photo.
        assertFalse(homeMotionWanted(ready = true, sharedWithHome = false, visible = true, interactive = true, keyguardLocked = false))
        // An app covers the wallpaper, the screen is off or dozing, the keyguard shows, or no layers were found.
        assertFalse(homeMotionWanted(ready = true, sharedWithHome = true, visible = false, interactive = true, keyguardLocked = false))
        assertFalse(homeMotionWanted(ready = true, sharedWithHome = true, visible = true, interactive = false, keyguardLocked = false))
        assertFalse(homeMotionWanted(ready = true, sharedWithHome = true, visible = true, interactive = true, keyguardLocked = true))
        assertFalse(homeMotionWanted(ready = false, sharedWithHome = true, visible = true, interactive = true, keyguardLocked = false))
    }
}
