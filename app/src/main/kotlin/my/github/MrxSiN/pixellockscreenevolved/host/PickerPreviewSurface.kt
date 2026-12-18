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
 * (`PreviewUtils.renderPreview`); where [dozing], marked as the always-on display's, so SystemUI draws it dozing
 * ([KeyguardAodPreview]). It is transparent where nothing is drawn, so the wallpaper drawn under it shows through.
 * [onFailed] hears when SystemUI gives no preview. [reload] asks for it afresh, for a setting SystemUI reads only as
 * it builds a preview.
 */
@SuppressLint("ViewConstructor")
internal class PickerPreviewSurface(
    context: Context,
    private val dozing: Boolean,
    /** Whether it shows the depth effect as the lock screen does, the Depth effect pages' ([KeyguardAodPreview.DEPTH_KEY]). */
    private val depth: Boolean,
    private val onFailed: () -> Unit,
) :
    SurfaceView(context), SurfaceHolder.Callback {

    private val main = Handler(Looper.getMainLooper())

    /** What SystemUI hands back to end the preview it draws now, or null while it draws none. */
    private var cleanUp: Message? = null

    /**
     * Whether SystemUI shows the small clock rather than the person's clock size, as the lock screen does while
     * media plays; sent as Wallpaper & style sends its clock size (`KeyguardPreviewConstants`).
     */
    var smallClock = false
        set(value) {
            if (field == value) return
            field = value
            sendClockSize()
        }

    init {
        setZOrderOnTop(true)
        holder.setFormat(PixelFormat.TRANSPARENT)
        holder.addCallback(this)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun surfaceCreated(holder: SurfaceHolder) = request()

    /** Ends the preview SystemUI draws now and asks for a new one, which then replaces it. */
    fun reload() {
        if (!holder.surface.isValid) return
        end(cleanUp)
        cleanUp = null
        request()
    }

    private fun request() {
        val request = Bundle().apply {
            putBinder(HOST_TOKEN, hostToken)
            putInt(DISPLAY_ID, display?.displayId ?: 0)
            putInt(WIDTH, width)
            putInt(HEIGHT, height)
            putBoolean(KeyguardAodPreview.REQUEST_KEY, dozing)
            putBoolean(KeyguardAodPreview.DEPTH_KEY, depth)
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
        // SystemUI answers a moment after the page opens: its first preview fades in rather than popping over the wallpaper.
        if (cleanUp == null && isShown) {
            alpha = 0f
            animate().alpha(1f).setDuration(FADE_IN_MS).start()
        }
        // Two asks answered in turn: the older preview ends as the newer replaces it.
        end(cleanUp)
        cleanUp = callback
        if (smallClock) sendClockSize()
    }

    private fun sendClockSize() {
        val to = cleanUp?.replyTo ?: return
        val message = Message.obtain(null, MESSAGE_CLOCK_SIZE).apply {
            data = Bundle().apply { putString(CLOCK_SIZE, if (smallClock) CLOCK_SIZE_SMALL else CLOCK_SIZE_DYNAMIC) }
        }
        runCatching { to.send(message) }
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
        const val FADE_IN_MS = 200L
        const val MESSAGE_CLOCK_SIZE = 1119
        const val CLOCK_SIZE = "clock_size"
        const val CLOCK_SIZE_SMALL = "clock_size_small"
        const val CLOCK_SIZE_DYNAMIC = "clock_size_dynamic"
    }
}
