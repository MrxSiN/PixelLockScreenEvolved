package my.github.MrxSiN.pixellockscreenevolved.host

import java.util.Collections
import java.util.WeakHashMap

/**
 * What Wallpaper & style's process knows about this module's clocks while a
 * person edits one.
 *
 * The picker has no place of its own for a clock size or position, so the
 * controls the module adds keep their choices here until Apply, show them on
 * every preview clock the picker has built, and hand them to the setting Apply
 * writes.
 */
internal class PickerClockState(private val api: ClockPluginApi) {

    /** The picker's clock registry, once it exists. */
    @Volatile
    var registry: Any? = null

    /** The size step moved to since the picker opened, or null if the slider was not touched. */
    @Volatile
    var chosenSizeStep: Float? = null
        private set

    /** Whether adaptive size was turned on or off since the picker opened, or null if it was not touched. */
    @Volatile
    var chosenSizeAdaptive: Boolean? = null
        private set

    /** The position chosen since the picker opened, or null if it was not touched. */
    @Volatile
    var chosenPosition: ClockPosition? = null
        private set

    private val choiceListeners = mutableListOf<() -> Unit>()

    private val previews = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<ClockControllerAdapter, Boolean>()))

    fun track(preview: ClockControllerAdapter) {
        previews.add(preview)
    }

    /** Calls [listener] whenever a size or a position is chosen from now on. */
    fun onAxesChosen(listener: () -> Unit) {
        choiceListeners.add(listener)
    }

    /** Records [step], shows it on every preview clock, and tells whoever listens. */
    fun chooseSizeStep(step: Float) {
        chosenSizeStep = step
        synchronized(previews) { previews.toList() }.forEach { it.previewSizeStep(step) }
        choiceListeners.forEach { it() }
    }

    /** Records whether adaptive size is [on], shows it on every preview clock, and tells whoever listens. */
    fun chooseSizeAdaptive(on: Boolean) {
        chosenSizeAdaptive = on
        synchronized(previews) { previews.toList() }.forEach { it.previewSizeAdaptive(on) }
        choiceListeners.forEach { it() }
    }

    /** Whether adaptive size is on as shown now: as chosen since the picker opened, or as stored. */
    fun shownSizeAdaptive(): Boolean = chosenSizeAdaptive ?: storedSizeAdaptive()

    /** Whether the setting in effect turns adaptive size on. */
    fun storedSizeAdaptive(): Boolean = ClockAxes.isSizeAdaptive(storedAxis(ClockAxes.SIZE_ADAPTIVE_KEY))

    /** Records [position], shows it on every preview clock, and tells whoever listens. */
    fun choosePosition(position: ClockPosition) {
        chosenPosition = position
        synchronized(previews) { previews.toList() }.forEach { it.previewPosition(position) }
        choiceListeners.forEach { it() }
    }

    /** Whether the size step moved to differs from the one the setting in effect stores. */
    fun isSizeStepEdited(): Boolean {
        val chosen = chosenSizeStep ?: return false
        return chosen != (storedAxis(ClockAxes.SIZE_KEY) ?: 0f)
    }

    /** Whether the position chosen differs from the one the setting in effect stores. */
    fun isPositionEdited(): Boolean {
        val chosen = chosenPosition ?: return false
        return chosen != storedPosition()
    }

    /** Whether adaptive size, as chosen, differs from what the setting in effect stores. */
    fun isSizeAdaptiveEdited(): Boolean = chosenSizeAdaptive?.let { it != storedSizeAdaptive() } ?: false

    /** Whether the size, adaptive size or the position chosen differs from what the setting in effect stores. */
    fun isAxisEdited(): Boolean = isSizeStepEdited() || isSizeAdaptiveEdited() || isPositionEdited()

    /** The axes chosen since the picker opened, for a preset to carry to the preview and to Apply. */
    fun chosenAxes(): Map<String, Float> = buildMap {
        chosenSizeStep?.let { put(ClockAxes.SIZE_KEY, it) }
        chosenSizeAdaptive?.let { put(ClockAxes.SIZE_ADAPTIVE_KEY, if (it) 1f else 0f) }
        chosenPosition?.let {
            put(ClockAxes.POSITION_KEY, it.modeValue)
            put(ClockAxes.POSITION_SHARE_KEY, it.share)
        }
    }

    /** The position the setting in effect stores. */
    fun storedPosition(): ClockPosition =
        ClockPosition.of(storedAxis(ClockAxes.POSITION_KEY), storedAxis(ClockAxes.POSITION_SHARE_KEY))

    /** The position shown now: the one chosen since the picker opened, or the stored one. */
    fun shownPosition(): ClockPosition = chosenPosition ?: storedPosition()

    /**
     * Which of this module's own tabs of the clock sheet is open ([PickerSheetTabs]), or null while the picker's
     * own are; [onTabChanged] hears each change.
     */
    @Volatile
    var openTab: ClockSheetTab? = null
        set(value) {
            if (field == value) return
            field = value
            tabListeners.forEach { it(value) }
        }

    /** Whether the Position tab is open, so the preview's clock can be dragged. */
    val isEditingPosition: Boolean get() = openTab == ClockSheetTab.POSITION

    private val tabListeners = mutableListOf<(ClockSheetTab?) -> Unit>()

    /** Calls [listener] whenever one of this module's tabs opens or closes from now on. */
    fun onTabChanged(listener: (ClockSheetTab?) -> Unit) {
        tabListeners.add(listener)
    }

    /** Forgets a size or position chosen earlier, as a newly opened picker should. */
    fun reset() {
        chosenSizeStep = null
        chosenSizeAdaptive = null
        chosenPosition = null
        openTab = null
    }

    /** The value the setting in effect stores for [key], or null when it stores none. */
    fun storedAxis(key: String): Float? = registry?.let(api::registrySettings)?.let { api.axis(it, key) }

    /** The id of the clock the setting in effect chooses. */
    fun storedClockId(): String? = registry?.let(api::registrySettings)?.let(api::clockId)
}

/** This module's own tabs of the clock sheet, after the picker's Style, Color and Size, each riding on Size's slot. */
internal enum class ClockSheetTab(val title: String) {
    /** Where the clock stands: adaptive or dragged, and on the always-on display where its style chooses ([PickerPositionRows]). */
    POSITION("Position"),

    /** Its font and type, over what the other tabs set ([PickerClockTypeRows]). */
    CUSTOM("Custom"),
}
