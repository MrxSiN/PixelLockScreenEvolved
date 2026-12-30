package my.github.MrxSiN.pixellockscreenevolved

import android.content.Context

import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.HotReloadedParam
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam

import my.github.MrxSiN.pixellockscreenevolved.clock.clockStyles
import my.github.MrxSiN.pixellockscreenevolved.core.AndroidLogger
import my.github.MrxSiN.pixellockscreenevolved.core.DexLocator
import my.github.MrxSiN.pixellockscreenevolved.core.Logger
import my.github.MrxSiN.pixellockscreenevolved.diagnostics.ContractAnalyzer
import my.github.MrxSiN.pixellockscreenevolved.diagnostics.Feature
import my.github.MrxSiN.pixellockscreenevolved.diagnostics.FeatureFaults
import my.github.MrxSiN.pixellockscreenevolved.diagnostics.FeatureGate
import my.github.MrxSiN.pixellockscreenevolved.diagnostics.Host
import my.github.MrxSiN.pixellockscreenevolved.diagnostics.HostContracts
import my.github.MrxSiN.pixellockscreenevolved.diagnostics.HostDescriptorCapture
import my.github.MrxSiN.pixellockscreenevolved.diagnostics.HostStartupReport
import my.github.MrxSiN.pixellockscreenevolved.diagnostics.HostSymbols
import my.github.MrxSiN.pixellockscreenevolved.diagnostics.ReflectedHostTypes
import my.github.MrxSiN.pixellockscreenevolved.hook.Hooks
import my.github.MrxSiN.pixellockscreenevolved.hook.HostPatch
import my.github.MrxSiN.pixellockscreenevolved.hook.XposedHooks
import my.github.MrxSiN.pixellockscreenevolved.hook.forFeature
import my.github.MrxSiN.pixellockscreenevolved.host.BeforeEachDraw
import my.github.MrxSiN.pixellockscreenevolved.host.ClockRegistryInjector
import my.github.MrxSiN.pixellockscreenevolved.host.KeyguardAodWallpaper
import my.github.MrxSiN.pixellockscreenevolved.host.KeyguardClockLayout
import my.github.MrxSiN.pixellockscreenevolved.host.KeyguardStockClockDepth
import my.github.MrxSiN.pixellockscreenevolved.host.KeyguardSmallClockBand
import my.github.MrxSiN.pixellockscreenevolved.host.KeyguardClockSizeMotion
import my.github.MrxSiN.pixellockscreenevolved.host.KeyguardDepthEffect
import my.github.MrxSiN.pixellockscreenevolved.host.KeyguardDoubleTapToSleep
import my.github.MrxSiN.pixellockscreenevolved.host.KeyguardAodPreview
import my.github.MrxSiN.pixellockscreenevolved.host.KeyguardPreviewWallpapers
import my.github.MrxSiN.pixellockscreenevolved.host.KeyguardSmartspacePlacement
import my.github.MrxSiN.pixellockscreenevolved.host.LockIconVisualizer
import my.github.MrxSiN.pixellockscreenevolved.host.LockScreenCarrierName
import my.github.MrxSiN.pixellockscreenevolved.host.EdgePulse
import my.github.MrxSiN.pixellockscreenevolved.host.LockScreenLargePlayer
import my.github.MrxSiN.pixellockscreenevolved.host.NowPlayingArt
import my.github.MrxSiN.pixellockscreenevolved.host.HomeWallpaperDepth
import my.github.MrxSiN.pixellockscreenevolved.host.LockWallpaperFeed
import my.github.MrxSiN.pixellockscreenevolved.host.ParallaxWallpaper
import my.github.MrxSiN.pixellockscreenevolved.clock.ios.IosClockFont
import my.github.MrxSiN.pixellockscreenevolved.host.PickerClockPatches
import my.github.MrxSiN.pixellockscreenevolved.host.SafeModeNotice
import my.github.MrxSiN.pixellockscreenevolved.safemode.CrashGuard
import my.github.MrxSiN.pixellockscreenevolved.safemode.SafeModeStore

