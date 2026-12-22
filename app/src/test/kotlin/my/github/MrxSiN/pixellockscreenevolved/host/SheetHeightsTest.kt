package my.github.MrxSiN.pixellockscreenevolved.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SheetHeightsTest {

    @Test
    fun colorIsOnlyRaised() {
        assertEquals(listOf(300, 500, 200, 80), sheetHeightsWith(listOf(300, 250, 200, 80), size = 200, color = 500))
        assertNull(sheetHeightsWith(listOf(300, 500, 200, 80), size = 200, color = 250))
    }

    @Test
    fun sizeFollowsBothWaysAndAnUnrecordedColorIsLeftToThePicker() {
        assertEquals(listOf(300, null, 150, 80), sheetHeightsWith(listOf(300, null, 200, 80), size = 150, color = 500))
    }
}
