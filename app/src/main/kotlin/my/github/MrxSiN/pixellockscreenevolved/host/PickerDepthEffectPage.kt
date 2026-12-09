package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.Context
import android.view.View

/**
 * Wallpaper & style's Depth effect page, under a pinned preview of the lock screen drawn by SystemUI with the subject
 * in front of the clock as on the lock screen ([ScreenPreview], [KeyguardAodPreview.DEPTH_KEY]), so each choice
 * shows as it is made: the effect's switch, then its options in sections:
 *
 * - **Subject**: where the effect stands with the current lock screen photo as SystemUI reports it
 *   ([DepthStatus]), a way to have the photo's subject found again ([DepthReprocessRequest]) where the cut-out
 *   came out wrong or none was found, and to correct it by hand or pick which subjects stand in front
 *   ([DepthEditRequest]);
 * - **Clock layer**, **Foreground**, **Subjects** and **Readability**: the depth the clock stands at among the
 *   photo's layers ([DepthClockPlane]), what stands in front of it ([DepthLayers]), which subjects
 *   ([DepthSubjects]) and how the clock and the subject share the screen ([DepthOcclusion]);
 * - **Motion**: a row opening the tilt's own page ([PickerDepthMotionPage]), which previews it;
 *
 * and a row putting every option back to its default. SystemUI follows each change at once.
 */
internal class PickerDepthEffectPage(private val rows: PickerRows) {

    /** Opens the page; [unavailable] says why SystemUI cannot take the effect now, or is null when it can. */
    fun show(context: Context, unavailable: String?, onClosed: () -> Unit) {
        val resolver = context.contentResolver
        val page = PickerPage(context, rows, TITLE, onClosed)
        page.pinPreview(ScreenPreview(context, dozing = false, depth = true).apply { contentDescription = PREVIEW_DESCRIPTION })

        val main = rows.group(context)
        val switchRow = rows.row(main, TITLE, unavailable ?: DESCRIPTION) ?: return
        main.addView(switchRow.view)
        rows.shape(main)
        page.content.addView(main)

        val status = rows.group(context)
        val state = rows.row(status, "", null) ?: return
        val action = rows.row(status, "", null) ?: return
        val edit = rows.row(status, EDIT_TITLE, EDIT_DESCRIPTION) ?: return
        status.addView(state.view)
        status.addView(action.view)
        status.addView(edit.view)
        edit.view.setOnClickListener {
            if (edit.view.isEnabled) DepthEditRequest.ask(resolver)
        }
        val subject = page.section(STATUS_TITLE, status)
        action.view.setOnClickListener {
            if (!action.view.isEnabled) return@setOnClickListener
            // A subject already found, and any edits to it, are thrown away by a reprocess: asked first.
            if (DepthStatus.get(resolver) != DepthStatus.READY) return@setOnClickListener DepthReprocessRequest.ask(resolver)
            android.app.AlertDialog.Builder(context)
                .setTitle(REPROCESS_TITLE)
                .setMessage(REPROCESS_MESSAGE)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(REPROCESS_CONFIRM) { _, _ -> DepthReprocessRequest.ask(resolver) }
                .show()
        }

        val plane = page.choices(PLANE_TITLE, DepthClockPlane.entries, { it.title }, { it.description }) {
            DepthClockPlane.put(resolver, it)
        }
        val layers = page.choices(LAYERS_TITLE, DepthLayers.entries, { it.title }, { it.description }) {
            DepthLayers.put(resolver, it)
        }
        val subjects = page.choices(SUBJECTS_TITLE, DepthSubjects.entries, { it.title }, { it.description }) {
            DepthSubjects.put(resolver, it)
        }
        val occlusion = page.choices(OCCLUSION_TITLE, DepthOcclusion.entries, { it.title }, { it.description }) {
            DepthOcclusion.put(resolver, it)
        }

        val motionGroup = rows.group(context)
        val motionRow = rows.row(motionGroup, PickerDepthMotionPage.TITLE, "") ?: return
        motionGroup.addView(motionRow.view)
        rows.shape(motionGroup)
        motionRow.view.setOnClickListener { PickerDepthMotionPage(rows).show(page) }
        val motion = page.section(MOTION_SECTION, motionGroup)

        page.resetRow(TITLE, listOf(
            DepthClockPlane.setting, DepthLayers.setting, DepthSubjects.setting, DepthOcclusion.setting,
            DepthMotionSetting, DepthParallaxWallpaper, DepthMotionIntensity.setting,
        ))

        fun render(on: Boolean, found: DepthStatus) {
            val text = StatusText.of(found)
            state.title.text = text.headline
            rows.describe(state, text.detail)
            action.title.text = text.action.orEmpty()
            rows.describe(action, text.actionDetail)
            action.view.visibility = if (text.action == null) View.GONE else View.VISIBLE
            rows.setEnabled(action, found != DepthStatus.FINDING)
            edit.view.visibility = if (found == DepthStatus.READY) View.VISIBLE else View.GONE
            rows.shape(status)
            val usable = on && unavailable == null
            val shown = if (usable) View.VISIBLE else View.GONE
            subject.shown = usable
            motion.shown = usable
            val chosenPlane = DepthClockPlane.get(resolver)
            plane.render(chosenPlane, shown)
            layers.render(DepthLayers.get(resolver), shown)
            occlusion.render(DepthOcclusion.get(resolver), shown)
            subjects.render(DepthSubjects.get(resolver), shown)
            rows.describe(motionRow, PickerDepthMotionPage.summary(resolver))
        }

        val toggle = rows.switchAtEnd(switchRow, DepthEffectSetting.isOn(resolver)) { DepthEffectSetting.set(resolver, it) }
        rows.setEnabled(switchRow, unavailable == null)
        val follow = {
            val on = DepthEffectSetting.isOn(resolver)
            if (toggle.isChecked != on) toggle.isChecked = on
            render(on, DepthStatus.get(resolver))
        }
        page.keep(DepthEffectSetting.observe(resolver, follow))
        page.keep(DepthStatus.watch(resolver) { follow() })
        listOf(
            DepthOcclusion.setting, DepthSubjects.setting, DepthLayers.setting, DepthClockPlane.setting,
            DepthMotionSetting, DepthParallaxWallpaper, DepthMotionIntensity.setting,
        ).forEach { page.keep(it.observe(resolver, follow)) }
        page.show()
    }

