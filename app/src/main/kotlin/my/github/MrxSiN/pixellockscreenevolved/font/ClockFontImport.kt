package my.github.MrxSiN.pixellockscreenevolved.font

import android.app.Activity
import android.content.Intent
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast

import java.io.File

/**
 * Lets the owner choose a font file for the clock, opened from Wallpaper & style's Clock font page: the system's
 * own file picker, then the file checked to be a font that draws the time and kept ([ClockFontProvider.Store]).
 * No screen of its own; it closes as the file is chosen, and the page reads the font back from the provider.
 */
class ClockFontImport : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        val open = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            // Few file managers label fonts alike, so any file is offered and the font checked once chosen.
            .setType("*/*")
            .putExtra(Intent.EXTRA_MIME_TYPES, FONT_TYPES)
        runCatching { startActivityForResult(open, CHOOSE) }.onFailure { finish() }
    }

    @Deprecated("The platform's own result callback; this activity has no other")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = data?.data
        if (requestCode != CHOOSE || resultCode != RESULT_OK || uri == null) return finish()
        val name = nameOf(uri)
        val store = ClockFontProvider.Store(this)
        val copy = File(filesDir, "clock_font.part")
        val kept = runCatching {
            contentResolver.openInputStream(uri).use { input -> copy.outputStream().use { requireNotNull(input).copyTo(it) } }
            check(drawsTime(copy)) { "Not a font with figures" }
            store.keep(copy, name)
        }.onFailure { copy.delete() }.isSuccess
        Toast.makeText(this, if (kept) "Clock set in $name" else "$name is not a font the clock can use", Toast.LENGTH_SHORT).show()
        // Answering the caller lets it see this app and read the font it has just been given.
        val font = Intent().setData(ClockFontContract.uri(packageName)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (kept) setResult(RESULT_OK, font) else setResult(RESULT_CANCELED)
        finish()
    }

    private fun nameOf(uri: Uri): String = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()?.substringBeforeLast('.') ?: "your font"

    private companion object {
        const val CHOOSE = 1
        const val MAX_BYTES = 32L shl 20
        val FONT_TYPES = arrayOf(
            "font/ttf", "font/otf", "font/sfnt", "font/collection",
            "application/x-font-ttf", "application/x-font-otf", "application/font-sfnt", "application/vnd.ms-opentype",
            "application/octet-stream",
        )

        /** Whether [file] is a font the framework loads and that draws the digits and the colon itself. */
        fun drawsTime(file: File): Boolean {
            if (file.length() !in 1..MAX_BYTES) return false
            val typeface = runCatching { Typeface.Builder(file).build() }.getOrNull() ?: return false
            if (typeface == Typeface.DEFAULT) return false
            val paint = Paint().apply { this.typeface = typeface }
            return "0123456789:".all { paint.hasGlyph(it.toString()) }
        }
    }
}
