package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout

/**
 * Wallpaper & style's Depth effect page: the effect's switch, then its options in sections that fold away:
 *
 * - **Wallpaper subject**: where the effect stands with the current lock screen photo as SystemUI reports it
 *   ([DepthStatus]), a way to have the photo's subject found again ([DepthReprocessRequest]) where the cut-out
 *   came out wrong or none was found, and to correct it by hand or pick which subjects stand in front
 *   ([DepthEditRequest]);
 * - **Layers**: the depth the clock stands at among the photo's layers ([DepthClockPlane]), what stands in
 *   front of it ([DepthLayers]), which subjects ([DepthSubjects]) and, folded, how the clock and the subject
 *   share the screen ([DepthOcclusion]);
 * - **Motion**: a live preview of the tilt ([PickerMotionPreview]), whether the clock moves with it
 *   ([DepthMotionSetting]), whether the photo's own layers do ([DepthParallaxWallpaper]) and how strongly
 *   ([DepthMotionIntensity]);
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
        // How readable the time must stay is a fine point: folded away at first.
        val occlusion = page.choices(OCCLUSION_TITLE, DepthOcclusion.entries, { it.title }, { it.description }, collapsed = true) {
            DepthOcclusion.put(resolver, it)
        }

        val preview = PickerMotionPreview(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, PickerRows.dp(context, PREVIEW_HEIGHT_DP)).apply {
                bottomMargin = PickerRows.dp(context, GAP_DP)
            }
        }
        val motionGroup = rows.group(context)
        val motionRow = rows.row(motionGroup, MOTION_TITLE, MOTION_DESCRIPTION) ?: return
        val parallaxRow = rows.row(motionGroup, PARALLAX_TITLE, PARALLAX_DESCRIPTION) ?: return
        motionGroup.addView(motionRow.view)
        motionGroup.addView(parallaxRow.view)
        rows.shape(motionGroup)
        val intensity = StepSliderCard(
            rows, context, INTENSITY_TITLE, DepthMotionIntensity.labels, "Subtle", "Strong", DepthMotionIntensity.get(resolver),
        ).also { card ->
            card.slider.onStop = card::show
            card.slider.onChosen = { DepthMotionIntensity.put(resolver, it) }
            card.view.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = PickerRows.dp(context, GAP_DP)
            }
        }
        val motion = page.section(MOTION_SECTION, preview, motionGroup, intensity.view)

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
            preview.plane = chosenPlane
            val tilting = DepthMotionSetting.isOn(resolver)
            rows.setEnabled(parallaxRow, tilting)
            intensity.view.alpha = if (tilting) 1f else DISABLED_ALPHA
            intensity.slider.isEnabled = tilting
        }

        val toggle = rows.switchAtEnd(switchRow, DepthEffectSetting.isOn(resolver)) { DepthEffectSetting.set(resolver, it) }
        rows.setEnabled(switchRow, unavailable == null)
        val motionSwitch = rows.switchAtEnd(motionRow, DepthMotionSetting.isOn(resolver)) { DepthMotionSetting.set(resolver, it) }
        val parallaxSwitch = rows.switchAtEnd(parallaxRow, DepthParallaxWallpaper.isOn(resolver)) { DepthParallaxWallpaper.set(resolver, it) }
        val follow = {
            val on = DepthEffectSetting.isOn(resolver)
            if (toggle.isChecked != on) toggle.isChecked = on
            DepthMotionSetting.isOn(resolver).let { if (motionSwitch.isChecked != it) motionSwitch.isChecked = it }
            DepthParallaxWallpaper.isOn(resolver).let { if (parallaxSwitch.isChecked != it) parallaxSwitch.isChecked = it }
            DepthMotionIntensity.get(resolver).let { stop ->
                if (!intensity.slider.isDragging && stop != intensity.slider.stop) {
                    intensity.slider.moveTo(stop, animate = true)
                    intensity.show(stop)
                }
            }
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
        private const val MOTION_TITLE = "Tilt motion"
        private const val MOTION_DESCRIPTION = "The clock shifts against the photo as you tilt the phone"
        private const val PARALLAX_TITLE = "Move wallpaper layers"
        private const val PARALLAX_DESCRIPTION = "The subject, and with the depth map what is near it, move against the rest of the photo"
        private const val INTENSITY_TITLE = "Motion strength"
        private const val EDIT_TITLE = "Edit subject"
        private const val EDIT_DESCRIPTION = "Paint to add to the subject or take from it, or pick which subjects stand in front"
        private const val PREVIEW_HEIGHT_DP = 180f
        private const val GAP_DP = 12f
        private const val DISABLED_ALPHA = 0.38f
        private const val SUBJECTS_TITLE = "Subjects in front"
        private const val REPROCESS_TITLE = "Reprocess wallpaper?"
        private const val REPROCESS_MESSAGE = "The subject is looked for again, more carefully. This can take up to half a " +
            "minute, and any edits you made to the subject are lost."
        private const val REPROCESS_CONFIRM = "Reprocess"
    }
}
