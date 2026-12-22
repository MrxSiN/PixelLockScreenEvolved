package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.view.View

import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.WeakHashMap

import my.github.MrxSiN.pixellockscreenevolved.core.Logger
import my.github.MrxSiN.pixellockscreenevolved.hook.Hooks

/** The few calls on the host's Compose runtime the large player makes; SystemUI's R8 keeps these names. */
internal class ComposeHost(classLoader: ClassLoader) {
    val composerType: Class<*> = classLoader.hostClass("androidx.compose.runtime.Composer")
    private val mutableStateOf = classLoader.hostClass("androidx.compose.runtime.SnapshotStateKt")
        .declaredMethods.single { it.name == "mutableStateOf\$default" && it.parameterTypes.size == 4 }
    private val getValue = classLoader.hostClass("androidx.compose.runtime.State").getMethod("getValue")
    private val setValue = classLoader.hostClass("androidx.compose.runtime.MutableState").getMethod("setValue", Any::class.java)
    private val startMovable = composerType.getMethod("startMovableGroup", Int::class.javaPrimitiveType, Any::class.java)
    private val endMovable = composerType.getMethod("endMovableGroup")
    private val startReplace = composerType.getMethod("startReplaceGroup", Int::class.javaPrimitiveType)
    private val endReplace = composerType.getMethod("endReplaceGroup")
    private val rememberedValue = composerType.getMethod("rememberedValue")
    private val updateRememberedValue = composerType.getMethod("updateRememberedValue", Any::class.java)

    /** A new `MutableState`: what reads it while composing or measuring is run again as it changes. */
    fun state(initial: Any): Any = mutableStateOf.invoke(null, initial, null, DEFAULT_POLICY, null)!!

    fun read(state: Any): Any? = getValue.invoke(state)

    fun write(state: Any, value: Any) {
        setValue.invoke(state, value)
    }

    /** Composes [body] in a group of its own, so what it composed before this module was here is composed afresh. */
    fun <T> movable(composer: Any, key: Int, body: () -> T): T {
        startMovable.invoke(composer, key, Unit)
        val result = body()
        endMovable.invoke(composer)
        return result
    }

    fun replaceable(composer: Any, key: Int, body: () -> Unit) {
        startReplace.invoke(composer, key)
        try {
            body()
        } finally {
            endReplace.invoke(composer)
        }
    }

    fun remembered(composer: Any): Any? = rememberedValue.invoke(composer)

    fun remember(composer: Any, value: Any) {
        updateRememberedValue.invoke(composer, value)
    }

    private companion object {
        /** `mutableStateOf`'s mask for leaving its mutation policy at structural equality. */
        const val DEFAULT_POLICY = 2
    }
}

/**
 * Puts [LargePlayerControlsView] in the large lock screen card in place of SystemUI's seek bar row, play button and
 * additional actions, driven by the card's own view model, so custom actions, enabled states, falsing checks and
 * descriptions stay SystemUI's.
 *
 * The composables are told apart by the `ContentScope` they are handed: each card's large scene has its own, noted
 * as its `CardForegroundContent` composes. The lock screen's cards are those of the view model [composingLockScreen]
 * was true for as its carousel composed. Each replaced call reads [settings] while composing, so a change of it
 * recomposes the card. A call a composable makes to recompose itself (the low bit of its `changed` argument) is let
 * through, as its place in the composition already holds SystemUI's own.
 *
 * Everything is looked up as this is made, which fails where any of it is missing; anything thrown later turns the
 * rework off for the process and leaves SystemUI's layout.
 */
