package my.github.MrxSiN.pixellockscreenevolved.host

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup

import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method

import kotlin.math.roundToInt

import my.github.MrxSiN.pixellockscreenevolved.core.Logger
import my.github.MrxSiN.pixellockscreenevolved.hook.Hooks
import my.github.MrxSiN.pixellockscreenevolved.motion.ExpressiveSpring

/**
 * With more than one player, gives the large lock screen card the whole width and shows the others as records beside
 * its app icon ([LargePlayerRecords]): a tap plays the turn of the record and brings that player in, and a swipe does so
 * as before.
 *
 * SystemUI lays its cards out in Material's hero carousel, which squeezes the current one to keep a sliver of the next
 * in sight: fine for a wide, short card, a stray bubble beside a tall one. For the large card that sliver and its gap
 * are taken down to nothing, and [LargePlayerSwap] draws how one card gives way to the next. SystemUI also draws every card but the current one as a
 * thumbnail, a small disc, so a card on its way in or out shrank and the notifications below jumped up; the large
 * player's stay large all along. A record picks its card through the view model's own
 * `onCardSelected`, which SystemUI's carousel follows.
 *
 * Which cards are the lock screen's, and what they show, is [LargePlayerControls]'s to know. Everything is looked up
 * as this is made, which fails where any of it is missing; anything thrown later turns this alone off for the process and
 * leaves SystemUI's carousel.
 */
