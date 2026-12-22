package my.github.MrxSiN.pixellockscreenevolved.host

import android.content.ContentResolver

/** Whether the depth effect is on. */
internal object DepthEffectSetting : SecureSwitch("pixel_lock_screen_evolved_depth_effect")

/**
 * Where the depth effect stands with the current lock screen photo, as SystemUI
 * last found it ([KeyguardDepthEffect]) and Wallpaper & style shows it on the
 * Depth effect page. [value] is what is stored; renaming one sends a device
 * back to [NONE] until the next photo.
 */
internal enum class DepthStatus(val value: Int) {
    /** No lock screen photo has been looked at yet, as with a live wallpaper. */
    NONE(0),
    FINDING(1),
    READY(2),

    /** The photo was looked at and no subject could be cut out of it. */
    NO_SUBJECT(3),
    ;

    companion object {
        private val setting = SecureIntSetting("pixel_lock_screen_evolved_depth_status", NONE.value)

        fun get(resolver: ContentResolver): DepthStatus = entries.firstOrNull { it.value == setting.get(resolver) } ?: NONE

        fun put(resolver: ContentResolver, status: DepthStatus) = setting.put(resolver, status.value)

        /** Calls [onChange] on the main thread with the status now and whenever it changes. */
        fun watch(resolver: ContentResolver, onChange: (DepthStatus) -> Unit) = setting.observe(resolver) { onChange(get(resolver)) }
    }
}

/**
 * One side asking the other to do something, through a secure setting that
 * counts each ask, so asking twice is seen twice.
 */
internal open class SecureRequest(key: String) {

    private val setting = SecureIntSetting(key, 0)

    fun ask(resolver: ContentResolver) = setting.put(resolver, setting.get(resolver) + 1)

    /** Calls [onAsked] on the main thread each time it is asked from now on. */
    fun listen(resolver: ContentResolver, onAsked: () -> Unit) {
        var seen = setting.get(resolver)
        setting.observe(resolver) {
            val now = setting.get(resolver)
            if (now != seen) {
                seen = now
                onAsked()
            }
        }
    }
}

/**
 * Wallpaper & style asking SystemUI to find the current photo's subject again,
 * more carefully, and to forget the mask it keeps for it.
 */
internal object DepthReprocessRequest : SecureRequest("pixel_lock_screen_evolved_depth_reprocess")

/** Wallpaper & style asking SystemUI to open the subject's editor ([DepthMaskEditor]) over it. */
internal object DepthEditRequest : SecureRequest("pixel_lock_screen_evolved_depth_edit")

/**
 * Wallpaper & style handing SystemUI a photo it previews before it is set, for
 * the preview's clock to stand behind its subject ([PickerDepthPreview]): an
 * explicit broadcast to SystemUI carrying the photo, as Wallpaper & style
 * cannot see the module's own app to send it there. Only a sender holding
 * [PERMISSION] reaches SystemUI's receiver, and only one Android names as
 * [SENDER] is heard.
 */
internal object DepthPreviewBroadcast {
    const val ACTION = "my.github.MrxSiN.pixellockscreenevolved.DEPTH_PREVIEW"

    /** The photo, as JPEG bytes: a bitmap would not fit in a broadcast. */
    const val EXTRA_PHOTO = "photo"

    /** Signature or privileged: Wallpaper & style holds it, no downloaded app can. */
    const val PERMISSION = "android.permission.SET_WALLPAPER_COMPONENT"
    const val SENDER = "com.google.android.apps.wallpaper"
    const val RECEIVER = "com.android.systemui"
}

/** Whether the clock moves a little against the photo as the phone tilts ([MotionParallax]). */
internal object DepthMotionSetting : SecureSwitch("pixel_lock_screen_evolved_depth_motion")

/** How far everything moves as the phone tilts ([MotionParallax]): a multiple of the 12 dp the clock always moved. */
internal object DepthMotionIntensity : SteppedSetting(
    "pixel_lock_screen_evolved_depth_motion_intensity",
    listOf("Subtle", "Gentle", "Standard", "Strong", "Strongest"),
    default = 2,
) {
    private val scales = floatArrayOf(0.5f, 0.75f, 1f, 1.5f, 2f)

    fun scale(stop: Int): Float = scales[stop.coerceIn(0, scales.size - 1)]
}

/**
 * Whether the lock screen photo itself moves in layers as the phone tilts, the subject and what is near
 * nearer than the rest ([ParallaxWallpaper]), rather than the clock alone.
 */
internal object DepthParallaxWallpaper : SecureSwitch("pixel_lock_screen_evolved_depth_parallax")

