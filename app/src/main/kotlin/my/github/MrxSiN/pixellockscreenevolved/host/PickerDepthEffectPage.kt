package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.Context
import android.view.View

/**
 * Wallpaper & style's Depth effect page: the effect's switch, then its options in sections:
 *
 * - **Wallpaper subject**: where the effect stands with the current lock screen photo as SystemUI reports it
 *   ([DepthStatus]), a way to have the photo's subject found again ([DepthReprocessRequest]) where the cut-out
 *   came out wrong or none was found, and to correct it by hand or pick which subjects stand in front
 *   ([DepthEditRequest]);
 * - **Layers**: the depth the clock stands at among the photo's layers ([DepthClockPlane]), what stands in
 *   front of it ([DepthLayers]), which subjects ([DepthSubjects]) and how the clock and the subject share the
 *   screen ([DepthOcclusion]);
 * - **Motion**: a row opening the tilt's own page ([PickerDepthMotionPage]), which previews it;
 *
 * and a row putting every option back to its default. SystemUI follows each change at once.
 */
internal class PickerDepthEffectPage(private val rows: PickerRows) {

    /** Opens the page; [unavailable] says why SystemUI cannot take the effect now, or is null when it can. */
    fun show(context: Context, unavailable: String?, onClosed: () -> Unit) {
        val resolver = context.contentResolver
        val page = PickerPage(context, rows, TITLE, onClosed)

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
                    "Waiting for a photo",
                    "The subject is found once the lock screen shows a photo wallpaper",
                )
                DepthStatus.FINDING -> StatusText(
                    "Finding the subject…",
                    "This can take up to half a minute",
                    "Reprocess wallpaper",
                    "Available once the subject is found",
                )
                DepthStatus.READY -> StatusText(
                    "Subject detected",
                    "Your wallpaper's subject stands in front of the clock",
                    "Reprocess wallpaper",
                    "Look for the subject again, more carefully, if its outline looks wrong",
                )
                DepthStatus.NO_SUBJECT -> StatusText(
                    "Couldn't detect the subject",
                    "No subject could be cut out of this wallpaper",
                    "Try again",
                    "Look at the wallpaper again, more carefully",
                )
            }
        }
    }

    companion object {
        const val TITLE = "Depth effect"
        const val DESCRIPTION = "Place the wallpaper subject in front of the clock"
        private const val STATUS_TITLE = "Wallpaper subject"
        private const val OCCLUSION_TITLE = "Clock and subject"
        private const val PLANE_TITLE = "Clock depth"
        private const val LAYERS_TITLE = "In front of the clock"
        private const val MOTION_SECTION = "Motion"
        private const val EDIT_TITLE = "Edit subject"
        private const val EDIT_DESCRIPTION = "Paint to add to the subject or take from it, or pick which subjects stand in front"
        private const val SUBJECTS_TITLE = "Subjects in front"
        private const val REPROCESS_TITLE = "Reprocess wallpaper?"
        private const val REPROCESS_MESSAGE = "The subject is looked for again, more carefully. This can take up to half a " +
            "minute, and any edits you made to the subject are lost."
        private const val REPROCESS_CONFIRM = "Reprocess"
    }
}