    /** What the page says for one [DepthStatus], and the action it offers, if any. */
    private class StatusText(val headline: String, val detail: String, val action: String? = null, val actionDetail: String? = null) {
        companion object {
            fun of(status: DepthStatus): StatusText = when (status) {
                DepthStatus.NONE -> StatusText(
                    "No photo wallpaper",
                    "Set a photo as your lock screen wallpaper",
                )
                DepthStatus.FINDING -> StatusText(
                    "Detecting subject…",
                    "This can take up to 30 seconds",
                    DETECT_AGAIN,
                    "Available when detection finishes",
                )
                DepthStatus.READY -> StatusText(
                    "Subject found",
                    "Shown in front of the clock on your lock screen",
                    DETECT_AGAIN,
                    "Use a more thorough pass if the outline looks wrong",
                )
                DepthStatus.NO_SUBJECT -> StatusText(
                    "No subject found",
                    "Nothing in this wallpaper could be separated",
                    "Try again",
                    "Use a more thorough pass",
                )
            }
        }
    }

    companion object {
        const val TITLE = "Depth effect"
        const val DESCRIPTION = "Place the wallpaper subject in front of the clock"
        private const val PREVIEW_DESCRIPTION = "Depth effect preview"
        private const val STATUS_TITLE = "Subject"
        private const val PLANE_TITLE = "Clock layer"
        private const val LAYERS_TITLE = "Foreground"
        private const val SUBJECTS_TITLE = "Subjects"
        private const val OCCLUSION_TITLE = "Readability"
        private const val MOTION_SECTION = "Motion"
        private const val EDIT_TITLE = "Edit subject"
        private const val EDIT_DESCRIPTION = "Add to or remove from the subject, or choose which subjects to keep"
        private const val DETECT_AGAIN = "Detect again"
        private const val REPROCESS_TITLE = "Detect subject again?"
        private const val REPROCESS_MESSAGE = "A more thorough detection runs, taking up to 30 seconds. Your edits to the subject will be lost."
        private const val REPROCESS_CONFIRM = "Detect"
    }
}
