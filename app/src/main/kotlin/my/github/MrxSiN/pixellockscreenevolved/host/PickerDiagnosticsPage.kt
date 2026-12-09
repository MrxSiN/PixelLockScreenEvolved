package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import android.widget.LinearLayout
import android.widget.TextView

import my.github.MrxSiN.pixellockscreenevolved.diagnostics.ContractOutcome
import my.github.MrxSiN.pixellockscreenevolved.diagnostics.ContractResult
import my.github.MrxSiN.pixellockscreenevolved.diagnostics.Feature
import my.github.MrxSiN.pixellockscreenevolved.diagnostics.FeatureAvailability
import my.github.MrxSiN.pixellockscreenevolved.diagnostics.FeatureStatus
import my.github.MrxSiN.pixellockscreenevolved.diagnostics.Host
import my.github.MrxSiN.pixellockscreenevolved.diagnostics.HostSnapshot
import my.github.MrxSiN.pixellockscreenevolved.diagnostics.HostStartupReport
import my.github.MrxSiN.pixellockscreenevolved.diagnostics.SafeModeAnswer
import my.github.MrxSiN.pixellockscreenevolved.diagnostics.SnapshotStore
import my.github.MrxSiN.pixellockscreenevolved.diagnostics.VerifiedBuilds

/**
 * The Compatibility & diagnostics page, opened from Wallpaper & style's Lock
 * screen list as its other pages are ([PickerPage]): what is running, which
 * features each host can take, and what of each host every feature found, in
 * the picker's own rows, each with its value at the end; then the report to
 * copy, and Safe Mode's held features to restore.
 *
 * It reads what each host wrote as it last started ([HostSnapshot]), so after a
 * monthly update it says what that update changed rather than what the module
 * was written against; and it reads them again as a host writes anew, as after
 * features are restored.
 */
internal class PickerDiagnosticsPage(private val moduleInfo: ApplicationInfo) {

    fun show(context: Context, rows: PickerRows, onClosed: () -> Unit) {
        val page = PickerPage(context, rows, TITLE, onClosed)
        page.keep(observeSecureSettings(context.contentResolver, arrayOf(SNAPSHOTS)) {
            page.content.removeAllViews()
            Sections(context, rows, page.content).fill()
        })
        page.show()
    }

