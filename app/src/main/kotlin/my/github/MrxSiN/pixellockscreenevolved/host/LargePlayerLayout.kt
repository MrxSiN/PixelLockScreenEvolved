package my.github.MrxSiN.pixellockscreenevolved.host

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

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

    /** Room between the middle three and any additional actions in their row. */
    private const val GAP = 8f

    /** Between the additional actions by the title. */
    private const val TITLE_GAP = 4f

    /** The dead zone between previous or next and play: the least, and as far as it grows. */
    const val LEAST_DEAD = 20f
    private const val MOST_DEAD = 32f
    /** An additional action's touch target. */
    private const val EXTRA = 48f

    /** The least a finger is given to hit. */
    private const val LEAST_TARGET = 48f

    /** How much past its least width the play button's target grows, room permitting. */
    private const val PLAY_STRETCH = 1.2f

    /** Whether the card is to be large with [room] above the lock icon, having been large last where [was]. */
    fun largeFits(was: Boolean, room: Float): Boolean = room.isNaN() || room >= if (was) LEAST_ROOM else LEAST_ROOM + HYSTERESIS

    /**
     * Whether a card dragged [moved] dp down, or up where negative, and let go at [speed] dp a second, ends up small: a
     * flick says so by its way, a slow drag by how far it came from where it was, small or not.
     */
    fun endsSmall(was: Boolean, moved: Float, speed: Float): Boolean = when {
        abs(speed) > FLICK -> speed < 0
        was -> moved < FAR
        else -> moved < -FAR
    }

    /**
     * Whether a card held at [height] dp is SystemUI's [small] one, having been it last where [was]: only right down at
     * its height, so the two are the same size as one gives way to the other.
     */
    fun draggedSmall(was: Boolean, height: Float, small: Float): Boolean = height <= if (was) small + LEAVE else small

    /** How opaque the large controls are on a card [height] dp tall: gone by the [small] one's height, where they no longer fit. */
    fun controlsAlpha(height: Float, small: Float): Float =
        if (height.isNaN()) 1f else ((height - small) / (LEAST_ROOM - small)).coerceIn(0f, 1f)

    /**
     * The height for a card [shown] dp tall that is placed where it has [room]: no more than that, and, where [growing],
     * all of it up to the [most] it is to have (NaN where that is not known yet).
     */
    fun held(shown: Float, room: Float, most: Float, growing: Boolean): Float {
        val fitting = (if (most.isNaN()) room else minOf(room, most)).coerceAtLeast(LEAST_ROOM)
        return if (room <= shown - 1f || growing && fitting > shown) fitting else shown
    }

    /** How far, in dp, a finger takes the small card before it turns large, so it cannot flicker between the two. */
    private const val LEAVE = 4f

    private const val FLICK = 200f
    private const val FAR = 40f

    /** How long after one carousel changed the card another's change is an echo of it, in ms: longer than a wipe takes. */
    const val ECHO_MS = 1200L

    /** Whether a carousel's change of the card, [since] ms after the last, only echoes that: [another] one made it. */
    fun isEcho(another: Boolean, since: Long): Boolean = another && since < ECHO_MS

    /** How far a card showing [share] of its width has let go of its edges, 0 to 1: both cards of a pair say the same. */
    fun apart(share: Float): Float = (minOf(share, 1f - share) / LET_GO).coerceIn(0f, 1f)

    /** How opaque what is on a card is, [away] pages from the middle: gone while it is still narrow, so two never mix. */
    fun contentAlpha(away: Float): Float = (1f - abs(away) / FADED).coerceIn(0f, 1f)

    /**
     * How opaque one presentation's controls are [age] seconds after the card changed to it, or from it where not
     * [incoming]: the old are gone before the new are half there. NaN is a card that is not changing.
     */
    fun handover(incoming: Boolean, age: Float): Float = when {
        age.isNaN() -> 1f
        incoming -> ((age - 0.08f) / 0.17f).coerceIn(0f, 1f)
        else -> (1f - age / 0.1f).coerceIn(0f, 1f)
    }

    /** How much of the next player's sliver beside the card there is, [age] seconds after it changed to or from [large]. */
    fun sliver(large: Boolean, age: Float): Float {
        val way = if (age.isNaN()) 1f else (age / 0.25f).coerceIn(0f, 1f)
        val eased = way * way * (3 - 2 * way)
        return if (large) 1f - eased else eased
    }

    /** How long a change of presentation is followed, in seconds: past the end of SystemUI's own transition. */
    const val HANDOVER = 1f

    /** The share of the way over which cards let go, and by which what is on one has faded. */
    private const val LET_GO = 0.12f
    private const val FADED = 0.55f

    /**
     * The room believed, of the measurements read one after another: the first at once, then only one read twice
     * running, so a card caught while a wake or doze animation moves it changes nothing.
     */
    class Room {
        var believed = Float.NaN
            private set

        /** Whether [believed] was ever read twice running, rather than taken from the first look. */
        var confirmed = false
            private set
        private var last = Float.NaN

        /** Takes [next] as just measured; true while it is to be measured once more. */
        fun read(next: Float): Boolean {
            val still = abs(next - last) < TOLERANCE
            last = next
            confirmed = confirmed || still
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

    /**
     * The controls' sizes: the seek bar's height and whether it shows the times; the play and skip buttons' touch
     * heights and least widths; and the gap under the seek bar.
     */
    data class Tier(
        val seek: Float,
        val times: Boolean,
        val play: Float,
        val playWidth: Float,
        val skip: Float,
        val skipWidth: Float,
        val gap: Float,
    ) {
        fun height(seekShown: Boolean): Float = play + if (seekShown) seek + gap else 0f
    }

    /** From the most comfortable down to the smallest that keeps every target 48 dp. */
    val TIERS = listOf(
        Tier(seek = 64f, times = true, play = 96f, playWidth = 120f, skip = 72f, skipWidth = 88f, gap = 4f),
        Tier(seek = 64f, times = true, play = 80f, playWidth = 104f, skip = 64f, skipWidth = 76f, gap = 4f),
        Tier(seek = 48f, times = false, play = 72f, playWidth = 96f, skip = 56f, skipWidth = 68f, gap = 4f),
        Tier(seek = 48f, times = false, play = 56f, playWidth = 80f, skip = 48f, skipWidth = 56f, gap = 0f),
        Tier(seek = 48f, times = false, play = 48f, playWidth = 72f, skip = 48f, skipWidth = 48f, gap = 0f),
    )

    /** The largest [Tier] no taller than [available], or else the smallest. */
    fun tier(available: Float, seekShown: Boolean): Tier = TIERS.firstOrNull { it.height(seekShown) <= available } ?: TIERS.last()

    /**
     * Whether the additional actions stand by the title, in the place of SystemUI's play button: only where the card
     * composes that place ([playSlot]) and has transport controls. Otherwise they stay in the row.
     */
    fun extrasByTitle(transport: Boolean, playSlot: Boolean): Boolean = transport && playSlot

    /** How wide [count] additional actions are by the title. */
    fun titleWidth(count: Int): Float = if (count == 0) 0f else count * EXTRA + (count - 1) * TITLE_GAP

    /** A button's place across the row: its left edge and width. */
    data class Slot(val left: Float, val width: Float)

    /** The row of buttons: the middle three where the player has transport controls, and any additional actions. */
    data class Row(val previous: Slot?, val play: Slot?, val next: Slot?, val extras: List<Slot>)

    /**
     * Places the buttons of [tier] across [width]: play in the middle, previous and next apart from it by a dead zone
     * that grows with the width, so a finger on the move cannot take one for another; any [extras] not by the title
     * from the outer ends inward, or, without [transport] controls, spread evenly.
     */
    fun row(width: Float, tier: Tier, transport: Boolean, extras: Int): Row {
        if (!transport) {
            val each = minOf(EXTRA, width / maxOf(extras, 1))
            return Row(null, null, null, List(extras) { Slot(width * (it + 0.5f) / extras - each / 2f, each) })
        }
        val onLeft = (extras + 1) / 2
        // The same room on both sides keeps play in the middle.
        val side = if (extras == 0) 0f else onLeft * EXTRA + GAP
        val inner = width - 2 * side
        val least = 3 * LEAST_TARGET
        // Where not even the least targets fit, everything narrows alike.
        val scale = minOf(1f, width / (2 * side + least))
        var dead = 0f
        var skip = LEAST_TARGET * scale
        var play = skip
        if (scale >= 1f) {
            dead = ((inner - 2 * tier.skipWidth - tier.playWidth) / 2).coerceIn(LEAST_DEAD, MOST_DEAD)
                .coerceAtMost((inner - least) / 2)
            val room = inner - 2 * dead
            skip = (room * tier.skipWidth / (2 * tier.skipWidth + tier.playWidth)).coerceIn(LEAST_TARGET, tier.skipWidth)
            play = minOf(room - 2 * skip, tier.playWidth * PLAY_STRETCH)
        }
        val playLeft = (width - play) / 2f
        val extra = EXTRA * scale
        return Row(
            previous = Slot(playLeft - dead - skip, skip),
            play = Slot(playLeft, play),
            next = Slot(playLeft + play + dead, skip),
            extras = List(extras) { Slot(if (it < onLeft) it * extra else width - (extras - it) * extra, extra) },
        )
    }
}

/**
 * The large controls' morphing outlines as radii from the centre, so one shape turns into another by blending them;
 * worked out without Android. Angles are in radians from the right, clockwise on screen.
 */
internal object PlayerShapes {

    /** The scallops of the cookie and their depth, as a share of its radius. */
    const val LOBES = 10
    const val DEPTH = 0.11f

    /** A pill [width] by [height], no taller than it is wide: a circle where the two are equal. */
    fun pill(angle: Float, width: Float, height: Float): Float {
        val round = height / 2
        val straight = (width / 2 - round).coerceAtLeast(0f)
        val across = abs(cos(angle))
        val down = abs(sin(angle))
        return if (down > 0f && round * across / down <= straight) round / down
        else straight * across + sqrt((round * round - straight * straight * down * down).coerceAtLeast(0f))
    }

    /** Material's cookie of [radius] at its crowns, its scallops [depth] deep and turned by [turn]. */
    fun cookie(angle: Float, radius: Float, depth: Float, turn: Float): Float =
        radius * (1f - depth * (1f - VisualizerPainter.softLobe(LOBES * (angle - turn))))

    /** From the pill ([at] 0) to the cookie (1); a spring's overshoot carries a little past either. */
    fun morph(angle: Float, width: Float, height: Float, radius: Float, depth: Float, turn: Float, at: Float): Float {
        val pill = pill(angle, width, height)
        return pill + (cookie(angle, radius, depth, turn) - pill) * at
    }
}