/**
 * Module entry point.
 *
 * Its job is to hand each scoped process the patches it can take. Both need
 * the clock styles: SystemUI draws the lock screen clock and its preview, and
 * Wallpaper & style keeps its own registry to list the clocks on offer.
 * SystemUI also places its smartspace around the clock, moves the clock
 * smoothly between its sizes and stands it where its position says, and the
 * picker gets the width presets, the size and position controls and the
 * compatibility page.
 *
 * Before any patch installs, the host is checked twice: whether it has been
 * crash looping, which holds this module's features off ([CrashGuard]), and
 * whether the members each feature needs are there ([HostContracts]). A feature
 * either leaves out is not installed ([FeatureGate]), and what was found is
 * written down once the host is up ([HostStartupReport]). Each feature hooks
 * through hooks of its own ([forFeature]), so one that keeps failing at run
 * time, or fails to install, is stopped alone ([FeatureFaults]) while the rest
 * carry on.
 *
 * The module can be hot reloaded: Vector swaps its code in a running host,
 * without restarting it, when a new build is installed (`autoHotReload` in
 * module.prop). The replaced code hands over each host it had loaded
 * ([onHotReloading]); the new code installs its patches there again under the
 * same hook ids, takes off the hooks it no longer makes, and has the clock
 * registry build its clock again from the new code ([onHotReloaded]). Crash
 * watching is left to the handler the first load installed.
 */
class PixelLockScreenEvolvedModule : XposedModule() {

    /**
     * One host this load of the module has patched, and what a hot reload needs
     * to patch it again: its application and clock registry once they exist.
     * SystemUI reports itself ready again whenever it builds a package context
     * for its own APK, and that second class loader holds none of the clock
     * classes, so each host is loaded once.
     */
    private class LoadedHost(val host: Host, val classLoader: ClassLoader, val dataDir: String, val apk: String) {
        @Volatile var application: Context? = null
        @Volatile var registry: Any? = null

        /** SystemUI's lock screen photo feed, whose wallpaper engine a hot reload hands on ([LockWallpaperFeed.replay]). */
        @Volatile var wallpaperFeed: LockWallpaperFeed? = null

        /** The wallpaper engine the replaced code last saw draw, handed on by a hot reload. */
        @Volatile var wallpaperEngine: Any? = null

        /** What moves the lock screen's and the home screen's photo layers, stopped by a hot reload ([ParallaxWallpaper.retire]). */
        val parallaxes = CopyOnWriteArrayList<ParallaxWallpaper>()

        /** The feed of a home screen photo of its own, and the engine the replaced code saw draw it. */
        @Volatile var homeWallpaperFeed: LockWallpaperFeed? = null
        @Volatile var homeWallpaperEngine: Any? = null

        /** The lock screen's chosen carrier name, taken off its views by a hot reload ([LockScreenCarrierName.retire]). */
        var carrierName: LockScreenCarrierName? = null
    }

    private val loadedHosts = mutableMapOf<Host, LoadedHost>()
    private val hookIds = mutableSetOf<String>()

    @Volatile private var processName = ""

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        processName = param.processName
        IosClockFont.apk = moduleApplicationInfo.sourceDir
        IosClockFont.modulePackage = moduleApplicationInfo.packageName
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (!param.isFirstPackage) return
        // Helper processes such as SystemUI's :screenshot share the package but
        // not the lock screen; the freezer kills them over registered callbacks.
        if (processName.isNotEmpty() && processName != param.packageName) return
        val host = Host.of(param.packageName) ?: return
        if (host in loadedHosts) return

