package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.Context

import java.io.File
import java.util.Collections
import java.util.WeakHashMap

import my.github.MrxSiN.pixellockscreenevolved.clock.ClockType
import my.github.MrxSiN.pixellockscreenevolved.clock.TypedClockFace
import my.github.MrxSiN.pixellockscreenevolved.clock.ios.IosClockFont
import my.github.MrxSiN.pixellockscreenevolved.core.AndroidLogger
import my.github.MrxSiN.pixellockscreenevolved.font.ClockFontContract

/**
 * Sets every face that takes a [ClockType] in the one chosen ([ClockTypeSettings]), in SystemUI and in Wallpaper &
 * style's previews alike, as the settings change; and, as another font is imported or the imported one removed,
 * copies it from the module's app ([ClockFontContract]) into this host's own files first, where
 * [IosClockFont] loads it, also before the phone is first unlocked.
 */
internal object ClockTypeLook {

    private val faces = Collections.synchronizedMap(WeakHashMap<TypedClockFace, Boolean>())
    private var watching = false

    @Volatile
    private var type = ClockType()

    /** Sets [face] in the chosen type now and as it changes, while it lives. */
    fun follow(context: Context, face: TypedClockFace) {
        faces[face] = true
        if (watching) return face.setType(type)
        watching = true
        val resolver = context.contentResolver
        observeSecureSettings(resolver, arrayOf(ClockTypeSettings.PREFIX)) {
            val next = ClockTypeSettings.read(resolver).copy(edgeInset = LockScreenInsets.sideInset(context))
            if (next.font != type.font || !watched) adopt(context, ClockTypeSettings.FONT.get(resolver))
            watched = true
            type = next
            synchronized(faces) { faces.keys.toList() }.forEach { it.setType(next) }
        }
    }

    private var watched = false

    /**
     * Makes this host's own font the imported one stamped [stamp]: copied where it is not the one kept, deleted where
     * it was removed (0); nothing where none was ever imported ([ClockTypeSettings.UNCHOSEN]).
     */
    private fun adopt(context: Context, stamp: Int) {
        val own = IosClockFont.ownFile(context)
        val kept = File(own.path + STAMP_SUFFIX)
        val keptStamp = kept.takeIf { it.isFile }?.readText()?.toIntOrNull()
        when {
            stamp == ClockTypeSettings.UNCHOSEN || stamp == keptStamp -> return
            stamp == 0 -> if (keptStamp != null) {
                own.delete()
                kept.delete()
            }
            else -> runCatching {
                val module = requireNotNull(IosClockFont.modulePackage) { "Module package unknown" }
                val partial = File(own.path + ".part")
                // ponytail: copied on the main thread, as the setting is heard; a font is a few hundred kB, a file away.
                context.contentResolver.openInputStream(ClockFontContract.uri(module)).use { input ->
                    partial.outputStream().use { requireNotNull(input).copyTo(it) }
                }
                check(partial.renameTo(own)) { "Could not keep $own" }
                kept.writeText(stamp.toString())
            }.onFailure { return AndroidLogger.warn("Could not copy the imported clock font", it) }
        }
        IosClockFont.reload()
    }

    private const val STAMP_SUFFIX = ".stamp"
}
