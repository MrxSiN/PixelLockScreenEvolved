package my.github.MrxSiN.pixellockscreenevolved.host

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OpaqueBoundsTest {

    private fun bounds(vararg rows: String) = opaqueBounds(rows[0].length, rows.size) { y ->
        IntArray(rows[y].length) { if (rows[y][it] == '#') 0x01000000 else 0x00FFFFFF }
    }

    @Test
    fun holdsEveryPixelWithAnyAlpha() {
        assertEquals(WallpaperPlacement.Crop(1, 1, 4, 3), bounds(".....", "..##.", ".#...", "....."))
        assertEquals(WallpaperPlacement.Crop(0, 0, 3, 2), bounds("#..", "..#"))
    }

    @Test
    fun clearAllOverHasNone() = assertNull(bounds("...", "..."))
}