        val loaded = LoadedHost(host, param.classLoader, param.applicationInfo.deviceProtectedDataDir, param.applicationInfo.sourceDir)
        loadedHosts[host] = loaded
        load(loaded, reloaded = false)
    }

    /** Hands each loaded host to the code replacing this one. */
    override fun onHotReloading(param: HotReloadingParam): Boolean {
        // Only platform types cross over: the new code's classes are not this code's.
        val hosts = ArrayList(loadedHosts.values.map { loaded ->
            hashMapOf<String, Any?>(
                KEY_HOST to loaded.host.packageName,
                KEY_CLASS_LOADER to loaded.classLoader,
                KEY_DATA_DIR to loaded.dataDir,
                KEY_APK to loaded.apk,
                KEY_APPLICATION to loaded.application,
                KEY_REGISTRY to loaded.registry,
                KEY_WALLPAPER_ENGINE to loaded.wallpaperFeed?.currentEngine,
                KEY_HOME_WALLPAPER_ENGINE to loaded.homeWallpaperFeed?.currentEngine,
            )
        })
        param.setSavedInstanceState(hosts)
        BeforeEachDraw.retire()
        loadedHosts.values.forEach { loaded -> loaded.parallaxes.forEach(ParallaxWallpaper::retire) }
        loadedHosts.values.forEach { it.carrierName?.retire() }
        AndroidLogger.info("Hot reloading in ${hosts.map { it[KEY_HOST] }}")
        return true
    }

    override fun onHotReloaded(param: HotReloadedParam) {
        IosClockFont.apk = moduleApplicationInfo.sourceDir
        IosClockFont.modulePackage = moduleApplicationInfo.packageName
        (param.savedInstanceState as? List<*>).orEmpty().filterIsInstance<Map<*, *>>().forEach { saved ->
            val host = Host.of(saved[KEY_HOST] as? String ?: return@forEach) ?: return@forEach
            val loaded = LoadedHost(host, saved[KEY_CLASS_LOADER] as? ClassLoader ?: return@forEach, saved[KEY_DATA_DIR] as String, (saved[KEY_APK] as? String).orEmpty().ifEmpty { (saved[KEY_APPLICATION] as? Context)?.applicationInfo?.sourceDir.orEmpty() }).apply {
                application = saved[KEY_APPLICATION] as? Context
                registry = saved[KEY_REGISTRY]
                wallpaperEngine = saved[KEY_WALLPAPER_ENGINE]
                homeWallpaperEngine = saved[KEY_HOME_WALLPAPER_ENGINE]
            }
            loadedHosts[host] = loaded
            runCatching { load(loaded, reloaded = true) }.onFailure { AndroidLogger.warn("Hot reload failed in ${host.packageName}", it) }
        }
        val stale = param.oldHookHandles.filter { it.id !in hookIds }
        stale.forEach { it.unhook() }
        AndroidLogger.info("Hot reloaded; ${hookIds.size} hooks replaced, ${stale.size} taken off")
    }

    private fun load(loaded: LoadedHost, reloaded: Boolean) {
        val host = loaded.host
        val logger = AndroidLogger
        logger.info("${if (reloaded) "Reloading" else "Loading"} in ${host.packageName}")
        val started = System.nanoTime()

        val safeMode = SafeModeStore(File(loaded.dataDir, SAFE_MODE_FILE))
        if (!reloaded) {
            CrashGuard(safeMode, logger).apply {
                watch()
                recover(Feature.of(host))
            }
        }
        val loadClass = { name: String -> runCatching { Class.forName(name, false, loaded.classLoader) }.getOrNull() }
        val types = ReflectedHostTypes(loadClass)
        // Names this build changed are searched for before any feature looks them up.
        val missing = HostContracts.locators.filterKeys { !ContractAnalyzer(types).has(it) && it.owner in HostContracts.classesNamed(host) }
        HostSymbols.current = DexLocator(loaded.apk, moduleApplicationInfo.nativeLibraryDir, File(loaded.dataDir, DexLocator.CACHE_FILE), logger).locate(missing)
        val report = ContractAnalyzer(types, HostSymbols.current::relocate).analyze(HostContracts.forRuntime(host, types))
        val checked = System.nanoTime()
        val faults = FeatureFaults(logger)
        val gate = FeatureGate(report, safeMode.disabled(), logger, faults)
        val hooks = XposedHooks(this, logger, hookIds)
        val hooksFor = { feature: Feature -> hooks.forFeature(feature, faults) }

        val notice = SafeModeNotice(moduleApplicationInfo.packageName, logger)
        val startup = HostStartupReport(
            hooks, host, report, safeMode, faults, HostStartupReport.Framework(apiVersion, frameworkName, frameworkVersion), logger,
            onSnapshot = { context, snapshot ->
                loaded.application = context.applicationContext ?: context
                if (host == Host.SYSTEMUI) notice.show(context, snapshot)
            },
            application = loaded.application,
        )
        // One patch failing to install never keeps the next from installing.
        val capture = HostDescriptorCapture(host, ReflectedHostTypes(loadClass), File(loaded.dataDir, HostDescriptorCapture.FILE), logger)
        (listOf(startup, capture) + patchesFor(loaded, hooks, hooksFor, gate, faults, logger)).forEach { patch ->
            val patchStarted = System.nanoTime()
            runCatching { patch.install(loaded.classLoader) }.onFailure { logger.warn("A patch failed to install in ${host.packageName}", it) }
            val took = (System.nanoTime() - patchStarted) / NANOS_PER_MS
            if (took >= SLOW_PATCH_MS) logger.info("${patch.javaClass.simpleName} took $took ms to install")
        }
        val now = System.nanoTime()
        logger.info("Loaded in ${host.packageName}: host checked in ${(checked - started) / NANOS_PER_MS} ms, patches installed in ${(now - checked) / NANOS_PER_MS} ms")
        // A hot reload brings in a feed no wallpaper draw reaches until the photo changes; it is handed the photo now.
        if (reloaded) loaded.wallpaperEngine?.let { engine -> loaded.wallpaperFeed?.replay(engine) }
        if (reloaded) loaded.homeWallpaperEngine?.let { engine -> loaded.homeWallpaperFeed?.replay(engine) }
    }

    private fun patchesFor(
        loaded: LoadedHost,
        hooks: Hooks,
        hooksFor: (Feature) -> Hooks,
        gate: FeatureGate,
        faults: FeatureFaults,
        logger: Logger,
    ): List<HostPatch> {
        val host = loaded.host
        val reloadedRegistry = loaded.registry
        val onRegistry = { registry: Any -> loaded.registry = registry }
        val styles = clockStyles()
        return when (host) {
            Host.SYSTEMUI -> {
                val depth = gate.allows(Feature.DEPTH_EFFECT)
                val aod = gate.allows(Feature.AOD_WALLPAPER)
                val previewWallpapers = KeyguardPreviewWallpapers(hooksFor(Feature.DEPTH_EFFECT), logger)
                val wallpaperFeed = LockWallpaperFeed(hooks, logger)
                loaded.wallpaperFeed = wallpaperFeed
                val aodWallpaper = KeyguardAodWallpaper(hooksFor(Feature.AOD_WALLPAPER), wallpaperFeed, logger)
                // The subject follows the reveal scrim the always-on wallpaper reads, where that patch is on.
                val scrimReveal = { aodWallpaper.reveal.takeIf { aod } }
                val depthEffect = KeyguardDepthEffect(wallpaperFeed, moduleApplicationInfo.packageName, previewWallpapers, scrimReveal, logger)
                if (aod) wallpaperFeed.addListener(aodWallpaper)
                if (depth) {
                    wallpaperFeed.addListener(depthEffect)
                    depthEffect.addSubjectListener(aodWallpaper::onSubject)
                    val parallax = ParallaxWallpaper(wallpaperFeed, logger).also(loaded.parallaxes::add)
                    wallpaperFeed.addListener(parallax)
                    depthEffect.addSceneListener(parallax::onScene)
                    // A home screen photo of its own gets layers of its own, handed its engine's draws by the lock screen's feed.
                    val homeFeed = LockWallpaperFeed(hooks, logger, forHome = true)
                    wallpaperFeed.homeFeed = homeFeed
                    loaded.homeWallpaperFeed = homeFeed
                    val homeDepth = HomeWallpaperDepth(homeFeed, moduleApplicationInfo.packageName, logger)
                    homeFeed.addListener(homeDepth)
                    val homeParallax = ParallaxWallpaper(homeFeed, logger, forHome = true).also(loaded.parallaxes::add)
                    homeFeed.addListener(homeParallax)
                    homeDepth.addSceneListener(homeParallax::onScene)
                }
                val sizeMotion = KeyguardClockSizeMotion(hooksFor(Feature.CLOCK_SIZE_MOTION), logger)
                val position = gate.allows(Feature.CLOCK_POSITION)
                val clockLayout = KeyguardClockLayout(wallpaperFeed)
                if (position && depth) depthEffect.addSubjectListener(clockLayout::onSubject)
                val carrierName = LockScreenCarrierName(hooksFor(Feature.CARRIER_NAME), logger) { faults.record(Feature.CARRIER_NAME, it) }
                loaded.carrierName = carrierName
                listOfNotNull(
                    gate.gate(
                        Feature.CLOCK_STYLES,
                        ClockRegistryInjector(
                            hooksFor(Feature.CLOCK_STYLES), styles, logger,
                            onRegistry = onRegistry,
                            reloadedRegistry = reloadedRegistry,
                            onClockCreated = { clock ->
                                if (depth) depthEffect.track(clock)
                                if (aod) aodWallpaper.track(clock)
                                if (gate.allows(Feature.CLOCK_SIZE_MOTION)) sizeMotion.track(clock)
                                if (position) clockLayout.track(clock)
                            },
                        ),
                    ),
                    gate.gate(Feature.SMARTSPACE_PLACEMENT, KeyguardSmartspacePlacement(hooksFor(Feature.SMARTSPACE_PLACEMENT), styles, logger)),
                    gate.gate(Feature.SMARTSPACE_PLACEMENT, KeyguardSmallClockBand(hooksFor(Feature.SMARTSPACE_PLACEMENT), logger)),
                    gate.gate(Feature.CLOCK_SIZE_MOTION, sizeMotion),
                    previewWallpapers.takeIf { depth },
                    KeyguardStockClockDepth(hooksFor(Feature.DEPTH_EFFECT), styles, depthEffect, logger).takeIf { depth },
                    wallpaperFeed.takeIf { depth || aod },
                    aodWallpaper.takeIf { aod }?.let { gate.gate(Feature.AOD_WALLPAPER, it) },
                    gate.gate(Feature.AOD_WALLPAPER, KeyguardAodPreview(hooksFor(Feature.AOD_WALLPAPER), logger)),
                    gate.gate(Feature.DOUBLE_TAP_TO_SLEEP, KeyguardDoubleTapToSleep(hooksFor(Feature.DOUBLE_TAP_TO_SLEEP), logger)),
                    gate.gate(
                        Feature.LOCK_ICON_VISUALIZER,
                        LockIconVisualizer(hooksFor(Feature.LOCK_ICON_VISUALIZER), { faults.record(Feature.LOCK_ICON_VISUALIZER, it) }, logger),
                    ),
                    gate.gate(Feature.NOW_PLAYING_ART, NowPlayingArt({ faults.record(Feature.NOW_PLAYING_ART, it) }, logger)),
                    gate.gate(Feature.LARGE_MEDIA_PLAYER, LockScreenLargePlayer(hooksFor(Feature.LARGE_MEDIA_PLAYER), logger)),
                    gate.gate(Feature.EDGE_PULSE, EdgePulse(hooksFor(Feature.EDGE_PULSE), logger) { faults.record(Feature.EDGE_PULSE, it) }),
                    gate.gate(Feature.CARRIER_NAME, carrierName),
                )
            }
            Host.PICKER -> listOf(PickerClockPatches(hooks, hooksFor, styles, gate, moduleApplicationInfo, logger, onRegistry, reloadedRegistry))
        }
    }

    private companion object {
        /** Safe Mode's record, in each host's own device-protected storage. */
        const val SAFE_MODE_FILE = "pixel_lock_screen_evolved_safe_mode"

        const val NANOS_PER_MS = 1_000_000L

        /** A patch slower than this to install is named in the log, to keep start-up cost in sight. */
        const val SLOW_PATCH_MS = 8L

        /** Keys of what a host hands over through a hot reload. */
        const val KEY_HOST = "host"
        const val KEY_CLASS_LOADER = "classLoader"
        const val KEY_DATA_DIR = "dataDir"
        const val KEY_APK = "apk"
        const val KEY_APPLICATION = "application"
        const val KEY_REGISTRY = "registry"
        const val KEY_WALLPAPER_ENGINE = "wallpaperEngine"
        const val KEY_HOME_WALLPAPER_ENGINE = "homeWallpaperEngine"
    }
}
