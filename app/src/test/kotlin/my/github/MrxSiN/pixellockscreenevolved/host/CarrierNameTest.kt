package my.github.MrxSiN.pixellockscreenevolved.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CarrierNameTest {

    @Test
    fun nothingTypedIsNotSet() {
        assertNull(carrierName(null))
        assertNull(carrierName(""))
        assertNull(carrierName(" \n\t "))
        assertNull(carrierName("\u0000\u0007"))
    }

    @Test
    fun aNameIsOneTrimmedLineWithoutControlCharacters() {
        assertEquals("My Phone", carrierName("  My Phone  "))
        assertEquals("My Phone", carrierName("My\nPho\u0000ne\n"))
    }

    @Test
    fun aLongNameIsCutWithoutSplittingAnEmoji() {
        val full = "a".repeat(MAX_CARRIER_NAME_LENGTH)
        assertEquals(full, carrierName(full + "b"))
        assertEquals("a".repeat(MAX_CARRIER_NAME_LENGTH - 1), carrierName("a".repeat(MAX_CARRIER_NAME_LENGTH - 1) + "\uD83D\uDE00"))
    }
}