    private inner class Sections(private val context: Context, private val rows: PickerRows, private val content: LinearLayout) {

        private val store = SnapshotStore(context.contentResolver)
        private val availability = FeatureAvailability.current(store, HostStartupReport.bootedAt())
        private val dark = context.resources.configuration.isNightModeActive
        private var group: LinearLayout? = null

        fun fill() {
            heading("Pixel Lock Screen Evolved")
            value("Module", "Active", Tone.POSITIVE)
            value("Version", moduleVersion(context))

            heading("System")
            value("Android", androidVersion())
            val verified = VerifiedBuilds.isVerified(Build.ID)
            value(
                "Build", Build.ID, if (verified) Tone.NEUTRAL else Tone.WARNING,
                if (verified) "" else "Untested build: each feature is checked on its own and turned off if it fails",
            )
            for (host in Host.entries) {
                val snapshot = availability.snapshots[host]
                if (snapshot == null) value(host.title, "Not loaded", Tone.ERROR) else value(host.title, snapshot.hostVersion)
            }
            availability.snapshots.values.firstOrNull()?.let {
                value("libxposed API", it.xposedApiVersion.toString())
                value("Framework", "${it.frameworkName} ${it.frameworkVersion}")
            }

            // A feature that can work here reads OK, however its host provides it: this page says whether each
            // feature works on this phone, not whether it is switched on.
            heading("Feature compatibility")
            for (feature in Feature.entries) {
                val (text, tone) = when (availability.status(feature)) {
                    FeatureStatus.AVAILABLE, FeatureStatus.HOST_MANAGED -> "${ContractResult.PASS} OK" to Tone.POSITIVE
                    FeatureStatus.INCOMPATIBLE -> "${ContractResult.FAIL} Not supported" to Tone.ERROR
                    FeatureStatus.HELD_BY_SAFE_MODE -> "${ContractResult.WARN} Safe Mode" to Tone.WARNING
                    FeatureStatus.FAULTED -> "${ContractResult.WARN} Stopped" to Tone.WARNING
                }
                value(feature.title, text, tone, availability.summary(feature))
            }

            val snapshots = availability.snapshots.values
            heading("Host compatibility")
            val missingRequired = snapshots.sumOf { it.report.missingRequired }
            val fallbacks = snapshots.sumOf { it.report.fallbacks }
            val unavailable = Feature.entries.count { availability.status(it) == FeatureStatus.INCOMPATIBLE }
            value(
                "Required APIs",
                "${snapshots.sumOf { it.report.requiredResolved }} / ${snapshots.sumOf { it.report.requiredTotal }}",
                if (missingRequired == 0) Tone.POSITIVE else Tone.WARNING,
            )
            value(
                "Located at run time", snapshots.sumOf { it.report.located }.toString(), Tone.NEUTRAL,
                "Names this build renumbered or renamed, found by what they do",
            )
            value("Fallback signatures", fallbacks.toString(), if (fallbacks == 0) Tone.NEUTRAL else Tone.WARNING)
            value("Optional APIs missing", snapshots.sumOf { it.report.optionalMissing }.toString())
            value("Features not supported", unavailable.toString(), if (unavailable == 0) Tone.NEUTRAL else Tone.ERROR)

            heading("Report")
            action("Copy report", "Versions, features and every API probe, for a bug report") {
                copy(report())
                rows.describe(it, "Copied")
            }
            val held = snapshots.filter { it.held.isNotEmpty() }
            if (held.isNotEmpty()) {
                action("Restore features", "Turn back on what Safe Mode holds off") { row ->
                    held.forEach { store.request(it.host, SafeModeAnswer.RESTORE) }
                    rows.describe(row, "Restoring…")
                    rows.setEnabled(row, false)
                }
            }

            for (snapshot in snapshots) probes(snapshot)
            close()
        }

        /** One row per compatibility probe of [snapshot]'s host, the ones that need attention first. */
        private fun probes(snapshot: HostSnapshot) {
            heading("API probes: ${snapshot.host.title} ${snapshot.hostVersion}")
            snapshot.report.results
                .sortedBy { it.outcome == ContractOutcome.RESOLVED }
                .forEach { result ->
                    val tone = when {
                        result.outcome == ContractOutcome.RESOLVED -> Tone.POSITIVE
                        result.outcome == ContractOutcome.FALLBACK || !result.contract.isRequired -> Tone.WARNING
                        else -> Tone.ERROR
                    }
                    value(result.contract.signature.describe(), result.mark, tone, result.explanation.joinToString("\n"))
                }
        }

        /** Starts a titled group; the rows after it go into it. */
        private fun heading(title: String) {
            close()
            content.addView(rows.sectionTitle(context, title))
            group = rows.group(context).also(content::addView)
        }

        private fun close() {
            group?.let(rows::shape)
            group = null
        }

        private fun value(title: String, value: String, tone: Tone = Tone.NEUTRAL, summary: String = "") {
            val group = group ?: return
            val row = rows.row(group, title, summary) ?: return
            group.addView(row.view)
            colour(rows.valueAtEnd(row, value), tone)
        }

        private fun action(title: String, summary: String, onTap: (PickerRows.Row) -> Unit) {
            val group = group ?: return
            val row = rows.row(group, title, summary) ?: return
            group.addView(row.view)
            row.view.setOnClickListener { if (row.view.isEnabled) onTap(row) }
        }

        /** The picker's colours for [tone], following its theme; the system palette until they are read. */
        private fun colour(text: TextView, tone: Tone) {
            when (tone) {
                Tone.NEUTRAL -> {
                    text.setTextColor(system(android.R.color.system_neutral2_700, android.R.color.system_neutral2_200))
                    rows.paint(text, "colorOnSurfaceVariant", text::setTextColor)
                }
                Tone.POSITIVE -> {
                    text.setTextColor(system(android.R.color.system_accent1_600, android.R.color.system_accent1_200))
                    rows.paint(text, "colorPrimary", text::setTextColor)
                }
                Tone.WARNING -> text.setTextColor(if (dark) WARNING_DARK else WARNING_LIGHT)
                Tone.ERROR -> {
                    text.setTextColor(if (dark) ERROR_DARK else ERROR_LIGHT)
                    rows.paint(text, "colorError", text::setTextColor)
                }
            }
        }

        private fun system(light: Int, dark: Int): Int = context.getColor(if (this.dark) dark else light)

        private fun report(): String = buildString {
            appendLine("Pixel Lock Screen Evolved ${moduleVersion(context)}")
            appendLine("Android ${androidVersion()}, build ${Build.ID}")
            availability.snapshots.values.firstOrNull()?.let {
                appendLine("libxposed API ${it.xposedApiVersion}, ${it.frameworkName} ${it.frameworkVersion}")
            }
            for (host in Host.entries) {
                appendLine()
                appendLine(availability.snapshots[host]?.format() ?: "${host.title}: not loaded")
            }
        }.trimEnd()

        private fun copy(text: String) {
            val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
            clipboard.setPrimaryClip(ClipData.newPlainText("Pixel Lock Screen Evolved compatibility report", text))
        }
    }

    private fun moduleVersion(context: Context): String = runCatching {
        context.packageManager.getPackageArchiveInfo(moduleInfo.sourceDir, 0)?.versionName
    }.getOrNull() ?: "?"

    /** "17 QPR1": the release, and the quarterly platform release when it is one. */
    private fun androidVersion(): String {
        val quarterly = Build.VERSION.SDK_INT_FULL % SDK_FULL_BASE
        val release = Build.VERSION.RELEASE_OR_PREVIEW_DISPLAY
        return if (quarterly > 0) "$release QPR$quarterly" else release
    }

    private enum class Tone { NEUTRAL, POSITIVE, WARNING, ERROR }

    companion object {
        const val TITLE = "Compatibility & diagnostics"

        /** What every host writes as it starts ([SnapshotStore]): the page reads them again when one changes. */
        private const val SNAPSHOTS = "pixel_lock_screen_evolved_snapshot_"

        /** `Build.VERSION.SDK_INT_FULL` is the major version times this, plus the minor. */
        private const val SDK_FULL_BASE = 100_000

        /** Material 3's error colour, light and dark, until the picker's own is read. */
        private const val ERROR_LIGHT = 0xFFB3261E.toInt()
        private const val ERROR_DARK = 0xFFF2B8B5.toInt()

        /** An amber that reads as a warning beside them. */
        private const val WARNING_LIGHT = 0xFF8C5000.toInt()
        private const val WARNING_DARK = 0xFFFFB95C.toInt()
    }
}
