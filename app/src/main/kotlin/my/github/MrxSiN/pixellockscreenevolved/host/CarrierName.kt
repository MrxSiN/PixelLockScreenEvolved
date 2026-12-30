package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.ContentResolver
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.method.TransformationMethod
import android.view.View
import android.view.ViewGroup
import android.widget.TextView

import java.util.Collections
import java.util.WeakHashMap

import my.github.MrxSiN.pixellockscreenevolved.core.Logger
import my.github.MrxSiN.pixellockscreenevolved.diagnostics.Host
import my.github.MrxSiN.pixellockscreenevolved.hook.HostPatch
import my.github.MrxSiN.pixellockscreenevolved.hook.Hooks

/** The longest carrier name kept, in UTF-16 units: more than the lock screen's status bar has room to show. */
internal const val MAX_CARRIER_NAME_LENGTH = 50

/**
 * [raw] as a carrier name to show: one trimmed line without control characters, no longer than
 * [MAX_CARRIER_NAME_LENGTH]; null, the carrier's own, where nothing is left.
 */
internal fun carrierName(raw: String?): String? {
    val line = raw.orEmpty()
        .map { if (it.isWhitespace()) ' ' else it }
        .filterNot(Char::isISOControl)
        .joinToString("")
        .trim()
        .take(MAX_CARRIER_NAME_LENGTH)
    // The cut may have split an emoji's surrogate pair.
    return (if (line.lastOrNull()?.isHighSurrogate() == true) line.dropLast(1) else line).trimEnd().ifEmpty { null }
}

/** The name the lock screen shows in the carrier's place, chosen in Wallpaper & style; unset until then. */
internal object CarrierNameSetting {

    private const val KEY = "pixel_lock_screen_evolved_carrier_name"

    /** Checked on the way out too: anything with the permission can write the setting. */
    fun get(resolver: ContentResolver): String? = carrierName(Settings.Secure.getString(resolver, KEY))

    fun put(resolver: ContentResolver, name: String?) {
        Settings.Secure.putString(resolver, KEY, carrierName(name))
    }

    fun observe(resolver: ContentResolver, onChange: () -> Unit): AutoCloseable =
        SettingObservation(resolver, Settings.Secure.getUriFor(KEY), descendants = false, onChange = onChange)
}

/**
 * Shows the chosen name ([CarrierNameSetting]) on the lock screen's status bar in place of SystemUI's carrier text.
 *
 * Only what the view draws, and reads to TalkBack, is changed, through its transformation method: its text stays
 * whatever SystemUI last set, so clearing the name brings that back at once, and nothing has to follow SystemUI's
 * updates. The one hook, `CarrierTextController.onViewAttached`, hands over each such view as it is attached; one
 * already attached at a hot reload is found in the shade's window.
 */
internal class LockScreenCarrierName(
    private val hooks: Hooks,
    private val logger: Logger,
    private val onFault: (Throwable) -> Unit,
) : HostPatch {

    private val main = Handler(Looper.getMainLooper())

    /** The carrier text views seen, and what follows the setting for them. Main thread, as everything here. */
    private val views = Collections.newSetFromMap(WeakHashMap<TextView, Boolean>())
    private var observation: AutoCloseable? = null
    private var name: String? = null
    private var viewId = 0

    override fun install(classLoader: ClassLoader) {
        val attached = classLoader.hostClass(CONTROLLER).getDeclaredMethod("onViewAttached")
        val view = classLoader.hostClass(VIEW_CONTROLLER).field("mView")
        hooks.after(attached) { controller, _ -> adopt(view.get(controller) as View) }
        main.post { runCatching { WindowRoots.notificationShade()?.let(::adoptUnder) }.onFailure(onFault) }
        logger.info("Carrier name ready")
    }

    /** Puts every view back to SystemUI's text, for the code replacing this one to start from ([BeforeEachDraw.retire]). */
    fun retire() {
        main.post {
            observation?.close()
            name = null
            views.forEach(::render)
            views.clear()
        }
    }

    private fun adoptUnder(view: View) {
        adopt(view)
        if (view is ViewGroup) for (index in 0 until view.childCount) adoptUnder(view.getChildAt(index))
    }

    /** Takes [view] on, if it is the lock screen's carrier text and not the shade's or another. */
    private fun adopt(view: View) {
        if (BeforeEachDraw.retired || view !is TextView) return
        if (viewId == 0) viewId = view.resources.getIdentifier(VIEW_ID, "id", Host.SYSTEMUI.packageName)
        if (viewId == 0 || view.id != viewId) return
        views += view
        if (observation == null) {
            val resolver = view.context.contentResolver
            observation = CarrierNameSetting.observe(resolver) {
                runCatching {
                    name = CarrierNameSetting.get(resolver)
                    views.forEach(::render)
                }.onFailure(onFault)
            }
        }
        render(view)
    }

    private fun render(view: TextView) {
        val current = view.transformationMethod
        val own = current as? Named
        val stock = if (own != null) own.stock else current
        val wanted = name
        if (own?.name == wanted) return
        view.transformationMethod = if (wanted == null) stock else Named(wanted, stock)
    }

    /** Draws [name] whatever the text is, styled as [stock], the view's own transformation, would style it. */
    private class Named(val name: String, val stock: TransformationMethod?) : TransformationMethod {
        override fun getTransformation(source: CharSequence?, view: View?): CharSequence = stock?.getTransformation(name, view) ?: name

        override fun onFocusChanged(view: View?, sourceText: CharSequence?, focused: Boolean, direction: Int, previouslyFocusedRect: Rect?) = Unit
    }

    private companion object {
        const val CONTROLLER = "com.android.keyguard.CarrierTextController"
        const val VIEW_CONTROLLER = "com.android.systemui.util.ViewController"
        const val VIEW_ID = "keyguard_carrier_text"
    }
}
