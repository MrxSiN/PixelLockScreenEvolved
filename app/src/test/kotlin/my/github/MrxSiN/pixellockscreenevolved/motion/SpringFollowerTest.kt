package my.github.MrxSiN.pixellockscreenevolved.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpringFollowerTest {

    private val follower = SpringFollower(ExpressiveSpring.FAST_SPATIAL)

    @Test
    fun itFollowsTheSpringItIsMadeOf() {
        follower.target = 1f
        repeat(12) {
            follower.advance(1 / 120f)
            assertEquals(ExpressiveSpring.FAST_SPATIAL.valueAt((it + 1) / 120f), follower.value, 0.03f)
        }
    }

    @Test
    fun itGoesALittlePastItsTargetAndComesToRestThere() {
        follower.target = 1f
        repeat(20) { follower.advance(1 / 60f) }
        follower.target = 0f
        var least = 1f
        repeat(120) {
            follower.advance(1 / 60f)
            least = minOf(least, follower.value)
        }
        assertTrue("$least", least < -0.05f && least > -0.15f)
        assertTrue(follower.resting)
        assertEquals(0f, follower.value, 0f)
    }

    @Test
    fun aLongPauseDoesNotMakeItJump() {
        follower.target = 1f
        follower.advance(10f)
        assertTrue(follower.value < 1f)
    }
}
