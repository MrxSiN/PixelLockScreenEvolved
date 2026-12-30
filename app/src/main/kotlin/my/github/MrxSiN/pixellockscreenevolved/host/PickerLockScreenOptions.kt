package my.github.MrxSiN.pixellockscreenevolved.host

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout

import java.util.Collections
import java.util.WeakHashMap

import my.github.MrxSiN.pixellockscreenevolved.core.Logger
import my.github.MrxSiN.pixellockscreenevolved.diagnostics.Feature
import my.github.MrxSiN.pixellockscreenevolved.diagnostics.FeatureAvailability
import my.github.MrxSiN.pixellockscreenevolved.diagnostics.HostStartupReport
import my.github.MrxSiN.pixellockscreenevolved.diagnostics.SnapshotStore
import my.github.MrxSiN.pixellockscreenevolved.hook.Hooks
import my.github.MrxSiN.pixellockscreenevolved.hook.HostPatch

/**
 * This module's entries at the end of Wallpaper & style's Lock screen list,
 * after Clock, Shortcuts and the rest, ordered from what the lock screen shows
 * round the clock, to the lock icon, to the screen turned off:
 *
 * - Depth effect, with its switch beside it, opening its page
 *   ([PickerDepthEffectPage]) for how it stands and to find the subject again;
 * - At a Glance, saying where it is hidden, opening its page ([PickerAtAGlancePage]);
 * - Carrier name, saying what the lock screen shows as the carrier, asking for another ([PickerCarrierName]);
 * - Visualizer, saying which of its effects are on, opening its page ([PickerLockIconPage]) for the
 *   Music visualizer and Charging effects;
 * - Notification pulse, with its switch beside it, opening its page ([PickerEdgePulsePage]);
 * - Always-on display, saying what it shows, opening its page
 *   ([PickerAlwaysOnDisplayPage]) for the wallpaper and its appearance;
 * - Double tap to turn off screen, a switch over the stock setting
 *   ([DoubleTapToSleep]);
 *
 * and, in a card of its own under them, as it is not something to customize,
 * Compatibility & diagnostics, opening its page ([PickerDiagnosticsPage]).
 *
 * An entry SystemUI cannot take now, its internals changed or its feature
 * held off or stopped, is greyed out and says why in place of its description
 * ([FeatureAvailability]).
 *
 * The picker fills each list in `CustomizationPickerFragment
 * .initCustomizationOptionEntries`, giving the first and last entries rounded
 * outer corners. Each entry is built from the picker's own ([PickerRows]) and
 * joins the list as its last. How much taller that makes the list
 * ([addedHeight]) is left out of how far the page collapses its previews
 * ([PickerPreviewCollapse]).
 */
