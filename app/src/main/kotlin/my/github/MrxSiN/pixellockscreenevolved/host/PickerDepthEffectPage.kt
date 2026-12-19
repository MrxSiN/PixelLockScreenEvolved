package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.Context
import android.view.View

/**
 * Wallpaper & style's Depth effect page, under a pinned preview of the lock screen drawn by SystemUI with the subject
 * in front of the clock as on the lock screen ([ScreenPreview], [KeyguardAodPreview.DEPTH_KEY]), so each choice
 * shows as it is made: the effect's switch, then its options in sections:
 *
 * - **Subject**: where the effect stands with the current lock screen photo as SystemUI reports it
 *   ([DepthStatus]), over buttons, as these are actions rather than settings: one to correct the subject by hand
 *   or pick which subjects stand in front ([DepthEditRequest]), one to have it found again
 *   ([DepthReprocessRequest]) where the cut-out came out wrong or none was found;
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
        status.addView(state.view)
        val edit = pillButton(context, EDIT_TITLE, filled = true) { DepthEditRequest.ask(resolver) }
        val action = pillButton(context, "", filled = false) {
            // A subject already found, and any edits to it, are thrown away by a reprocess: asked first.
            if (DepthStatus.get(resolver) != DepthStatus.READY) return@pillButton DepthReprocessRequest.ask(resolver)
            android.app.AlertDialog.Builder(context)
                .setTitle(REPROCESS_TITLE)
                .setMessage(REPROCESS_MESSAGE)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(REPROCESS_CONFIRM) { _, _ -> DepthReprocessRequest.ask(resolver) }
                .show()
        }
        val buttons = android.widget.LinearLayout(context).apply {
            val padding = PickerRows.dp(context, BUTTONS_PADDING_DP)
            setPadding(padding, padding / 2, padding, padding)
            val gap = PickerRows.dp(context, BUTTON_GAP_DP)
            addView(edit, android.widget.LinearLayout.LayoutParams(0, PickerRows.dp(context, BUTTON_HEIGHT_DP), 1f).apply { marginEnd = gap })
            addView(action, android.widget.LinearLayout.LayoutParams(0, PickerRows.dp(context, BUTTON_HEIGHT_DP), 1f))
        }
        status.addView(buttons)
        // One card: the status and its buttons, not two rows.
        status.showDividers = android.widget.LinearLayout.SHOW_DIVIDER_NONE
        val subject = page.section(STATUS_TITLE, status)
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
            DepthMotionSetting, DepthParallaxWallpaper, DepthHomeMotion, DepthMotionIntensity.setting,
        ))

        fun render(on: Boolean, found: DepthStatus) {
            val text = StatusText.of(found)
            state.title.text = text.headline
            rows.describe(state, text.detail)
            action.text = text.action.orEmpty()
            action.visibility = if (text.action == null) View.GONE else View.VISIBLE
            action.isEnabled = found != DepthStatus.FINDING
            action.alpha = if (action.isEnabled) 1f else UNAVAILABLE_ALPHA
            edit.visibility = if (found == DepthStatus.READY) View.VISIBLE else View.GONE
            buttons.visibility = if (action.visibility == View.GONE && edit.visibility == View.GONE) View.GONE else View.VISIBLE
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
            DepthMotionSetting, DepthParallaxWallpaper, DepthHomeMotion, DepthMotionIntensity.setting,
        ).forEach { page.keep(it.observe(resolver, follow)) }
        page.show()
    }

    /**
     * A Material 3 button, a pill [BUTTON_HEIGHT_DP] tall: [filled] in the primary colour for the main action,
     * otherwise tonal, in the secondary container's, as Wallpaper & style's own buttons are.
     */
    private fun pillButton(context: Context, label: String, filled: Boolean, onClick: () -> Unit) = android.widget.TextView(context).apply {
        text = label
        gravity = android.view.Gravity.CENTER
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Widget_Button)
        isAllCaps = false
        val padding = PickerRows.dp(context, BUTTON_PADDING_DP)
        setPadding(padding, 0, padding, 0)
        val shape = android.graphics.drawable.GradientDrawable().apply { cornerRadius = PickerRows.dp(context, BUTTON_CORNER_DP).toFloat() }
        val ripple = android.content.res.ColorStateList.valueOf(0x33FFFFFF)
        background = android.graphics.drawable.RippleDrawable(ripple, shape, null)
        rows.paint(this, if (filled) "colorPrimary" else "colorSecondaryContainer", shape::setColor)
        rows.paint(this, if (filled) "colorOnPrimary" else "colorOnSecondaryContainer", ::setTextColor)
        isClickable = true
        setOnClickListener { if (isEnabled) onClick() }
    }

    /** What the page says for one [DepthStatus], and the action it offers, if any. */
    private class StatusText(val headline: String, val detail: String, val action: String? = null) {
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
                )
                DepthStatus.READY -> StatusText(
                    "Subject found",
                    "Shown in front of the clock. Edit it, or detect again if the outline looks wrong",
                    DETECT_AGAIN,
                )
                DepthStatus.NO_SUBJECT -> StatusText(
                    "No subject found",
                    "Nothing in this wallpaper could be separated. A more thorough pass may find one",
                    "Try again",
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
        private const val BUTTON_HEIGHT_DP = 40f
        private const val BUTTON_GAP_DP = 8f
        private const val BUTTONS_PADDING_DP = 16f
        private const val BUTTON_CORNER_DP = 20f
        private const val BUTTON_PADDING_DP = 16f
        private const val UNAVAILABLE_ALPHA = 0.38f
        private const val DETECT_AGAIN = "Detect again"
        private const val REPROCESS_TITLE = "Detect subject again?"
        private const val REPROCESS_MESSAGE = "A more thorough detection runs, taking up to 30 seconds. Your edits to the subject will be lost."
        private const val REPROCESS_CONFIRM = "Detect"
    }
}
