package my.github.MrxSiN.pixellockscreenevolved.host

import kotlin.math.abs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChargeShowTest {

    private val pose = ChargePose()

    @Test
    fun everyActStartsAndEndsWithNothingShown() {
        for (act in ChargeAct.entries) {
            for (t in listOf(-1f, act.ms.toFloat())) {
                ChargeShow.pose(act, t, still = false, pose)
                assertEquals("$act", 0f, pose.core, 0f)
                assertEquals("$act", pose.head, pose.tail, 0f)
            }
            if (act == ChargeAct.NONE) continue
            // The last frame has all but gone, so its end is no cut.
            ChargeShow.pose(act, act.ms - 8f, still = false, pose)
            assertTrue("$act", pose.core in 0f..0.01f && pose.head - pose.tail < 0.01f)
        }
    }

    @Test
    fun nothingJumpsWithinAnAct() {
        for (act in ChargeAct.entries) {
            var core = 0f
            var fill = Float.NaN
            for (t in 0 until act.ms.toInt() step 8) {
                ChargeShow.pose(act, t.toFloat(), still = false, pose)
                assertTrue("$act core at $t", abs(pose.core - core) < 0.2f)
                if (!fill.isNaN()) assertTrue("$act fill at $t", abs(pose.fill - fill) < 0.05f)
                core = pose.core
                fill = pose.fill
            }
        }
    }

    @Test
    fun theCoreWaitsForTheEnergyToLand() {
        ChargeShow.pose(ChargeAct.CONNECT, ChargeShow.IMPACT_MS - 1f, still = false, pose)
        assertEquals(0f, pose.core, 0f)
        assertEquals(1f, pose.head, 0.01f)
    }

    @Test
    fun withAnimationsOffTheCoreStandsStill() {
        ChargeShow.pose(ChargeAct.CONNECT, 100f, still = true, pose)
        assertEquals(1f, pose.core, 0f)
        assertEquals(0f, pose.slosh, 0f)
        assertEquals(0f, pose.head, 0f)
    }

    @Test
    fun morePowerSipsMoreOften() {
        assertTrue(ChargeShow.beatGap(5f) > ChargeShow.beatGap(30f))
        assertEquals(ChargeShow.beatGap(ChargeShow.FULL_POWER_W), ChargeShow.beatGap(100f))
    }

    @Test
    fun eachShapeStaysWithinItsSizeAndReachesIt() {
        for (source in ChargeSource.entries) {
            val radii = (0 until 720).map { ChargeShow.radius(source, it * Moments.TURN / 720) }
            assertTrue("$source", radii.all { it in 0.7f..1.001f })
            assertEquals("$source", 1f, radii.max(), 0.01f)
        }
    }
}
