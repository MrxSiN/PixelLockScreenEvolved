package my.github.MrxSiN.pixellockscreenevolved.host

import android.app.WallpaperColors
import android.content.Context
import android.os.Bundle
import android.os.Handler

import java.lang.reflect.Method

/**
 * How SystemUI draws the lock screen previews Wallpaper & style asks for,
 * reached through its class loader. HOOK_NOTES.md records the shapes.
 *
 * Each preview has a renderer, which colours the preview's clock for the
 * wallpaper the picker shows behind it; the picker names that wallpaper only
 * by its colours, in the preview's request.
 */
internal class KeyguardPreviewApi(classLoader: ClassLoader) {

    private val rendererType = load("com.android.systemui.keyguard.ui.preview.KeyguardPreviewRenderer", classLoader)

    /**
     * Colours a preview's clock for its wallpaper. It is called on the renderer
     * itself, and its first argument is the clock's plugin `ClockController`.
     * Android 17 QPR1 made it a suspending method of the renderer, where before
     * it was reached through a synthetic accessor that took the renderer first.
     */
    val clockAppearanceUpdated: Method = rendererType.declaredMethods.firstOrNull { it.name == UPDATE_CLOCK_APPEARANCE }
        ?: throw NoSuchMethodException("KeyguardPreviewRenderer.$UPDATE_CLOCK_APPEARANCE")

    private val rendererContext = rendererType.field("context")
    private val rendererViewModel = rendererType.field("previewViewModel")
    private val viewModelInteractor = load("$KEYGUARD.ui.viewmodel.KeyguardPreviewViewModel", classLoader).field("interactor")
    private val interactorRepository = load("$KEYGUARD.domain.interactor.KeyguardPreviewInteractor", classLoader).field("repository")
    private val repositoryType = load("$KEYGUARD.data.repository.KeyguardPreviewRepository", classLoader)
    private val repositoryColors = repositoryType.field("wallpaperColors")
    private val repositoryRequest = repositoryType.field("request")
    private val rendererHandler = rendererType.field("mainHandler")
    private val rendererHost = rendererType.field("host")

    /** The context a renderer draws its preview in. */
    fun context(renderer: Any): Context = rendererContext.get(renderer) as Context

    /** The colours of the wallpaper the picker shows behind a renderer's preview, or null if it named none. */
    fun wallpaperColors(renderer: Any): WallpaperColors? = repositoryColors.get(repository(renderer)) as WallpaperColors?

    /** The request the picker sent for a renderer's preview. */
    fun request(renderer: Any): Bundle? = repositoryRequest.get(repository(renderer)) as Bundle?

    /** The main thread's handler a renderer draws its preview on. */
    fun handler(renderer: Any): Handler = rendererHandler.get(renderer) as Handler

    /** The view a renderer's preview is drawn from, once it has one. */
    fun hostView(renderer: Any): android.view.View? = (rendererHost.get(renderer) as android.view.SurfaceControlViewHost?)?.view

    private fun repository(renderer: Any): Any? =
        interactorRepository.get(viewModelInteractor.get(rendererViewModel.get(renderer)))

    private companion object {
        const val KEYGUARD = "com.android.systemui.keyguard"
        const val UPDATE_CLOCK_APPEARANCE = "updateClockAppearance"

        fun load(name: String, classLoader: ClassLoader): Class<*> = classLoader.hostClass(name)
    }
}
