package my.github.MrxSiN.pixellockscreenevolved.host

import kotlin.math.abs

/**
 * What of the large player can be worked out without Android ([LockScreenLargePlayer], [LargePlayerControlsView]):
 * whether a large card fits above the lock icon, when a new measurement of that room is to be believed, and where the
 * large controls go in the room the card leaves them. Lengths are in dp.
 */
internal object LargePlayerLayout {

    /** The least room a large card needs: the app icon and output chip, the title and artist, then the least controls. */
    const val LEAST_ROOM = 210f

    /** How much more than [LEAST_ROOM] it takes to grow large again, so the card cannot flicker between the two. */
    const val HYSTERESIS = 24f

    /** Room kept on either side of the large controls. */
    const val SIDE = 16f

    private const val GAP = 8f

    /** An additional action's touch target. */
    private const val EXTRA = 48f

    /** The least a finger is given to hit. */
    private const val LEAST_TARGET = 48f

    /** How much wider than tall the play button is, room permitting. */
    private const val PILL = 1.7f

    /** Whether the card is to be large with [room] above the lock icon, having been large last where [was]. */
    fun largeFits(was: Boolean, room: Float): Boolean = room.isNaN() || room >= if (was) LEAST_ROOM else LEAST_ROOM + HYSTERESIS

    /**
     * The room believed, of the measurements read one after another: the first at once, then only one read twice
     * running, so a card caught while a wake or doze animation moves it changes nothing.
     */
    class Room {
        var believed = Float.NaN
            private set
        private var last = Float.NaN

        /** Takes [next] as just measured; true while it is to be measured once more. */
        fun read(next: Float): Boolean {
            val still = abs(next - last) < TOLERANCE
            last = next
            if (believed.isNaN()) {
                believed = next
                return true
            }
            if (still && abs(next - believed) >= TOLERANCE) believed = next
            return !still
        }

        private companion object {
            const val TOLERANCE = 1f
        }
    }

    /** The controls' sizes: the seek bar's height, whether it shows the times, and the play and skip buttons'. */
    data class Tier(val seek: Float, val times: Boolean, val play: Float, val skip: Float, val gap: Float) {
        fun height(seekShown: Boolean): Float = play + if (seekShown) seek + gap else 0f
    }

    /** From the most comfortable down to the smallest that keeps every target 48 dp. */
    val TIERS = listOf(
        Tier(seek = 64f, times = true, play = 72f, skip = 56f, gap = 4f),
        Tier(seek = 48f, times = false, play = 64f, skip = 56f, gap = 4f),
        Tier(seek = 48f, times = false, play = 56f, skip = 48f, gap = 0f),
        Tier(seek = 48f, times = false, play = 48f, skip = 48f, gap = 0f),
    )

    /** The largest [Tier] no taller than [available], or else the smallest. */
    fun tier(available: Float, seekShown: Boolean): Tier = TIERS.firstOrNull { it.height(seekShown) <= available } ?: TIERS.last()

    /** A button's place across the row: its left edge and width. */
    data class Slot(val left: Float, val width: Float)

    /** The row of buttons: the middle three where the player has transport controls, and the additional actions. */
    data class Row(val previous: Slot?, val play: Slot?, val next: Slot?, val extras: List<Slot>)

    /**
     * Places the buttons of [tier] across [width]: play in the middle with previous and next beside it and the
     * [extras] from the outer ends inward, or, without [transport] controls, the [extras] spread evenly.
     */
    fun row(width: Float, tier: Tier, transport: Boolean, extras: Int): Row {
        if (!transport) {
            val each = minOf(tier.skip, width / maxOf(extras, 1))
            return Row(null, null, null, List(extras) { Slot(width * (it + 0.5f) / extras - each / 2f, each) })
        }
        val onLeft = (extras + 1) / 2
        // The same room on both sides keeps play in the middle.
        val sides = 2f * onLeft * EXTRA
        val fixed = sides + 2f * (tier.skip + GAP)
        // Where even a round play button leaves too little room, the middle three close up to their least first.
        val spare = width - sides - 2f * LEAST_TARGET
        if (width < fixed + tier.play && spare >= LEAST_TARGET) {
            val left = onLeft * EXTRA
            return Row(
                previous = Slot(left, LEAST_TARGET),
                play = Slot(left + LEAST_TARGET, spare),
                next = Slot(left + LEAST_TARGET + spare, LEAST_TARGET),
                extras = List(extras) { Slot(if (it < onLeft) it * EXTRA else width - (extras - it) * EXTRA, EXTRA) },
            )
        }
        // Where that is not enough either, everything narrows alike.
        val scale = minOf(1f, width / (fixed + tier.play))
        val play = if (scale < 1f) tier.play * scale else minOf(width - fixed, tier.play * PILL)
        val skip = tier.skip * scale
        val gap = GAP * scale
        val extra = EXTRA * scale
        val playLeft = (width - play) / 2f
        return Row(
            previous = Slot(playLeft - gap - skip, skip),
            play = Slot(playLeft, play),
            next = Slot(playLeft + play + gap, skip),
            extras = List(extras) {
                Slot(if (it < onLeft) it * extra else width - (extras - it) * extra, extra)
            },
        )
    }
}