/**
 * Whether the photo's layers also move on the home screen ([ParallaxWallpaper], [HomeMotion]), where the home
 * screen shows the lock screen's photo. Off until chosen; needs the layers ([DepthParallaxWallpaper]) and the tilt.
 */
internal object DepthHomeMotion : SecureSwitch("pixel_lock_screen_evolved_depth_home_motion")

/**
 * The depth the clock stands at among the photo's layers ([DepthLayer]): what stands in front of its
 * time, and how far it moves with the tilt against the layers ([DepthPlanes]). [value] is what is stored.
 */
internal enum class DepthClockPlane(val value: Int, val title: String, val description: String) {
    IN_FRONT(0, "In front", "The clock stays over the photo; only the tilt shows depth"),
    BEHIND_SUBJECT(1, "Behind the subject", "The subject covers part of the clock"),
    BEHIND_NEAR(2, "Behind nearby objects", "The subject and objects near it cover the clock"),
    ;

    companion object {
        val setting = SecureIntSetting("pixel_lock_screen_evolved_depth_clock_plane", BEHIND_SUBJECT.value)

        fun get(resolver: ContentResolver): DepthClockPlane = entries.firstOrNull { it.value == setting.get(resolver) } ?: BEHIND_SUBJECT

        fun put(resolver: ContentResolver, chosen: DepthClockPlane) = setting.put(resolver, chosen.value)

        fun observe(resolver: ContentResolver, onChange: () -> Unit) = setting.observe(resolver, onChange)
    }
}

/**
 * How far each layer moves with the tilt, against the clock behind the subject, which moves as it always
 * did: the photo's far background stays still, what is near moves more, the subject most.
 */
internal object DepthPlanes {
    const val BACKGROUND = 0f
    const val NEAR = 0.6f
    const val SUBJECT = 1.4f

    fun clock(plane: DepthClockPlane): Float = when (plane) {
        DepthClockPlane.IN_FRONT -> 2f
        DepthClockPlane.BEHIND_SUBJECT -> 1f
        DepthClockPlane.BEHIND_NEAR -> 0.3f
    }
}

/** What stands in front of the clock ([DepthComposite]). [value] is what is stored. */
internal enum class DepthLayers(val value: Int, val title: String, val description: String) {
    SUBJECT(0, "Subject only", "Only the detected subject covers the clock"),
    DEPTH(1, "Subject and depth", "Anything as close as the subject covers the clock"),
    ;

    companion object {
        val setting = SecureIntSetting("pixel_lock_screen_evolved_depth_layers", SUBJECT.value)

        fun get(resolver: ContentResolver): DepthLayers = entries.firstOrNull { it.value == setting.get(resolver) } ?: SUBJECT

        fun put(resolver: ContentResolver, chosen: DepthLayers) = setting.put(resolver, chosen.value)

        fun observe(resolver: ContentResolver, onChange: () -> Unit) = setting.observe(resolver, onChange)
    }
}

/**
 * How the clock and the subject share the screen, as the Depth effect page
 * chooses ([TimeOcclusion]). [value] is what is stored.
 */
internal enum class DepthOcclusion(val value: Int, val title: String, val description: String) {
    BALANCED(0, "Balanced", "The subject stays in front while every digit is readable"),
    READABLE(1, "Prefer readability", "The clock comes forward sooner, for small or thin clocks"),
    DEPTH(2, "Prefer depth", "The subject stays in front, however much of the clock it covers"),
    ;

    companion object {
        val setting = SecureIntSetting("pixel_lock_screen_evolved_depth_occlusion", BALANCED.value)

        fun get(resolver: ContentResolver): DepthOcclusion = entries.firstOrNull { it.value == setting.get(resolver) } ?: BALANCED

        fun put(resolver: ContentResolver, chosen: DepthOcclusion) = setting.put(resolver, chosen.value)

        fun observe(resolver: ContentResolver, onChange: () -> Unit) = setting.observe(resolver, onChange)
    }
}

/** Which of the photo's subjects stand in front of the clock ([SubjectComponents]). [value] is what is stored. */
internal enum class DepthSubjects(val value: Int, val title: String, val description: String) {
    ALL(0, "All subjects", "Every detected subject covers the clock"),
    MAIN(1, "Largest subject", "Only the largest subject covers the clock"),
    ;

    companion object {
        val setting = SecureIntSetting("pixel_lock_screen_evolved_depth_subjects", ALL.value)

        fun get(resolver: ContentResolver): DepthSubjects = entries.firstOrNull { it.value == setting.get(resolver) } ?: ALL

        fun put(resolver: ContentResolver, chosen: DepthSubjects) = setting.put(resolver, chosen.value)

        fun observe(resolver: ContentResolver, onChange: () -> Unit) = setting.observe(resolver, onChange)
    }
}