internal class LargePlayerDeck(
    classLoader: ClassLoader,
    private val logger: Logger,
    private val compose: ComposeHost,
    private val controls: LargePlayerControls,
) {

    private val pager = controls.media.declaredMethods.single { it.name.substringAfterLast('$') == "PagerContent" }
    private val pagerViewModelAt = pager.parameterTypes.indexOf(controls.viewModelType)
    private val pagerStyleAt = pager.parameterTypes.indexOfFirst { it.simpleName == "MediaPresentationStyle" }
    private val card = controls.composable("Card", controls.viewModelType)
    private val cardStyles = card.parameterTypes.indices.filter { card.parameterTypes[it] == pager.parameterTypes[pagerStyleAt] }
    private val cardChangedAt = card.parameterTypes.indexOf(compose.composerType) + 1
    private val carousel = classLoader.hostClass("androidx.compose.material3.carousel.CarouselKt")
        .declaredMethods.single { it.name.substringBefore('-') == "HorizontalCenteredHeroCarousel" }
    private val appIcon = controls.composable("AppIcon", controls.scopeType)
    private val select = controls.viewModelType.getMethod("onCardSelected", Int::class.javaPrimitiveType)
    private val selected = controls.viewModelType.getMethod("getCurrentIndex")
    private val padding: Method = classLoader.hostClass("androidx.compose.foundation.layout.PaddingKt")
        .declaredMethods.single { it.name == "padding-qDBjuR0\$default" }
    private val then: Method = classLoader.hostClass("androidx.compose.ui.Modifier").let { it.getMethod("then", it) }

    init {
        val float = Float::class.javaPrimitiveType
        // State, modifier, the widest item, the gap, fling behaviour, swiping, the least and most a small item takes, ...
        check(carousel.parameterTypes.withIndex().filter { it.value == float }.map { it.index } == listOf(WIDEST, SPACING, SMALL_LEAST, SMALL_MOST)) {
            "The hero carousel no longer takes its four sizes"
        }
        check(cardStyles.size == 2) { "Card no longer takes the player's presentation and its own" }
        check(pagerViewModelAt >= 0 && pagerStyleAt >= 0) { "PagerContent no longer takes a view model and a presentation" }
    }

    /** The view model whose lock screen carousel is now composing, and whether that is large. Composition is on the main thread. */
    private var paging: Any? = null
    private var pagingLarge = false
    private var broken = false
    private var data: Data? = null

    /** The view model whose carousel last changed which card is shown, and when. */
    private var chooser: WeakReference<Any>? = null
    private var chosenAt = 0L

    /** Where a card, whose class is renumbered from build to build, keeps what it plays: found on the first one met. */
    private class Data(val card: Class<*>) {
        val session: Field = card.field("\$session")
        val model: Field = session.type.field("\$dataModel")
        val art: Field = model.type.field("background")
        val title: Field = model.type.field("title")
        val app: Field = model.type.field("appName")
    }

    private val swap = runCatching { LargePlayerSwap(classLoader, logger, compose, controls, ::on) }
        .onFailure { logger.warn("The large player's cards change as SystemUI has them", it) }
        .getOrNull()

    /** Reads the settings first, so a change of them composes the caller again. */
    private fun on(): Boolean = controls.on() && !broken

    private fun fail(error: Throwable) {
        if (broken) return
        broken = true
        logger.warn("The large player's records failed; it keeps SystemUI's carousel", error)
        controls.composeAgain()
    }

    fun install(hooks: Hooks) {
        hooks.around(pager) { args, proceed ->
            val large = large(args[pagerStyleAt])
            paging = args[pagerViewModelAt]!!.takeIf { on() && it in controls.lockViewModels }
            pagingLarge = large
            paging?.let { swap?.changed(it, large) }
            try {
                proceed(args)
            } finally {
                paging = null
            }
        }
        hooks.replaceArguments(carousel) { _, args ->
            val viewModel = paging ?: return@replaceArguments args
            swap?.composing(viewModel, args[0]!!)
            val share = swap?.sliver(pagingLarge) ?: if (pagingLarge) 0f else 1f
            if (share == 1f) return@replaceArguments args
            args.toMutableList().also { for (at in intArrayOf(SPACING, SMALL_LEAST, SMALL_MOST)) it[at] = (args[at] as Float) * share }
        }
        swap?.install(hooks) { paging != null && pagingLarge }
        hooks.replaceArguments(card) { _, args ->
            val large = cardStyles.map(args::get).find(::large)
            // The low bit is the card composing itself again, with what it was last handed.
            if (large == null || (args[cardChangedAt] as Int) and 1 != 0 || args[0]!! !in controls.lockViewModels || !on()) return@replaceArguments args
            args.toMutableList().also {
                for (at in cardStyles) it[at] = large
                it[cardChangedAt] = cardStyles.fold(args[cardChangedAt] as Int) { changed, at -> changed and ComposeHost.unmarked(at) }
            }
        }
        hooks.replaceArguments(select) { viewModel, args -> if (on()) listOf(chosen(viewModel!!, args[0] as Int)) else args }
        val composerAt = appIcon.parameterTypes.indexOf(compose.composerType)
        hooks.around(appIcon) { args, proceed ->
            val result = proceed(args)
            val card = args[0]?.let(controls::card)
            // The low bit is the icon composing itself again: the records stand beside it, not in it.
            if (card != null && (args[composerAt + 1] as Int) and 1 == 0) records(card, args[composerAt]!!)
            result
        }
    }

    /**
     * The card to select where [viewModel]'s carousel asks for [wanted]. Every carousel shares one selection and scrolls
     * to it, telling of each card it passes; two alive at once, as one fades out and another wakes, can so overrule each
     * other for good, the cards wiping back and forth. No finger moves two of them at once: what one asks for right
     * after another changed it is such an echo, and the selection stands.
     */
    private fun chosen(viewModel: Any, wanted: Int): Int {
        val current = selected.invoke(viewModel) as Int
        if (wanted == current) return wanted
        val now = SystemClock.uptimeMillis()
        val last = chooser?.get()
        if (LargePlayerLayout.isEcho(another = last != null && last !== viewModel, since = now - chosenAt)) return current
        chooser = WeakReference(viewModel)
        chosenAt = now
        return wanted
    }

    private fun large(style: Any?) = (style as Enum<*>).name == "Large"

    /** Composes the other players' records in the header's box, beside the app icon; the group is always there. */
    private fun records(card: LargePlayerControls.Card, composer: Any) {
        val context = controls.context(composer)
        compose.replaceable(composer, GROUP) {
            val others = runCatching { if (on()) others(card) else emptyList() }.onFailure(::fail).getOrDefault(emptyList())
            if (others.isEmpty()) return@replaceable
            val remembered = compose.remembered(composer)
            runCatching {
                val view = remembered as? LargePlayerRecords ?: LargePlayerRecords(context, ::fail).also { compose.remember(composer, it) }
                view.show(others, controls.blocked(card))
                val sized = controls.size.invoke(null, controls.modifierCompanion, LargePlayerLayout.titleWidth(others.size), LargePlayerRecords.SIZE)
                val placed = padding.invoke(null, controls.modifierCompanion, START, TOP, 0f, 0f, END_AND_BOTTOM, null)
                controls.clockView.invoke(null, view, controls.faded(then.invoke(placed, sized)!!), composer)
            }.onFailure(::fail).getOrThrow()
        }
    }

    // ponytail: the first few only; the header has no room for more, and a swipe still reaches the rest.
    private fun others(card: LargePlayerControls.Card): List<PlayerButton> =
        controls.sessions(card.viewModel).withIndex().filter { it.index != card.index }.take(MOST).map { (index, session) ->
            record(session!!) { select.invoke(card.viewModel, index) }
        }

    /** Another player as a button for it: its album art, and what it plays. */
    private fun record(session: Any, onClick: () -> Unit): PlayerButton {
        val at = data?.takeIf { it.card == session.javaClass } ?: Data(session.javaClass).also { data = it }
        val model = at.model.get(at.session.get(session))
        val art = at.art.get(model)
        return PlayerButton(
            art ?: at.card,
            drawable = { context -> art?.let { controls.drawable(it, context) } },
            description = { listOfNotNull(at.title.get(model), at.app.get(model)).joinToString(prefix = "Switch to ") },
            onClick = onClick,
        )
    }

    private companion object {
        /** Where the carousel takes its sizes. */
        const val WIDEST = 2
        const val SPACING = 3
        const val SMALL_LEAST = 6
        const val SMALL_MOST = 7

        /** The key of the Compose group the records are composed in: any constant of our own. */
        const val GROUP = 0x504C5352

        const val MOST = 3

        /** Past the app icon, which stands 16 dp in and is 24 dp across, and level with it. */
        const val START = 44f
        const val TOP = 4f

        /** `padding`'s mask for leaving its end and bottom at none. */
        const val END_AND_BOTTOM = 0b1100
    }
}

