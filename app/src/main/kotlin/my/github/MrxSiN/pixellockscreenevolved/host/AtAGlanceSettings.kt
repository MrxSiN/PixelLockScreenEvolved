package my.github.MrxSiN.pixellockscreenevolved.host

/**
 * Whether SystemUI's At a Glance card (the smartspace card) is hidden under a large clock of this module's
 * on the awake lock screen ([ComposedSmartspacePlacement]); shown until turned on.
 */
internal object HideGlanceOnLockSetting : SecureSwitch("pixel_lock_screen_evolved_glance_hide_lock")

/** As [HideGlanceOnLockSetting], on the always-on display. */
internal object HideGlanceOnAodSetting : SecureSwitch("pixel_lock_screen_evolved_glance_hide_aod")