internal class PickerLockScreenOptions(
    private val hooks: Hooks,
    private val diagnostics: PickerDiagnosticsPage,
    private val logger: Logger,
) : HostPatch {

    private val followedLists = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private val tags = listOf(DEPTH_TAG, GLANCE_TAG, CARRIER_TAG, LOCK_ICON_TAG, EDGE_PULSE_TAG, AOD_TAG, DOUBLE_TAP_TAG, DIAGNOSTICS_TAG)

    override fun install(classLoader: ClassLoader) {
        val fillList = try {
            // Reached through a synthetic accessor before Android 17 QPR1, and
            // as a method of the fragment itself since.
            Class.forName(FRAGMENT, false, classLoader).declaredMethods
                .firstOrNull { it.name == "access\$initCustomizationOptionEntries" || it.name == "initCustomizationOptionEntries" }
                ?: throw NoSuchMethodException("$FRAGMENT.initCustomizationOptionEntries")
        } catch (error: ReflectiveOperationException) {
            logger.warn("Wallpaper & style option list not found; the lock screen options are unavailable", error)
            return
        }

        val colors = runCatching { PickerThemeColors(classLoader) }
            .onFailure { logger.warn("Picker switch colours not found; the lock screen options use the system palette", it) }
            .getOrNull()

        // The fragment is the call's own target where it has one, and its first
        // argument through the synthetic accessor older builds went through; the
        // root and the screen are named by what they are rather than by where
        // they sit, so the same body reads either shape.
        hooks.after(fillList) { target, args ->
            val fragment = target ?: args.firstOrNull() ?: return@after
            val root = args.filterIsInstance<View>().firstOrNull() ?: return@after
            if (args.filterIsInstance<Enum<*>>().firstOrNull()?.name != LOCK_SCREEN) return@after
            val list = root.findViewById<LinearLayout>(PickerRows.resource(root.context, "id", LIST)) ?: return@after
            if (list.findViewWithTag<View>(DEPTH_TAG) != null) return@after
            Entries(list, PickerRows(fragment, colors, logger)).add()
            keepRowsWithList(list)
        }
    }

    /** This module's entries in one Lock screen [list], built with [rows]. */
    private inner class Entries(private val list: LinearLayout, private val rows: PickerRows) {

        private val context = list.context
        private val resolver = context.contentResolver
        private lateinit var depth: PickerRows.Row
        private lateinit var depthSwitch: android.widget.CompoundButton
        private lateinit var aod: PickerRows.Row
        private lateinit var lockIcon: PickerRows.Row
        private lateinit var glance: PickerRows.Row
        private lateinit var carrier: PickerRows.Row
        private lateinit var pulse: PickerRows.Row
        private lateinit var pulseSwitch: android.widget.CompoundButton
        private lateinit var doubleTap: PickerRows.Row
        private lateinit var doubleTapSwitch: android.widget.CompoundButton

        fun add() {
            // Read now, so the pages' previews open on the wallpaper rather than black until it is read.
            PickerAodWallpaper.read(context) {}
            depth = append(DEPTH_TAG, PickerDepthEffectPage.TITLE, PickerDepthEffectPage.DESCRIPTION) ?: return
            depthSwitch = rows.switchAtEnd(depth, DepthEffectSetting.isOn(resolver), opensPage = true) { DepthEffectSetting.set(resolver, it) }
            depth.view.setOnClickListener {
                open { PickerDepthEffectPage(rows).show(context, availability().unavailableReason(Feature.DEPTH_EFFECT), ::refresh) }
            }

            glance = append(GLANCE_TAG, PickerAtAGlancePage.TITLE, "") ?: return
            glance.view.setOnClickListener {
                open { PickerAtAGlancePage(rows).show(context, availability().unavailableReason(Feature.SMARTSPACE_PLACEMENT), ::refresh) }
            }

            carrier = append(CARRIER_TAG, PickerCarrierName.TITLE, "") ?: return
            carrier.view.setOnClickListener { open { PickerCarrierName.edit(context, ::refresh) } }

            lockIcon = append(LOCK_ICON_TAG, PickerLockIconPage.TITLE, "") ?: return
            lockIcon.view.setOnClickListener {
                open { PickerLockIconPage(rows).show(context, availability().unavailableReason(Feature.LOCK_ICON_VISUALIZER), ::refresh) }
            }

            pulse = append(EDGE_PULSE_TAG, PickerEdgePulsePage.TITLE, PickerEdgePulsePage.DESCRIPTION) ?: return
            pulseSwitch = rows.switchAtEnd(pulse, EdgePulseSetting.isOn(resolver), opensPage = true) { EdgePulseSetting.set(resolver, it) }
            pulse.view.setOnClickListener {
                open { PickerEdgePulsePage(rows).show(context, availability().unavailableReason(Feature.EDGE_PULSE), ::refresh) }
            }

            aod = append(AOD_TAG, PickerAlwaysOnDisplayPage.TITLE, "") ?: return
            aod.view.setOnClickListener {
                open { PickerAlwaysOnDisplayPage(rows).show(context, availability().unavailableReason(Feature.AOD_WALLPAPER), ::refresh) }
            }

            // ponytail: shown even where Google's Settings switch exists; both write the same setting.
            doubleTap = append(DOUBLE_TAP_TAG, DoubleTapToSleep.TITLE, DoubleTapToSleep.DESCRIPTION) ?: return
            doubleTapSwitch = rows.switchAtEnd(doubleTap, DoubleTapToSleep.isOn(resolver)) { DoubleTapToSleep.set(resolver, it) }

            val diagnosticsRow = appendApart(DIAGNOSTICS_TAG, DIAGNOSTICS_TITLE, DIAGNOSTICS_DESCRIPTION) ?: return
            diagnosticsRow.view.setOnClickListener { open { diagnostics.show(context, rows, ::refresh) } }
            refresh()
        }

        /** Shows what each entry says and whether it can be used, as the settings and SystemUI stand now. */
        fun refresh() {
            val features = availability()
            features.unavailableReason(Feature.DEPTH_EFFECT).let { reason ->
                rows.describe(depth, reason ?: PickerDepthEffectPage.DESCRIPTION)
                rows.setEnabled(depth, reason == null)
            }
            depthSwitch.isChecked = DepthEffectSetting.isOn(resolver)
            features.unavailableReason(Feature.AOD_WALLPAPER).let { reason ->
                rows.describe(aod, reason ?: PickerAlwaysOnDisplayPage.summary(context))
                rows.setEnabled(aod, reason == null)
            }
            features.unavailableReason(Feature.LOCK_ICON_VISUALIZER).let { reason ->
                rows.describe(lockIcon, reason ?: PickerLockIconPage.summary(resolver))
                rows.setEnabled(lockIcon, reason == null)
            }
            features.unavailableReason(Feature.SMARTSPACE_PLACEMENT).let { reason ->
                rows.describe(glance, reason ?: PickerAtAGlancePage.summary(resolver))
                rows.setEnabled(glance, reason == null)
            }
            features.unavailableReason(Feature.CARRIER_NAME).let { reason ->
                rows.describe(carrier, reason ?: PickerCarrierName.summary(resolver))
                rows.setEnabled(carrier, reason == null)
            }
            features.unavailableReason(Feature.EDGE_PULSE).let { reason ->
                rows.describe(pulse, reason ?: PickerEdgePulsePage.DESCRIPTION)
                rows.setEnabled(pulse, reason == null)
            }
            pulseSwitch.isChecked = EdgePulseSetting.isOn(resolver)
            features.unavailableReason(Feature.DOUBLE_TAP_TO_SLEEP).let { reason ->
                rows.describe(doubleTap, reason ?: DoubleTapToSleep.DESCRIPTION)
                rows.setEnabled(doubleTap, reason == null)
            }
            doubleTapSwitch.isChecked = DoubleTapToSleep.isOn(resolver)
        }

        private fun availability() = FeatureAvailability.current(SnapshotStore(resolver), HostStartupReport.bootedAt())

        private fun open(page: () -> Unit) {
            runCatching(page).onFailure { logger.warn("A lock screen option page could not be shown", it) }
        }

        /** Adds one of the picker's entries as the list's last; the one that was last now sits in the middle. */
        private fun append(tag: String, title: String, description: String): PickerRows.Row? {
            val row = rows.row(list, title, description, tag) ?: return null
            list.getChildAt(list.childCount - 1)?.let { neighbour ->
                rows.setEntryBackground(
                    neighbour,
                    if (list.childCount == 1) "customization_option_entry_top_background" else "customization_option_entry_background",
                )
            }
            rows.setEntryBackground(row.view, "customization_option_entry_bottom_background")
            list.addView(row.view)
            return row
        }

        /** Adds an entry as a card of its own under the list, apart from the entries above it. */
        private fun appendApart(tag: String, title: String, description: String): PickerRows.Row? {
            val row = rows.row(list, title, description, tag) ?: return null
            rows.setEntryBackground(row.view, "customization_option_entry_singleton_background")
            list.addView(row.view, (row.view.layoutParams as? LinearLayout.LayoutParams ?: LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            )).apply { topMargin += PickerRows.dp(context, APART_DP) })
            return row
        }
    }

    /**
     * Takes this module's rows out of [list]'s height while the picker hides the list, and puts them back as
     * it shows it. The Lock screen and Home screen lists share one scroll view, and the picker hides the one
     * not in view as invisible rather than gone, so it still counts toward how far the page scrolls; with the
     * added rows, the Home screen page scrolled on past its last row.
     */
    private fun keepRowsWithList(list: LinearLayout) {
        if (!followedLists.add(list)) return
        BeforeEachDraw.follow(list) {
            val rows = if (list.visibility == View.VISIBLE) View.VISIBLE else View.GONE
            tags.mapNotNull { list.findViewWithTag<View>(it) }
                .filter { it.visibility != rows }
                .forEach { it.visibility = rows }
        }
    }

    /** How much taller this module's rows make the Lock screen list in [page], in pixels; 0 while that list is hidden. */
    fun addedHeight(page: View): Int {
        val list = page.findViewById<LinearLayout>(PickerRows.resource(page.context, "id", LIST))
            ?.takeIf { it.visibility == View.VISIBLE } ?: return 0
        return tags
            .mapNotNull { list.findViewWithTag<View>(it) }
            .filter { it.visibility != View.GONE }
            .sumOf { row ->
                val margins = row.layoutParams as? ViewGroup.MarginLayoutParams
                row.height + (margins?.topMargin ?: 0) + (margins?.bottomMargin ?: 0)
            }
    }

    private companion object {
        const val FRAGMENT = "com.android.wallpaper.picker.customization.ui.CustomizationPickerFragment"
        const val LOCK_SCREEN = "LOCK_SCREEN"
        const val LIST = "lock_customization_option_container"
        const val DEPTH_TAG = "pixel_lock_screen_evolved_depth_effect"
        const val AOD_TAG = "pixel_lock_screen_evolved_always_on_display"
        const val LOCK_ICON_TAG = "pixel_lock_screen_evolved_lock_icon"
        const val GLANCE_TAG = "pixel_lock_screen_evolved_at_a_glance"
        const val CARRIER_TAG = "pixel_lock_screen_evolved_carrier_name"
        const val EDGE_PULSE_TAG = "pixel_lock_screen_evolved_edge_pulse"
        const val DOUBLE_TAP_TAG = "pixel_lock_screen_evolved_double_tap_to_sleep"
        const val DIAGNOSTICS_TAG = "pixel_lock_screen_evolved_diagnostics"
        const val DIAGNOSTICS_TITLE = PickerDiagnosticsPage.TITLE

        /** The gap above an entry in a card of its own, as the picker spaces its own groups. */
        const val APART_DP = 16f
        const val DIAGNOSTICS_DESCRIPTION = "Feature compatibility, hooks and Safe Mode"
    }
}
