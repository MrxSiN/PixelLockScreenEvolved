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
internal open class SecureIntSetting(private val key: String, private val default: Int) {

    fun get(resolver: ContentResolver): Int = Settings.Secure.getInt(resolver, key, default)

    fun put(resolver: ContentResolver, value: Int) {
        Settings.Secure.putInt(resolver, key, value)
    }

    /**
     * Calls [onChange] on the main thread now and whenever the setting changes, until the returned
     * handle is closed.
     */
    fun observe(resolver: ContentResolver, onChange: () -> Unit): AutoCloseable {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                // Code a hot reload replaced would still act on what it hears, beside the code that replaced it.
                if (BeforeEachDraw.retired) resolver.unregisterContentObserver(this) else onChange()
            }
        }
        resolver.registerContentObserver(Settings.Secure.getUriFor(key), false, observer)
        onChange()
        return AutoCloseable { resolver.unregisterContentObserver(observer) }
    }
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
internal fun observeSecureSettings(resolver: ContentResolver, prefixes: Array<String>, onChange: () -> Unit): AutoCloseable {
    val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            // Code a hot reload replaced would still act on what it hears, beside the code that replaced it.
            if (BeforeEachDraw.retired) return resolver.unregisterContentObserver(this)
            val name = uri?.lastPathSegment
            if (name == null || prefixes.any(name::startsWith)) onChange()
        }
    }
    resolver.registerContentObserver(Settings.Secure.CONTENT_URI, true, observer)
    onChange()
    return AutoCloseable { resolver.unregisterContentObserver(observer) }
}
