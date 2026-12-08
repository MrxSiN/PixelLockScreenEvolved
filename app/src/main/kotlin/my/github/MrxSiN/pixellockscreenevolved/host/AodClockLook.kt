package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.Context
import android.graphics.Color

import java.util.Collections
import java.util.WeakHashMap

/**
 * The colour this module's clocks take on the always-on display, apart from the lock screen's: the one Wallpaper &
 * style chose ([AodClockColour]). Read from the setting once and followed, since a face is recoloured on every frame of its doze; faces [follow]ing it are recoloured as
 * the settings change.
 */
internal object AodClockLook {

    @Volatile
    private var choice = AodClockColour.STOCK

    private var accent = Color.WHITE
    private var watching = false
    private val faces = Collections.synchronizedMap(WeakHashMap<Any, (Any) -> Unit>())

    /**
     * Recolours [owner] with [recolour] whenever the settings change, from now on, while it lives. [recolour] is
     * handed the owner rather than holding it, so the owner can be let go.
     */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> follow(context: Context, owner: T, recolour: (T) -> Unit) {
        faces[owner] = recolour as (Any) -> Unit
        if (watching) return
        watching = true
        accent = context.getColor(android.R.color.system_accent1_100)
        val resolver = context.contentResolver
        val read = {
            choice = AodClockColour.get(resolver)
            synchronized(faces) { faces.entries.map { it.key to it.value } }.forEach { (face, recolour) -> recolour(face) }
        }
        AodClockColour.observe(resolver, read)
    }

    /** The colour on the always-on display, from the lock screen's [normal] and SystemUI's always-on [doze] colour. */
    fun dozing(normal: Int, doze: Int): Int = colour(choice, normal, doze, accent)

    /** [choice] of [normal], [doze], white or [accent]. */
    fun colour(choice: AodClockColour, normal: Int, doze: Int, accent: Int): Int = when (choice) {
        AodClockColour.STOCK -> doze
        AodClockColour.LOCK_SCREEN -> normal
        AodClockColour.WHITE -> Color.WHITE
        AodClockColour.ACCENT -> accent
    }
}