/** The other players as records in a row of 48 dp targets, [LargePlayerLayout.titleWidth] wide. */
@SuppressLint("ViewConstructor")
internal class LargePlayerRecords(context: Context, private val onFault: (Throwable) -> Unit) : ViewGroup(context) {

    private val side = (SIZE * resources.displayMetrics.density).roundToInt()
    private var blocked = false

    init {
        layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        clipChildren = false
    }

    fun show(players: List<PlayerButton>, blocked: Boolean) {
        this.blocked = blocked
        importantForAccessibility =
            if (blocked) IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else IMPORTANT_FOR_ACCESSIBILITY_AUTO
        while (childCount < players.size) addView(RecordButtonView(context, onFault))
        while (childCount > players.size) removeViewAt(childCount - 1)
        players.forEachIndexed { i, player -> (getChildAt(i) as RecordButtonView).show(player) }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val exact = MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY)
        for (i in 0 until childCount) getChildAt(i).measure(exact, exact)
        setMeasuredDimension(resolveSize(childCount * side, widthMeasureSpec), resolveSize(side, heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val step = if (childCount < 2) 0 else (right - left - side) / (childCount - 1)
        for (i in 0 until childCount) {
            val at = if (layoutDirection == View.LAYOUT_DIRECTION_RTL) childCount - 1 - i else i
            getChildAt(i).layout(at * step, 0, at * step + side, side)
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean = !blocked && super.dispatchTouchEvent(event)

    override fun shouldDelayChildPressedState(): Boolean = false

    companion object {
        const val SIZE = 48f
    }
}

/** Another player as a record of its album art, which gives under the finger and spins as it is put on. */
@SuppressLint("ViewConstructor")
internal class RecordButtonView(context: Context, onFault: (Throwable) -> Unit) : PlayerButtonView(context, onFault) {

    private val spin = Springy(ExpressiveSpring.FAST_SPATIAL)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG)
    private val disc = Path()

    fun show(player: PlayerButton) {
        if (!bind(player)) return
        // A picture, not a glyph: its own colours stay.
        if (take(player.icon, Color.WHITE) { copy(player) }) picture?.setTintList(null)
    }

    override val animating: Boolean get() = spin.moving

    override fun tapped() = spin.from(-1f)

    override fun paint(canvas: Canvas, pressed: Float) {
        val middle = width / 2f
        val radius = DISC / 2 * density * (1f - PRESS_SHRINK * pressed)
        canvas.save()
        canvas.rotate(SPIN * spin.value(), middle, middle)
        disc.rewind()
        disc.addCircle(middle, middle, radius, Path.Direction.CW)
        label.color = VINYL
        canvas.drawPath(disc, label)
        picture?.let { art ->
            canvas.save()
            canvas.clipPath(disc)
            // Its shorter side spans the disc.
            val wide = art.intrinsicWidth.coerceAtLeast(1).toFloat()
            val tall = art.intrinsicHeight.coerceAtLeast(1).toFloat()
            val scale = 2 * radius / minOf(wide, tall)
            val across = (wide * scale / 2).roundToInt()
            val down = (tall * scale / 2).roundToInt()
            val at = middle.roundToInt()
            art.setBounds(at - across, at - down, at + across, at + down)
            art.draw(canvas)
            canvas.restore()
        }
        line.color = GROOVE
        line.strokeWidth = density
        for (groove in GROOVES) canvas.drawCircle(middle, middle, radius * groove, line)
        canvas.drawCircle(middle, middle, radius * HOLE, label)
        line.color = RIM
        line.strokeWidth = RIM_WIDTH * density
        canvas.drawCircle(middle, middle, radius, line)
        canvas.drawCircle(middle, middle, radius * HOLE, line)
        shape.set(disc)
        stateLayer(canvas, pressed)
        canvas.restore()
    }

    private companion object {
        /** Lengths in dp; the rings and the hole as shares of the disc's radius. */
        const val DISC = 36f
        const val RIM_WIDTH = 1.5f
        val GROOVES = floatArrayOf(0.5f, 0.75f)
        const val HOLE = 0.18f

        const val VINYL = 0xFF141414.toInt()
        const val GROOVE = 0x40000000
        const val RIM = 0xE6FFFFFF.toInt()

        const val PRESS_SHRINK = 0.12f

        /** How far a record turns as it is put on, in degrees. */
        const val SPIN = 270f
    }
}
