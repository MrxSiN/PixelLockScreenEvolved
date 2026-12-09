package my.github.MrxSiN.pixellockscreenevolved.font

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor

import java.io.File
import java.util.zip.CRC32

import my.github.MrxSiN.pixellockscreenevolved.diagnostics.Host

/**
 * Serves the imported clock font ([ClockFontContract]) to SystemUI and Wallpaper & style, which copy it into their
 * own files ([my.github.MrxSiN.pixellockscreenevolved.clock.ios.IosClockFont]). Exported, so it answers only those
 * two packages, as the framework vouches for the caller's package; it only ever reads the one file.
 */
class ClockFontProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor {
        checkCaller()
        val cursor = MatrixCursor(arrayOf(ClockFontContract.NAME, ClockFontContract.STAMP))
        val store = Store(requireNotNull(context))
        if (store.font.isFile) cursor.addRow(arrayOf(store.name, store.stamp))
        return cursor
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        checkCaller()
        require(mode == "r") { "The clock font is read-only" }
        return ParcelFileDescriptor.open(Store(requireNotNull(context)).font, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        checkCaller()
        if (method == ClockFontContract.CLEAR) Store(requireNotNull(context)).clear()
        return null
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException()
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?): Int = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?): Int =
        throw UnsupportedOperationException()

    private fun checkCaller() {
        val caller = callingPackage
        if (Host.entries.none { it.packageName == caller }) throw SecurityException("The clock font is not served to $caller")
    }

    /** The imported font in the module's files, its name beside it and a stamp of its bytes. */
    internal class Store(context: Context) {
        val font = File(context.filesDir, FONT)
        private val about = File(context.filesDir, ABOUT)

        val name: String get() = about.takeIf { it.isFile }?.readLines()?.getOrNull(1) ?: font.name
        val stamp: Int get() = about.takeIf { it.isFile }?.readLines()?.firstOrNull()?.toIntOrNull() ?: 0

        /** Keeps [file], a font already checked, as the imported one, named [name]. */
        fun keep(file: File, name: String) {
            val crc = CRC32().apply { update(file.readBytes()) }
            // Never 0, which stands for no font.
            val stamp = (crc.value and Int.MAX_VALUE.toLong()).toInt().coerceAtLeast(1)
            check(file.renameTo(font)) { "Could not keep the font" }
            about.writeText("$stamp\n$name")
        }

        fun clear() {
            font.delete()
            about.delete()
        }

        private companion object {
            const val FONT = "clock_font"
            const val ABOUT = "clock_font.about"
        }
    }
}
