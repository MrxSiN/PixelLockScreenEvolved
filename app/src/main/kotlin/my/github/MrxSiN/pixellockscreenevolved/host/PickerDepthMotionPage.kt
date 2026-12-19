package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.ContentResolver
import android.view.ViewGroup
import android.widget.LinearLayout

/**
 * The Depth effect's Motion page, opened from its page ([PickerDepthEffectPage]): under a pinned preview of the lock
 * screen drawn by SystemUI as Wallpaper & style previews it ([ScreenPreview]), its clock following the phone's tilt
 * as on the lock screen ([KeyguardAodPreview.DEPTH_KEY]), whether the clock moves with the tilt
 * ([DepthMotionSetting]), whether the photo's own layers do ([DepthParallaxWallpaper]), whether they
 * move on the home screen too ([DepthHomeMotion]) and how strongly ([DepthMotionIntensity]). SystemUI follows each change at once, the preview with it. The photo's layers are drawn
 * by SystemUI's wallpaper alone, so in the preview the photo stands still, as Wallpaper & style shows it.
 */
internal class PickerDepthMotionPage(private val rows: PickerRows) {

    fun show(parent: PickerPage) {
        val context = parent.content.context
        val resolver = context.contentResolver
        val page = parent.subpage(TITLE)
        page.pinPreview(ScreenPreview(context, dozing = false, depth = true).apply { contentDescription = PREVIEW_DESCRIPTION })

        val group = rows.group(context)
        val motionRow = rows.row(group, MOTION_TITLE, MOTION_DESCRIPTION) ?: return
        val parallaxRow = rows.row(group, PARALLAX_TITLE, PARALLAX_DESCRIPTION) ?: return
        group.addView(motionRow.view)
        group.addView(parallaxRow.view)
        val homeRow = rows.row(group, HOME_TITLE, HOME_DESCRIPTION) ?: return
        group.addView(homeRow.view)
        rows.shape(group)
        page.content.addView(group)
        val intensity = StepSliderCard(
            rows, context, INTENSITY_TITLE, DepthMotionIntensity.labels, "Subtle", "Strong", DepthMotionIntensity.get(resolver),
        ).also { card ->
            card.slider.onStop = card::show
            card.slider.onChosen = { DepthMotionIntensity.put(resolver, it) }
            page.content.addView(card.view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = PickerRows.dp(context, GAP_DP)
            })
        }
        val motionSwitch = rows.switchAtEnd(motionRow, DepthMotionSetting.isOn(resolver)) { DepthMotionSetting.set(resolver, it) }
        val parallaxSwitch = rows.switchAtEnd(parallaxRow, DepthParallaxWallpaper.isOn(resolver)) { DepthParallaxWallpaper.set(resolver, it) }

        val homeSwitch = rows.switchAtEnd(homeRow, DepthHomeMotion.isOn(resolver)) { DepthHomeMotion.set(resolver, it) }

        fun render() {
            val tilting = DepthMotionSetting.isOn(resolver)
            if (motionSwitch.isChecked != tilting) motionSwitch.isChecked = tilting
            DepthParallaxWallpaper.isOn(resolver).let { if (parallaxSwitch.isChecked != it) parallaxSwitch.isChecked = it }
            DepthMotionIntensity.get(resolver).let { stop ->
                if (!intensity.slider.isDragging && stop != intensity.slider.stop) {
                    intensity.slider.moveTo(stop, animate = true)
                    intensity.show(stop)
                }
            }
            rows.setEnabled(parallaxRow, tilting)
            DepthHomeMotion.isOn(resolver).let { if (homeSwitch.isChecked != it) homeSwitch.isChecked = it }
            rows.setEnabled(homeRow, tilting && DepthParallaxWallpaper.isOn(resolver))
            intensity.view.alpha = if (tilting) 1f else DISABLED_ALPHA
            intensity.slider.isEnabled = tilting
        }
        render()
        listOf(DepthMotionSetting, DepthParallaxWallpaper, DepthHomeMotion, DepthMotionIntensity.setting).forEach { page.keep(it.observe(resolver, ::render)) }
        page.resetRow(TITLE, listOf(DepthMotionSetting, DepthParallaxWallpaper, DepthHomeMotion, DepthMotionIntensity.setting))
        page.show()
    }

    companion object {
        const val TITLE = "Motion"
        private const val PREVIEW_DESCRIPTION = "Lock screen preview. Tilt the phone to see the clock move"
        private const val MOTION_TITLE = "Tilt motion"
        private const val MOTION_DESCRIPTION = "The clock shifts against the photo as you tilt the phone"
        private const val PARALLAX_TITLE = "Move wallpaper layers"
        private const val PARALLAX_DESCRIPTION = "The subject, and with the depth map what is near it, move against the rest of the photo"
        private const val HOME_TITLE = "Move on home screen too"
        private const val HOME_DESCRIPTION = "The layers also move on the home screen, where it shows the lock screen's photo"
        private const val INTENSITY_TITLE = "Motion strength"
        private const val GAP_DP = 12f
        private const val DISABLED_ALPHA = 0.38f

        /** What the Depth effect page says of the motion: "Tilt · Standard", or that it is off. */
        fun summary(resolver: ContentResolver): String {
            if (!DepthMotionSetting.isOn(resolver)) return "Off"
            val layers = when {
                !DepthParallaxWallpaper.isOn(resolver) -> ""
                DepthHomeMotion.isOn(resolver) -> " · Wallpaper layers, home too"
                else -> " · Wallpaper layers"
            }
            return "Tilt · ${DepthMotionIntensity.labels[DepthMotionIntensity.get(resolver)]}$layers"
        }
    }
}
