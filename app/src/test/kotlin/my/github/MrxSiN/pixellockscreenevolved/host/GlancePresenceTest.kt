package my.github.MrxSiN.pixellockscreenevolved.host

import org.junit.Assert.assertEquals
import org.junit.Test

class GlancePresenceTest {

    private fun presence(doze: Float, lock: Boolean, aod: Boolean) = ComposedSmartspacePlacement.presence(doze, lock, aod)

    @Test
    fun shownBesideAnythingButALargeModuleFace() {
        assertEquals(1f, presence(Float.NaN, lock = true, aod = true), 0f)
    }

    @Test
    fun eachSettingHidesItsOwnScreen() {
        assertEquals(0f, presence(0f, lock = true, aod = false), 0f)
        assertEquals(1f, presence(1f, lock = true, aod = false), 0f)
        assertEquals(1f, presence(0f, lock = false, aod = true), 0f)
        assertEquals(0f, presence(1f, lock = false, aod = true), 0f)
    }

    @Test
    fun fadesWithTheDozeBetweenThem() {
        assertEquals(0.25f, presence(0.25f, lock = true, aod = false), 1e-6f)
        assertEquals(0.75f, presence(0.25f, lock = false, aod = true), 1e-6f)
        assertEquals(1f, presence(0.5f, lock = false, aod = false), 0f)
        assertEquals(0f, presence(0.5f, lock = true, aod = true), 0f)
    }
}
