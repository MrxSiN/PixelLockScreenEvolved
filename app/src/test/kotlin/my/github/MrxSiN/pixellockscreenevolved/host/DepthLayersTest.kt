package my.github.MrxSiN.pixellockscreenevolved.host

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The photo's layers: near the subject, the background filled behind them, the tilt they move by, and picking subjects. */
class DepthLayersTest {

    @Test
    fun nearLayerIsWhatIsNearTheSubjectButNotTheSubject() {
        // Ten pixels: the subject at depth 200 (2 to 5), the ground just behind it at 170, a wall far off at 20.
        val front = IntArray(10) { if (it in 2..5) 255 else 0 }
        val depth = intArrayOf(20, 20, 200, 200, 200, 200, 170, 170, 20, 20)
        val near = DepthComposite.nearLayer(front, depth)!!
        assertEquals(0, near[0])
        for (i in 2..5) assertEquals("subject $i", 0, near[i])
        assertEquals(255, near[6])
        assertEquals(0, near[9])
        assertNull(DepthComposite.nearLayer(IntArray(10), depth))
    }

    @Test
    fun holeTakesTheColourAroundIt() {
        val width = 8
        val red = 0xffff0000.toInt()
        val pixels = IntArray(width * width) { if (it % width in 3..4) 0xff00ff00.toInt() else red }
        // The green band is the hole; the red around it is known.
        val known = IntArray(pixels.size) { if (it % width in 3..4) 0 else 255 }
        val filled = HoleFill.fill(pixels, known, width, width)
        for (i in filled.indices) assertEquals("pixel $i", red, filled[i])
    }

    @Test
    fun forwardTiltIsEvenThroughUpright() {
        fun up(y: Float, z: Float) = FloatArray(9).also { it[7] = y; it[8] = z }
        assertEquals(0f, forwardTilt(up(1f, 0f)), 1e-6f)
        assertEquals(0.2f, forwardTilt(up(cos(0.2f), sin(0.2f))), 1e-5f)
        assertEquals(-0.2f, forwardTilt(up(cos(0.2f), -sin(0.2f))), 1e-5f)
        assertEquals((PI / 2).toFloat(), forwardTilt(up(0f, 1f)), 1e-5f)
    }

    @Test
    fun pickingASubjectSendsItBehindAndBack() {
        val size = 64
        // Two subjects far apart: a block on the left and one on the right.
        val found = IntArray(size * size) { i ->
            val x = i % size
            val y = i / size
            if (y in 20..40 && (x in 4..14 || x in 44..56)) 255 else 0
        }
        val edits = SubjectEdits(size, size, found, IntArray(found.size) { DepthComposite.UNEDITED }) { _, _, _, _ -> }
        val left = 30 * size + 8
        val right = 30 * size + 50
        assertTrue(edits.toggleSubjectAt(8f, 30f))
        assertEquals(0, edits.alphaAt(left))
        assertEquals(255, edits.alphaAt(right))
        assertTrue(edits.toggleSubjectAt(8f, 30f))
        assertEquals(255, edits.alphaAt(left))
        edits.undo()
        assertEquals(0, edits.alphaAt(left))
        assertFalse(edits.toggleSubjectAt(30f, 5f))
        assertNotNull(SubjectComponents.subjectAt(found, size, size, 50, 30))
    }
}