internal class LargePlayerControls(
    classLoader: ClassLoader,
    private val logger: Logger,
    private val compose: ComposeHost,
    private val settings: () -> Any,
    private val composingLockScreen: () -> Boolean?,
) {
    private val media = classLoader.hostClass("$REMEDIA.compose.MediaKt")
    private val scopeType = classLoader.hostClass("com.android.compose.animation.scene.ContentScope")
    private val viewModelType = classLoader.hostClass("$VIEW_MODEL.MediaViewModel")
    private val navigationType = classLoader.hostClass("$VIEW_MODEL.MediaNavigationViewModel")
    private val playPauseType = classLoader.hostClass("$VIEW_MODEL.MediaPlayPauseActionViewModel")
    private val secondaryType = classLoader.hostClass("$VIEW_MODEL.MediaSecondaryActionViewModel")

    private val carousel = composable("CardCarousel", viewModelType)
    private val content = composable("CardForegroundContent", scopeType)
    private val navigation = composable("Navigation", scopeType, navigationType)
    private val playPause = composable("PlayPauseAction", scopeType, playPauseType)
    private val secondary = composable("SecondaryAction", scopeType, secondaryType)

    private val contentViewModelAt = content.parameterTypes.indexOf(viewModelType)
    private val coloursAt = contentViewModelAt + 4
    private val navigationModifierAt = navigation.parameterTypes.indexOf(classLoader.hostClass("androidx.compose.ui.Modifier"))

    init {
        // CardForegroundContent: ..., view model, index, large layout, pushed to the bottom, colours, ...
        val boolean = Boolean::class.javaPrimitiveType
        check(contentViewModelAt >= 0 && content.parameterTypes.slice(contentViewModelAt + 1..contentViewModelAt + 3) == listOf(Int::class.javaPrimitiveType, boolean, boolean)) {
            "CardForegroundContent no longer takes a card index and its two layout flags"
        }
        check(navigation.parameterTypes.slice(2..4).all { it == boolean } && navigationModifierAt >= 0) {
            "Navigation no longer takes its three flags and a modifier"
        }
    }

    private val getCards = viewModelType.getMethod("getCards")
    private val showingType = classLoader.hostClass("$VIEW_MODEL.MediaNavigationViewModel\$Showing")
    private val hiddenType = classLoader.hostClass("$VIEW_MODEL.MediaNavigationViewModel\$Hidden")
    private val showingLeft = showingType.field("left")
    private val showingRight = showingType.field("right")
    private val hiddenLeft = hiddenType.field("left")
    private val hiddenRight = hiddenType.field("right")
    private val progress = showingType.field("progress")
    private val squiggly = showingType.field("isSquiggly")
    private val progressText = showingType.field("progressText")
    private val durationText = showingType.field("durationText")
    private val seekDescription = showingType.field("contentDescription")
    private val scrubChange = showingType.field("onScrubChange")
    private val scrubFinished = showingType.field("onScrubFinished")

    private val actionType = classLoader.hostClass("$VIEW_MODEL.MediaSecondaryActionViewModel\$Action")
    private val actionIcon = actionType.field("icon")
    private val actionClick = actionType.field("onClick")
    private val playIcon = playPauseType.field("icon")
    private val playState = playPauseType.field("state")
    private val playClick = playPauseType.field("onClick")

    private val iconType = classLoader.hostClass("$SHARED.Icon")
    private val iconDescription = iconType.getMethod("getContentDescription")
    private val loadedType = classLoader.hostClass("$SHARED.Icon\$Loaded")
    private val loadedDrawable = loadedType.field("drawable")
    private val resourceType = classLoader.hostClass("$SHARED.Icon\$Resource")
    private val resourceId = resourceType.field("resId")
    private val textType = classLoader.hostClass("$SHARED.ContentDescription\$Loaded")
    private val text = textType.field("description")
    private val textResource = classLoader.hostClass("$SHARED.ContentDescription\$Resource").field("res")

    private val invoke0 = function(classLoader, 0)
    private val invoke1 = function(classLoader, 1)
    private val invoke2 = function(classLoader, 2)
    private val offset: Method = classLoader.hostClass("androidx.compose.ui.geometry.Offset").getMethod("box-impl", Long::class.javaPrimitiveType)

    private val consume = compose.composerType.getMethod("consume", classLoader.hostClass("androidx.compose.runtime.CompositionLocal"))
    private val localContext = classLoader.hostClass("androidx.compose.ui.platform.AndroidCompositionLocals_androidKt").getField("LocalContext")
    private val clockView = classLoader.hostClass("com.android.systemui.customization.clocks.view.DefaultClockFaceLayout\$Companion")
        .getMethod("clockView", View::class.java, navigation.parameterTypes[navigationModifierAt], compose.composerType)

    /** The colours are only nice to have: without them the play button is white. */
    private val colours: Colours? = runCatching { Colours(classLoader, content.parameterTypes[coloursAt]) }
        .onFailure { logger.warn("The large controls cannot read the card's colours", it) }
        .getOrNull()

    private class Card(val viewModel: Any, val index: Int, val colours: Any?)

    private class CardMembers(val type: Class<*>, val playPause: Field, val additional: Method, val guts: Method, val gutsVisible: Field)

    /** By the card scene's `ContentScope`. Main thread, as composition is. */
    private val cards = WeakHashMap<Any, Card>()
    private val lockViewModels = WeakHashMap<Any, Boolean>()
    private var members: CardMembers? = null
    private var broken = false

    fun install(hooks: Hooks) {
        hooks.before(carousel) { _, args ->
            val lockScreen = composingLockScreen() ?: return@before
            val viewModel = args[0] ?: return@before
            if (lockScreen) lockViewModels[viewModel] = true else lockViewModels.remove(viewModel)
        }
        hooks.before(content) { _, args ->
            val scope = args[0] ?: return@before
            val viewModel = args[contentViewModelAt] ?: return@before
            // The large presentation alone both lays out large and pushes its rows to the bottom.
            val large = args[contentViewModelAt + 2] == true && args[contentViewModelAt + 3] == true
            if (large && viewModel in lockViewModels) {
                cards[scope] = Card(viewModel, args[contentViewModelAt + 1] as Int, args[coloursAt])
            } else {
                cards.remove(scope)
            }
        }
        // Ours first: the row is put in place before SystemUI's own play button and actions are left out.
        replace(hooks, navigation, ::compose)
        replace(hooks, playPause) { _, _, _ -> }
        replace(hooks, secondary) { _, _, _ -> }
    }

    /** Where [method] is called for a large lock screen card with the rework on, runs [instead] of it. */
    private fun replace(hooks: Hooks, method: Method, instead: (Card, List<Any?>, (List<Any?>) -> Any?) -> Unit) {
        val changedAt = method.parameterTypes.indexOf(compose.composerType) + 1
        hooks.around(method) { args, proceed ->
            val card = args[0]?.let(cards::get)
            if (card == null || (args[changedAt] as Int) and 1 != 0 || !active()) return@around proceed(args)
            instead(card, args, proceed)
            null
        }
    }

    /** Whether the rework is on; reading [settings] has the composition run again as they change. */
    private fun active(): Boolean {
        compose.read(settings())
        return !broken && NowPlayingBackdrop.largeControls
    }

    private fun compose(card: Card, args: List<Any?>, proceed: (List<Any?>) -> Any?) {
        val composer = args[navigation.parameterTypes.indexOf(compose.composerType)]!!
        var view: LargePlayerControlsView? = null
        val model = runCatching { model(card, args) }.getOrElse {
            fail(it)
            null
        }
        if (model == null) {
            proceed(args)
            return
        }
        val context = consume.invoke(composer, localContext.get(null)) as Context
        compose.replaceable(composer, GROUP) {
            // Remembered where it is composed, as `remember` would; one a replaced copy of the module left is dropped.
            view = compose.remembered(composer) as? LargePlayerControlsView
                ?: runCatching { LargePlayerControlsView(context, ::fail) }.onFailure(::fail).getOrNull()?.also { compose.remember(composer, it) }
            view?.let {
                runCatching { it.show(model) }.onFailure(::fail)
                runCatching { clockView.invoke(null, it, args[navigationModifierAt], composer) }.onFailure(::fail).getOrThrow()
            }
        }
    }

    /** What the card shows now, or null for one whose player has just gone. */
    private fun model(card: Card, args: List<Any?>): PlayerModel? {
        val session = (getCards.invoke(card.viewModel) as List<*>).getOrNull(card.index) ?: return null
        val members = membersOf(session.javaClass)
        val state = args[1]!!
        val seekShown = args[2] == true
        // Previous and next, and the play button with them, where the card lays out a play button at all.
        val previousShown = args[3] == true
        val nextShown = args[4] == true
        val showing = showingType.isInstance(state)
        val left = if (showing) showingLeft.get(state) else hiddenLeft.get(state)
        val right = if (showing) showingRight.get(state) else hiddenRight.get(state)
        val playModel = if (previousShown) members.playPause.get(session) else null
        val playing = playModel?.let { playState.get(it)!!.javaClass.name.substringAfterLast('$') }
        val (primary, onPrimary) = colours?.of(card.colours) ?: (Color.WHITE to Color.BLACK)
        return PlayerModel(
            play = playModel?.let { button(playIcon.get(it)!!, playClick.get(it)) },
            playing = playing != null && playing != "Paused",
            buffering = playing == "Buffering",
            previous = if (previousShown) action(left) else null,
            next = if (nextShown) action(right) else null,
            transport = previousShown || nextShown,
            extras = (members.additional.invoke(session) as List<*>).mapNotNull(::action),
            seek = if (showing && seekShown) seek(state) else null,
            primary = primary,
            onPrimary = onPrimary,
            blocked = members.gutsVisible.get(members.guts.invoke(session)) == true,
        )
    }

    /** A card's class is generated, renumbered from build to build: its members are found on the first card met. */
    private fun membersOf(type: Class<*>): CardMembers {
        members?.takeIf { it.type == type }?.let { return it }
        val guts = type.getMethod("getGuts")
        return CardMembers(type, type.field("playPauseAction"), type.getMethod("getAdditionalActions"), guts, guts.returnType.field("isVisible"))
            .also { members = it }
    }

    /** An action's button, or null for the empty and space-keeping ones. */
    private fun action(model: Any?): PlayerButton? =
        if (actionType.isInstance(model)) button(actionIcon.get(model)!!, actionClick.get(model)) else null

    private fun button(icon: Any, click: Any?) = PlayerButton(
        icon,
        drawable = { context -> drawable(icon, context) },
        description = { context -> description(icon, context) },
        onClick = click?.let { { invoke0.invoke(it) } },
    )

    private fun drawable(icon: Any, context: Context): Drawable? = when {
        loadedType.isInstance(icon) -> loadedDrawable.get(icon) as Drawable
        resourceType.isInstance(icon) -> context.getDrawable(resourceId.getInt(icon))
        else -> null
    }

    private fun description(icon: Any, context: Context): CharSequence? {
        val description = iconDescription.invoke(icon) ?: return null
        return if (textType.isInstance(description)) text.get(description) as String
        else context.getString(textResource.getInt(description))
    }

    private fun seek(state: Any): PlayerSeek {
        val change = scrubChange.get(state)
        val finished = scrubFinished.get(state)
        return PlayerSeek(
            progress = progress.getFloat(state),
            squiggly = squiggly.getBoolean(state),
            elapsed = progressText.get(state) as String,
            total = durationText.get(state) as String,
            description = seekDescription.get(state) as String?,
            // SystemUI's own callbacks throw for a card the carousel is moving away from: that drag is dropped.
            onChange = change?.let { callback -> { at: Float -> runCatching { invoke1.invoke(callback, at) } } },
            onFinished = finished?.let { callback ->
                { across: Float, down: Float, taken: Boolean ->
                    // A Compose Offset: x in the upper half, y in the lower.
                    val packed = (across.toRawBits().toLong() shl 32) or (down.toRawBits().toLong() and 0xFFFFFFFFL)
                    runCatching { invoke2.invoke(callback, offset.invoke(null, packed), taken) }
                }
            },
        )
    }

    /** Turns the rework off for the process and has the card composed again with SystemUI's own. */
    private fun fail(error: Throwable) {
        if (broken) return
        broken = true
        logger.warn("The large controls failed; the player keeps SystemUI's layout", error)
        Handler(Looper.getMainLooper()).post {
            runCatching { settings().let { compose.write(it, (compose.read(it) as Int) + 1) } }
        }
    }

    /** The only declared composable of MediaKt [name]d, past any mangling suffix, that starts with [first]. */
    private fun composable(name: String, vararg first: Class<*>): Method = media.declaredMethods.filter { method ->
        method.name.substringBefore('-') == name && method.parameterTypes.take(first.size) == first.toList()
    }.let { found -> checkNotNull(found.singleOrNull()) { "${found.size} composables are $name" } }

    private fun function(classLoader: ClassLoader, arity: Int): Method =
        classLoader.hostClass("kotlin.jvm.functions.Function$arity").getMethod("invoke", *Array(arity) { Any::class.java })

    /** The card's animated colour scheme: the colour of its play button and of what is drawn on it. */
    private inner class Colours(classLoader: ClassLoader, schemeType: Class<*>) {
        private val primary = schemeType.getMethod("getPrimary-0d7_KjU")
        private val onPrimary = schemeType.field("\$animatedOnPrimary\$delegate")
        private val value = classLoader.hostClass("androidx.compose.ui.graphics.Color").field("value")

        fun of(scheme: Any?): Pair<Int, Int>? {
            if (scheme == null) return null
            val on = value.getLong(compose.read(onPrimary.get(scheme)!!))
            return (argb(primary.invoke(scheme) as Long) ?: return null) to (argb(on) ?: return null)
        }

        /** A Compose colour in sRGB keeps its ARGB in the upper half; other colour spaces are left alone. */
        private fun argb(colour: Long): Int? = if (colour and 0x3F == 0L) (colour ushr 32).toInt() else null
    }

    private companion object {
        const val REMEDIA = "com.android.systemui.media.remedia.ui"
        const val VIEW_MODEL = "$REMEDIA.viewmodel"
        const val SHARED = "com.android.systemui.common.shared.model"

        /** The key of the Compose group our row is composed in: any constant of our own. */
        const val GROUP = 0x504C5343
    }
}
