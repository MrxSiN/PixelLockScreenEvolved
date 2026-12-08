package my.github.MrxSiN.pixellockscreenevolved.host

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.SurfaceControlViewHost
import android.view.SurfaceHolder
import android.view.SurfaceView

/**
 * SystemUI's own lock screen preview, the one Wallpaper & style shows, asked for as Wallpaper & style asks
 * (`PreviewUtils.renderPreview`) and marked as the always-on display's, so SystemUI draws it dozing
 * ([KeyguardAodPreview]). It is transparent where nothing is drawn, so the wallpaper drawn under it shows through.
 * [onFailed] hears when SystemUI gives no preview.
 */
@SuppressLint("ViewConstructor")
internal class PickerAodPreviewSurface(context: Context, private val onFailed: () -> Unit) : SurfaceView(context), SurfaceHolder.Callback {

    private val main = Handler(Looper.getMainLooper())

    /** What SystemUI hands back to end the preview it draws now, or null while it draws none. */
    private var cleanUp: Message? = null

    init {
        setZOrderOnTop(true)
        holder.setFormat(PixelFormat.TRANSPARENT)
        holder.addCallback(this)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        val request = Bundle().apply {
            putBinder(HOST_TOKEN, hostToken)
            putInt(DISPLAY_ID, display?.displayId ?: 0)
            putInt(WIDTH, width)
            putInt(HEIGHT, height)
            putBoolean(KeyguardAodPreview.REQUEST_KEY, true)
        }
        val resolver = context.contentResolver
        Thread {
            val result = runCatching { resolver.call(PREVIEW_URI, METHOD, PREVIEW, request) }.getOrNull()
            main.post { show(result) }
        }.apply { isDaemon = true }.start()
    }

    private fun show(result: Bundle?) {
        val surface = result?.getParcelable(SURFACE_PACKAGE, SurfaceControlViewHost.SurfacePackage::class.java)
        val callback = result?.getParcelable(CALLBACK, Message::class.java)
        if (surface == null) return onFailed()
        if (!holder.surface.isValid) {
            // Gone before SystemUI answered: end the preview it started for nothing.
            end(callback)
            surface.release()
            return
        }
        setChildSurfacePackage(surface)
        cleanUp = callback
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        end(cleanUp)
        cleanUp = null
    }

    /** Sends SystemUI its own message back, which ends that preview (`PreviewUtils.cleanUp`). */
    private fun end(message: Message?) {
        runCatching { message?.replyTo?.send(message) }
    }

    private companion object {
        val PREVIEW_URI: Uri = Uri.parse("content://com.android.systemui.customization/preview")
        const val METHOD = "get_preview"
        const val PREVIEW = "preview"
        const val HOST_TOKEN = "host_token"
        const val DISPLAY_ID = "display_id"
        const val WIDTH = "width"
        const val HEIGHT = "height"
        const val SURFACE_PACKAGE = "surface_package"
        const val CALLBACK = "callback"
    }
}
