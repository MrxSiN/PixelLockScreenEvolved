package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.ContentResolver
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings

/**
 * A whole-number secure setting of this module's, shared by Wallpaper & style
 * and SystemUI: mostly what the picker's options choose ([PickerLockScreenOptions])
 * for SystemUI to read, and what SystemUI reports back for the picker to show.
 * Renaming a key sends every device back to [default].
 */
internal open class SecureIntSetting(val key: String, private val default: Int) {

    fun get(resolver: ContentResolver): Int = Settings.Secure.getInt(resolver, key, default)

    fun put(resolver: ContentResolver, value: Int) {
        Settings.Secure.putInt(resolver, key, value)
    }

    /** Forgets the choice, so [get] answers [default] again and a setting that tells unchosen from chosen sees it unchosen. */
    fun clear(resolver: ContentResolver) {
        Settings.Secure.putString(resolver, key, null)
    }

    /**
     * Calls [onChange] on the main thread now and whenever the setting changes, until the returned
     * handle is closed.
     */
    fun observe(resolver: ContentResolver, onChange: () -> Unit): AutoCloseable =
        SettingObservation(resolver, Settings.Secure.getUriFor(key), descendants = false, onChange = onChange)
}

/** One of [entries] chosen, stored by its position in them, [default] until chosen: reordering them changes the choice. */
internal open class SecureChoice<T : Enum<T>>(key: String, val entries: List<T>, private val default: T) {
    val setting = SecureIntSetting(key, default.ordinal)

    fun get(resolver: ContentResolver): T = entries.getOrNull(setting.get(resolver)) ?: default

    fun put(resolver: ContentResolver, choice: T) = setting.put(resolver, choice.ordinal)

    fun observe(resolver: ContentResolver, onChange: () -> Unit): AutoCloseable = setting.observe(resolver, onChange)
}

/** An on/off secure setting, off until turned on, or on until turned off where [onByDefault]. */
internal open class SecureSwitch(key: String, onByDefault: Boolean = false) : SecureIntSetting(key, if (onByDefault) ON else OFF) {

    fun isOn(resolver: ContentResolver): Boolean = get(resolver) == ON

    fun set(resolver: ContentResolver, on: Boolean) = put(resolver, if (on) ON else OFF)

    /** Calls [onChange] on the main thread with the setting now and whenever it changes. */
    fun watch(resolver: ContentResolver, onChange: (Boolean) -> Unit): AutoCloseable = observe(resolver) { onChange(isOn(resolver)) }

    private companion object {
        const val ON = 1
        const val OFF = 0
    }
}

/**
 * Calls [onChange] on the main thread now and whenever a secure setting whose name starts with one of [prefixes]
 * changes, until the returned handle is closed: one observer for a whole family of settings, where one each would
 * register (and wake) many.
 */
internal fun observeSecureSettings(resolver: ContentResolver, prefixes: Array<String>, onChange: () -> Unit): AutoCloseable =
    SettingObservation(
        resolver, Settings.Secure.CONTENT_URI, descendants = true,
        heard = { uri -> uri?.lastPathSegment.let { name -> name == null || prefixes.any(name::startsWith) } },
        onChange = onChange,
    )

/**
 * Calls [onChange] on the main thread now and whenever a setting under [uri] changes that [heard] lets through, until
 * closed.
 *
 * Code a hot reload replaced would still act on what it hears, beside the code that replaced it, so once replaced
 * ([BeforeEachDraw.retired]) the observation ends itself as it next hears something, unless [ownedByPage]: a page of
 * the picker's, opened from rows the replaced code built and still on screen, owns it and closes it as it closes
 * ([PickerPage.keep]); ended early, the page stopped following its own switches (owner's report: the Always-on
 * display page left its appearance greyed out after the wallpaper was turned on).
 */
internal class SettingObservation(
    private val resolver: ContentResolver,
    uri: Uri,
    descendants: Boolean,
    private val heard: (Uri?) -> Boolean = { true },
    private val onChange: () -> Unit,
) : ContentObserver(Handler(Looper.getMainLooper())), AutoCloseable {

    @Volatile
    var ownedByPage = false

    init {
        resolver.registerContentObserver(uri, descendants, this)
        onChange()
    }

    override fun onChange(selfChange: Boolean, uri: Uri?) {
        if (BeforeEachDraw.retired && !ownedByPage) return close()
        if (heard(uri)) onChange()
    }

    override fun close() = resolver.unregisterContentObserver(this)
}
