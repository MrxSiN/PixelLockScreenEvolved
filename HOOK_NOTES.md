# Hook notes

Everything below was read off a Pixel 8 Pro running Android 17
(`CP2A.260805.005`, SDK 37) by pulling
`/system_ext/priv-app/SystemUIGoogle/SystemUIGoogle.apk` and
`/system_ext/priv-app/WallpaperPickerGoogleRelease/WallpaperPickerGoogleRelease.apk`
and dumping them with `dexdump`. Re-verify these signatures before targeting a
newer build. Every clock plugin lookup lives in `host/ClockPluginApi.kt`; the
picker's sheet and slider lookups are in `host/PickerSliderApi.kt`.

Framework: Vector (JingMatrix/Vector) v2.2, modern libxposed API 102.

## What Android 17 QPR1 changed

Read off the same phone on `CP3A.260905.009` (September 2026). The sections
below still describe `CP2A`; where the two disagree, this section wins.

The lock screen moved to a Compose element system, which is how a face is drawn:

- `ClockFaceLayout` now extends
  `com.android.systemui.plugins.keyguard.ui.composable.elements.LockscreenElementProvider`,
  and SystemUI places a face through its `getElements()` rather than through
  `getViews()` and `applyConstraints()`, neither of which it calls any more.
  Returning an empty element list leaves the clock created, themed and ticking
  but never drawn, which is exactly what a missing clock looks like.
- A clock element is a `MovableLockscreenElement`, which also inherits
  `getContext()` and `getSource()` from `BaseLockscreenElement`; `getSource()`
  answers `ElementSource.DYNAMIC`, as Google's own faces do. SystemUI checks
  the interface before choosing `LockscreenScope.MovableElement`; using plain
  `LockscreenElement` bypasses the clock region's placement. Its key comes from
  `LockscreenElementKeys$Clock.getLarge()` or `.getSmall()`.
- Its composable, `LockscreenElement(LockscreenScope, Composer, int)`, need not
  be compiled as one. SystemUI carries
  `DefaultClockFaceLayout$Companion.clockView(View, Modifier, Composer)`, a
  public static composable that hosts a plain view, so the module builds the
  modifier Google builds — `SizeKt.wrapContentSize$default`, then the scope's
  `burnInAware` and `nonAuthUI` — and hands its own view to that. Everything is
  reached by reflection, and the module compiles against no Compose at all.
  `host/LockscreenElementApi.kt` holds those lookups.
- The large face's inner view is translated to the legacy top inset after
  Compose lays it out. The translation stays on the inner view, so the movable
  element remains under SystemUI's transition and burn-in modifiers.
- The scene draws the face's `AndroidViewHolder` inside graphics layers (the
  large clock sits at a scale of 0.9 on the lock screen, and moves further as
  it wakes), which no view matrix carries, and changing them invalidates no
  view. `View.transformMatrixToGlobal` is therefore wrong for anything in the
  holder; the true placement is
  `AndroidViewHolder.layoutNode` -> `LayoutNode.nodes` ->
  `NodeChain.innerCoordinator` -> `NodeCoordinator.localToWindow-MK-Hz9U(J)J`
  (a packed `Offset`). `host/ComposedViewPlacement.kt` reads it, and
  `ViewBounds.toWindow` uses it.
- The notification shade's `scrim_behind`, `scrim_in_front` and
  `light_reveal_scrim` still exist but sit under a hidden
  `NotificationShadeWindowView`. The scene draws its own `LightRevealScrim`,
  without an id, and dims the lock screen photo itself by
  `KEYGUARD_SCRIM_ALPHA` (0.2, measured against the photo on screen), with no
  `ScrimView` to read. That scrim is `LockscreenBehindScrim`: black at
  `ColorUtils.compositeAlpha(AodDimRepository.wallpaperDimAmount, 51)`, and
  `DozeServiceHost.setAodWallpaperDimmingScrim` kept that amount at 0 here.
- `ClockRegistry.registerListeners` is gone from SystemUI's shrunk copy, which
  now reaches its clocks through `querySettings()`; Wallpaper & style keeps
  `registerListeners`. `ClockPluginApi.registryReady` takes whichever exists,
  and the registry calls it again on every clock change, so the injector only
  adds the styles it is missing.
- `ClockProvider.createClock` takes a third `ClockAssets` argument, and
  `initialize` takes `(Executor, ClockMessageBuffers, ClockProviderEventListener)`.
  Both are absorbed by `InterfaceProxy`, which dispatches on method name.
- `KeyguardPreviewRenderer.updateClockAppearance` is a suspending method of the
  renderer, reached through the synthetic `access$updateClockAppearance` before.
  It is called on the renderer, and its first argument is the `ClockController`.
- `ClockSizeTransition` and the whole
  `keyguard/ui/view/layout/sections/transitions` package are gone, as is
  `KeyguardSmartspaceViewBinder`. `SmartspaceSection` lost `applyConstraints`
  and `dateView`, keeping `keyguardSmartspaceViewModel`, whose members R8 has
  inlined away entirely. The old custom clock-size morph has no target left;
  the Compose scene moves its `MovableLockscreenElement` itself. The live date
  row placement also has no legacy target, and the lock screen shows SystemUI's
  date row beside the clock's own until that half is ported. The preview half
  (`KeyguardPreviewSmartspaceViewBinder$bind$1$1$1$4`) is intact and is kept, so
  the lookups the live half needs are optional.

In Wallpaper & style:

- `CustomizationPickerFragment.initCustomizationOptionEntries` is a method of
  the fragment, not the synthetic accessor it was, so the fragment arrives as
  the call's target. The root and the screen are picked out of the arguments by
  type rather than by position.
- `ClockFloatingSheetBinder.bind` is folded into its one caller. What it set up
  now lives in `ClockFloatingSheetBinder$bind$13$1`, whose captured fields hold
  the sheet's `$view`, the `$optionsViewModel` and every slider; hooking its
  `invokeSuspend` stands in for the old `bind`, and runs more than once per
  sheet because it is a coroutine resuming.
- Material's `BaseSlider` keeps `defaultThumbDrawables`, a list with one thumb
  per value, where it kept a single `defaultThumbDrawable`.
- The picker's Kotlin is shrunk far enough that `kotlin.Pair` has no `getFirst`;
  the field behind it is still there.
- The page is `picker_motion_layout`, a `MotionLayout` whose swipe transition
  collapses `preview_header` as the option list scrolls. How far is set by
  `CustomizationPickerFragment.updateHeaderHeightConstraints(MotionLayout,
  WallpaperPickerEntry, int labelHeight, int optionListHeight,
  PackThemeSuggestedChip, int bottomInset)`: the collapsed header is the page's
  height less the option list's, floored at a dimension, so the whole list just
  fits. This module's rows made the header hit that floor (tiny thumbnails);
  `host/PickerPreviewCollapse.kt` passes the list's height without them, so it
  collapses as far as on a stock picker and the added rows scroll under it.

## Where clocks come from

Both SystemUI and Wallpaper & style build their own
`com.android.systemui.shared.clocks.ClockRegistry`:

- SystemUI: inside the Dagger `SwitchingProvider.get4`; the constructor is
  inlined there by R8, so it cannot be hooked.
- Wallpaper & style: `WallpaperPickerGoogleAppModule_Companion_ProvideClockRegistryFactory.get`.

Each calls `registerListeners()` straight after construction, which launches
`querySettings()` (reads `Settings.Secure.lock_screen_custom_clock_face`). The
module hooks `registerListeners` and adds entries just before it runs.

```
ClockRegistry
  ConcurrentHashMap availableClocks     // clockId -> ClockRegistry$ClockInfo
  Context context
  void registerListeners()
ClockRegistry$ClockInfo(ClockMetadata, ClockProvider, PluginLifecycleManager)
```

`PluginLifecycleManager` may be null: `verifyLoadedProviders` and the plugin
listener skip entries without one. `createClock(Context, String)` looks the id
up in `availableClocks` and calls `provider.createClock(context, settings)`.
The picker lists `getClocks(Z)` (metadata of every entry, minus deprecated ones)
and names each through `provider.getClockPickerConfig(settings)`.

## Plugin interfaces (`com.android.systemui.plugins.keyguard.ui.clocks`)

```
ClockProvider        createClock(Context, ClockSettings) ClockController
                     getClockPickerConfig(ClockSettings) ClockPickerConfig
                     getClocks() List<ClockMetadata>
                     initialize(ClockMessageBuffers)
ClockController      getSmallClock/getLargeClock() ClockFaceController
                     getEvents() ClockEvents, getConfig() ClockConfig
                     getEventListeners() ClockEventListeners
                     initialize(boolean isDarkTheme, float doze, float fold)
                     dump(PrintWriter)
ClockFaceController  getView() View, getLayout() ClockFaceLayout,
                     getConfig() ClockFaceConfig, getEvents() ClockFaceEvents,
                     getAnimations() ClockAnimations, get/setTheme(ThemeConfig)
ClockFaceLayout      getViews() List<View>, applyConstraints(ConstraintSet),
                     applyPreviewConstraints(ClockPreviewConfig, ConstraintSet),
                     applyExternalDisplayPresentationConstraints(ConstraintSet),
                     applyAodBurnIn(AodClockBurnInModel), getElements() List
ClockEvents          onTimeZoneChanged, onTimeFormatChanged, onLocaleChanged,
                     onAlarmDataChanged, onWeatherDataChanged, onZenDataChanged
ClockFaceEvents      onTimeTick, onThemeChanged, onFontSettingChanged,
                     onSecondaryDisplayChanged, onTargetRegionChanged
ClockAnimations      doze(F), enter, charge, fold(F), onFidgetTap(FF),
                     onFontAxesChanged, onPickerCarouselSwiping(F), onPositionAnimated
```

Data classes built by constructor:

```
ClockMetadata(String clockId, boolean isDeprecated, String replacementTarget)
ClockConfig(String id, String name, String description,
            boolean useAlternateSmartspaceAODTransition, boolean useCustomClockScene)
ClockFaceConfig(ClockTickRate, boolean hasCustomWeatherDataDisplay,
                boolean hasCustomPositionUpdatedAnimation, boolean useCustomClockScene)
ClockPickerConfig(String id, String name, String description, Drawable thumbnail)
ThemeConfig(boolean isDarkTheme, Integer seedColor)
            getDefaultColor(Context), getAodColor(Context)
ClockEventListeners()
```

`DefaultClockFaceLayout` has no constructor left after R8, so the module
implements `ClockFaceLayout` itself.

## Placement

`KeyguardClockViewBinder.addClockViews` adds every `getViews()` view to the
keyguard `ConstraintLayout`. `ClockSection.applyConstraints` places them by id
(`ClockViewIds.LOCKSCREEN_CLOCK_VIEW_LARGE` / `_SMALL`; the face view must carry
that id) and then calls the face layout's `applyConstraints`, so a face can
override what SystemUI set. The small clock's height is SystemUI's
`small_clock_height` dimension.

`hasCustomWeatherDataDisplay` is read per face by
`KeyguardClockViewModel.hasCustomWeatherDataDisplay`; when true SystemUI hides
its own date and weather line on the lock screen. The picker preview does not
consult it, so the preview still shows that line.

## Style tab: clock face width slider

The picker has no free-form axis slider for clocks. It draws a stepped slider
for any clock whose `ClockPickerConfig` carries an `AxisPresetConfig`:

```
ClockPickerConfig(String id, String name, String description, Drawable thumbnail,
                  boolean isReactiveToTone, List<ClockFontAxis> axes,
                  AxisPresetConfig presetConfig)
AxisPresetConfig(List<AxisPresetConfig$Group> groups, AxisPresetConfig$IndexedStyle current)
                 findStyle(ClockAxisStyle) IndexedStyle
AxisPresetConfig$IndexedStyle(int groupIndex, int presetIndex, ClockAxisStyle style)
AxisPresetConfig$Group(List<ClockAxisStyle> presets, Drawable icon)
ClockAxisStyle(Map<String, Float>), get(String) Float, put(String, float)
ClockSettings.getAxes() ClockAxisStyle
```

`ClockPickerViewModel.axisPresetsSliderViewModel` builds a
`ClockAxisPresetSliderViewModel(valueTo = presets.size - 1, onSliderStopTrackingTouch)`
for the current group. While the slider moves, the picker calls
`ClockAnimations.onFontAxesChanged(preset)` on both faces of its preview clock.
The module's presets are one per width step (`PIXEL_LOCK_SCREEN_EVOLVED_WIDTH`,
kept apart from `wdth`, which SystemUI reads to place its date line), and
`current` is built from the stored width so the slider reopens on it.

The slider's label is `layout/floating_sheet_clock_style_content.xml`'s
`id/clock_face_width_label`, fixed to `string/clock_face_width` ("Clock face
width"). The module keeps that label. The slider is rebound in
`ClockFloatingSheetBinder$bind$13$1$12$1.emit(Object, Continuation)`, whose
argument is the slider view model. The group sits in the R8 lambda held by the view model's
`onSliderStopTrackingTouch`, found by field type. Only this binder class name
is R8-generated; if it moves, the slider still works under Google's label.

## Size tab: size slider

`ClockFloatingSheetBinder.bind(view, ...)` (4 parameters) binds every tab of the
clock sheet once. The Size tab, `id/clock_floating_sheet_size_content`, is a
ConstraintLayout holding a title, a description and a switch, centred
vertically. The module inflates `floating_sheet_clock_style_content`, takes its
`clock_face_width_container` row (label and `Slider`), gives the views new ids
and adds the row below `clock_style_clock_size_description`.

Material is shrunk in the picker, so the slider is configured through
`BaseSlider` fields: `valueFrom`, `valueTo`, `stepSize`, `dirtyConfig = true`,
then `setValuesInternal(ArrayList)`. Listeners go into `changeListeners` as a
proxy of `BaseOnChangeListener.onValueChange(BaseSlider, float, boolean)`.
Colours are copied from the Style tab's slider before each draw:
`trackColorActive/Inactive`, `tickColorActive/Inactive`, the four track and
tick `Paint`s, and `defaultThumbDrawable.drawableState.fillColor`
(`MaterialShapeDrawable.setFillColor`, only when it differs, since setting it
redraws).

Tabs are shown by toggling visibility inside `floating_sheet_content_container`,
whose height is animated to the tab's value in the static
`ClockFloatingSheetBinder._clockFloatingSheetHeights`, a `StateFlowImpl` of
`ClockFloatingSheetHeightsViewModel(Integer clockStyleContentHeight,
Integer clockColorContentHeight, Integer clockSizeContentHeight,
Integer axisPresetSliderHeight)`, measured once from each content's wrapped
height (the size content has 60px top and bottom padding and wraps its height).
`host/PickerSizeTab.kt` swaps the rows and records the content's measured
height there with `updateState(null, new)` whenever it changes. The added row
is pinned to the content's top. For this module's clocks the slider sizes the
clock, so the title, description and `clock_style_clock_size_switch` are
`GONE` (the switch left checked) and only the row shows; for Google's clocks
the row is `GONE` and the tab is as the picker made it.

Moving the slider resizes every preview clock the picker has built. The picker
writes settings only through `ClockRegistry.applySettings(ClockSettings)`, with
the axes of the Style slider's preset. The module hooks it before it runs and
puts `PIXEL_LOCK_SCREEN_EVOLVED_FONT`, `PIXEL_LOCK_SCREEN_EVOLVED_SIZE` and
`wdth = 120` into the argument's axes, keeping the stored value for whatever
this write did not choose:

```
{"key":"PIXEL_LOCK_SCREEN_EVOLVED_FONT","value":1},{"key":"wdth","value":120},
{"key":"PIXEL_LOCK_SCREEN_EVOLVED_SIZE","value":4}
```

Apply is enabled while `ClockPickerViewModel.onApply` is non-null: the clock,
colour, size switch or axis preset differs from what is stored. The preset is
compared in `ClockPickerViewModel$isClockAxisStyleEdited$1.invokeSuspend`,
whose `L$0` is the chosen `AxisPresetConfig$IndexedStyle` (null until one is
chosen) and `L$1` the stored one, by `style` equality. The chosen preset lives
in the view model's `overridingClockPresetIndexedStyle` (`StateFlowImpl`,
`getValue`/`setValue`); the view model is
`ThemePickerCustomizationOptionsViewModel.clockPickerViewModel`, the second
argument of `ClockFloatingSheetBinder.bind`. `host/PickerSizeEdit.kt` sets that
flow to the preset on show with the size added to its axes whenever the size
slider moves, which makes the picker compare again, and for this module's
presets replaces the comparison's result with "font index or size differs from
the stored setting". The picker also passes the new preset to the preview
clocks' `onFontAxesChanged`, which already reads the size axis.

## Date line beside or below the small clock

`KeyguardClockViewModel.shouldDateWeatherBeBelowSmallClock` is true when the
stored clock setting's axes hold `wdth >= 110` (Google's wide Flex clocks);
otherwise it asks `isFontAndDisplaySizeBreaking` (screen width and font scale).
When false, `SmartspaceSection` puts `date_smartspace_view` beside the small
clock, which for a centred, full-width clock is off the right edge of the
screen. Every setting the module stores for its clocks therefore also holds
`wdth = 120`. The
`hasCustomWeatherDataDisplay` face flag only hides that line beside the large
clock; SystemUI always shows it with the small clock, so the small face leaves
out its own date.

`DefaultKeyguardBlueprint` applies `ClockSection` before `SmartspaceSection`, so
a clock face cannot move that row from its own `applyConstraints`. The module
hooks `SmartspaceSection.applyConstraints(ConstraintSet)` and, while one of its
clocks is showing small (`keyguardClockViewModel.currentClock` /
`isLargeClockVisible`), connects `dateView` below the small clock and centres
it. Measured on the device: SystemUI leaves 60px (about 23dp) between the row
and `nssl_placeholder`.

With `hasCustomWeatherDataDisplay` and the large clock showing,
`SmartspaceSection` clears the date row's top, hangs it above
`bc_smartspace_view` (the card: forecasts, events) and gives the card no top
at all, leaving it for the clock face; with nothing placing it, the card ends
up at the bottom of the screen. The module then clears the card's top and
bottom and connects its top to `LOCKSCREEN_CLOCK_VIEW_LARGE`'s bottom, with
`dimen/smartspace_padding_vertical`, the gap SystemUI leaves below a large
clock for its own row.

The picker preview's rows are shown by
`KeyguardPreviewSmartspaceViewBinder$bind$1$1$1$4.emit(Pair<ClockSizeSetting,
Boolean>, Continuation)`, holding `$largeDateView`, `$smallDateView` and
`$viewModel` (`KeyguardPreviewSmartspaceViewModel.clockViewModel
.keyguardClockViewModel`). It shows a row with a large clock whatever
`hasCustomWeatherDataDisplay` says; the module hides both rows after it runs
while its clock is previewed large.

## Changing clock size on the lock screen

When `isLargeClockVisible` changes, `KeyguardBlueprintViewModel` runs an
`IntraBlueprintTransition` of type `ClockSize`: a together-ordered set of
`ClockSizeTransition$ClockFaceOutTransition` (133ms, linear),
`$ClockFaceInTransition` (167ms after a 133ms delay) and
`$SmartspaceMoveTransition` (967ms to the large clock, 467ms to the small one,
emphasized), all `VisibilityBoundsTransition`s that animate alpha, visibility and
`setLeftTopRightBottom`. Each face transition's `addTargets()` adds the face
views and reads `viewModel` (`KeyguardClockViewModel`); `SmartspaceMoveTransition`
targets `date_smartspace_view` (when the date sits below a clock),
`bc_smartspace_view`, `aod_notification_icon_container` and one more id. The
transition logs every target to the `KeyguardBlueprintLog` buffer in
`dumpsys activity service com.android.systemui`.

A moment before it, `KeyguardSmartspaceViewBinder$bind$1$1$2$1.emit` (and
`$bind$1$1$4$4.emit`), both holding `$keyguardRootView`, set
`date_smartspace_view` `GONE` directly. A layout pass can run in between, so
the transition captured the row already gone and the card already jumped up.

`host/KeyguardClockSizeMotion.kt` hooks both emits and puts the row back while
this module's small clock is still shown, so the transition fades it; it also
hooks `ClockFaceTransition.addTargets` and excludes this module's face views
(`excludeTarget(view, true)`), and `host/ClockSizeMorph.kt` moves the new face's
time from the old one's place instead. Matching the current clock uses the
`ClockController` proxy each `ClockControllerAdapter` hands SystemUI.

The move runs on `ExpressiveSpring.DEFAULT_SPATIAL` (damping 0.8, stiffness
380) and the fade on `DEFAULT_EFFECTS` (1, 1600). With Material's emphasized
decelerate over 500ms, a screen recording showed 69% of the resize in the
first 25ms and the rest crawling; the spring starts from rest and settles in
about 440ms. The depth effect's subject is not faded with it: the time slides
behind the subject whole (`host/DepthLayer.kt`).

## Compatibility checks and Safe Mode

`diagnostics/HostContracts.kt` lists every class and member each feature looks
up, per host; `HostContractsTest` fails the build when a name there is no longer
in the sources. Each host checks the list with `Class.forName(name, false,
classLoader)` and a walk of declared members up the class hierarchy before any
patch installs (`ReflectedHostTypes`), and `FeatureGate` leaves out a feature
missing a required member. `HostCompatibilityTest` runs the same check against
the recorded builds under `app/src/test/resources/hosts/`, which the hosts write
when `debug.pixel_lock_screen_evolved.capture` is 1
(`scripts/capture-host-fixture.sh`). On `CP3A.260905.009` SystemUI selects `ClockRegistry.querySettings` in
place of `registerListeners`, and the Compose scene owns clock
size motion without a module hook.

Once the host's `Application` is created (`Instrumentation.callApplicationOnCreate`)
it writes a JSON snapshot to the secure setting
`pixel_lock_screen_evolved_snapshot_<host>`, which Wallpaper & style reads for
the compatibility page and its switches. A snapshot counts only if its boot time
matches the current boot within a minute.

Safe Mode records each uncaught crash in
`<deviceProtectedDataDir>/pixel_lock_screen_evolved_safe_mode` (readable before
a context exists and before first unlock). Three within 60 seconds hold every
feature of that host off on the next start. An answer is written to
`pixel_lock_screen_evolved_safe_mode_<host>` as `RESTORE:<time>` or
`KEEP_DISABLED:<time>`; the host observes it, carries it out and clears it, and
restoring kills the process so it starts again with the features installed.

The page (`PickerDiagnosticsPage`, 2026-12-03, was a dialog) is a `PickerPage`
built from the picker's entry rows (`customization_option_entry_lock_screen_notifications`)
with a `TextView` at each row's end (`PickerRows.valueAtEnd`), coloured from
the picker's `colorPrimary`, `colorOnSurfaceVariant` and `colorError`. It
observes every `pixel_lock_screen_evolved_snapshot_` setting and rebuilds as a
host writes a new snapshot. Device (`CP4A.261205.008.B2`, v208): EXECUTED;
page opened, scrolled to the probes, Copy report put the report on the
clipboard (the system's clipboard preview showed it).

## Music visualizer on the lock icon (`CP4A.261105.040.A1`)

- `keyguard.ui.view.DeviceEntryIconView` extends `FrameLayout`; public final
  fields `bgView` (the circle), `iconView` (the glyph), `aodFpDrawable`,
  `touchHandlingView`. The binder asks static
  `getIconState(DeviceEntryIconView$IconType, boolean)` whenever the icon
  changes (`IconType`: `LOCK`, `UNLOCK`, `FINGERPRINT`, `NONE`; the boolean is
  the always-on display). The module hooks it only as a cue to search the
  shade window (`WindowManagerGlobal.getWindowViews()`, root of type
  `TYPE_NOTIFICATION_SHADE`) for the icon and add a child view at index 0;
  previews SystemUI draws for the picker are skipped. The Compose scene hosts
  the icon in an `AndroidViewHolder` the size of the icon (230 px on a Pixel 8
  Pro), so the icon and the holder get `clipChildren = false`, put back when
  the ring is removed.
- Centred on the icon, not on the sensor's coordinates: SystemUI stands the
  icon on the sensor (measured: icon centre 673,2264, 230 px; sensor
  `SensorLocationInternal` 672,2261, radius 115) and moves it for burn-in on
  the always-on display, which the visualizer then follows.
- Minimal icon: the circle (`bgView`) fades through `View.setTransitionAlpha`
  and the glyph (`iconView`) shrinks through `View.setAnimationMatrix`, two
  properties SystemUI's binder never sets, so nothing it animates (alpha,
  scale, translation) is overwritten; both are reset when playback stops, an
  unlock step starts, the ring is removed or it faults.
- Charging effects (same view, `ChargeEffects`): battery from the sticky
  `ACTION_BATTERY_CHANGED` (`plugged` 1 AC, 2 USB, 4 wireless, 8 dock;
  hidden extras `max_charging_current` in µA and `max_charging_voltage` in
  µV, 0 read as 5 V as SystemUI does), live current from
  `BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE` (steadier; falls back to
  `CURRENT_NOW` where the device keeps no average) once a second only while an
  awake lock screen shows a charge (SystemUI's own line already tells the
  percentage and time to full, so they are not read). USB mode from the sticky hidden broadcast
  `android.hardware.usb.action.USB_STATE` (`connected` and function flags
  `mtp`, `ptp`, `rndis`, `ncm`, `midi`, `uvc`). SystemUI holds `MANAGE_USB`,
  so `UsbManager.getPorts()` / `UsbPort.getStatus()` give the data and power
  roles, `getComplianceWarnings()` and `getContaminantDetectionStatus()` (3 is
  detected), and `UsbManager.getUsbBandwidthMbps()` the negotiated speed; all
  read by reflection, all optional. Nothing is ever set. Tested on device with
  `dumpsys battery unplug`, `set ac 1`, `set wireless 1` and `reset`.
- Charging power, three numbers (2026-12-23): MEASURED on a Pixel 8 Pro on USB
  at 62 %, the two `max_charging_*` extras give 5.0 V at 3.0 A, 15.0 W, and
  never moved; `CURRENT_AVERAGE` times `EXTRA_VOLTAGE` gives about 8.6 W, what
  the battery gets. So the first is shown only as the charger's limit, by name,
  and the peak is kept from the second (`ChargePeak`), leaving out the first
  20 s after a plug-in, when the average still holds the discharge.
- Charge line (`IndicationLine`, `CP4A.261205.008.B2`): the bottom area is
  `keyguard.ui.view.KeyguardIndicationArea`, a vertical `LinearLayout` built in
  code (`<init>(Context)`) with two `statusbar.phone.KeyguardIndicationTextView`
  (`<init>(Context, AttributeSet)`): `keyguard_indication_text` (gravity
  CENTER, live region polite, `setTextAppearance(TextAppearance.Keyguard.BottomArea)`,
  side padding) and `keyguard_indication_text_bottom` (alpha 0.8, GONE).
  `KeyguardIndicationController.mInitialTextColorState` is the theme attribute
  `wallpaperTextColor`; `switchIndication`'s end listener applies the style
  `.DoubleShadow` when an indication's colour has luminance over 0.5.
  `KeyguardIndicationAreaBinder` sets the text size in px on both lines.
  The module adds a third such view at index 0 (tag
  `pixel_lock_screen_evolved_indication_line`), styled the same way, and calls
  `switchIndication(CharSequence, KeyguardIndication, <synthetic lambda>)`,
  found by name and shape, with null indication and null callback (both
  null-checked there: out 216 ms, in 166 ms delay + 833 ms alpha / 1000 ms
  rise). When SystemUI rebinds a new area the line follows on the old view's
  detach. Measured on device: awake, SystemUI shows its text in
  `keyguard_indication_text_bottom` (min height 144 px, gravity CENTER, so the
  text sits 44 px down) with the first line GONE; on AOD the first line (56 px)
  shows it and the bottom one is GONE. The module's line gets a negative bottom
  margin of the visible stock line's `totalPaddingTop - paddingTop`, so the gap
  is 56 px top to top both ways. The line's switch is the module's own,
  mirrored from `switchIndication` (out: alpha 216 ms `PathInterpolator(0,0,0.5,1)`,
  Y 0 to -40 dp 1000 ms; in: Y +40 dp to 0 1000 ms, alpha after 166 ms over
  833 ms), with `com.android.app.animation.Interpolators.EMPHASIZED` and
  `LINEAR_OUT_SLOW_IN` read from SystemUI and the distance from dimen
  `keyguard_indication_y_translation` (40 dp).
- Battery protection (`CP4A.261205.008.B2`): `PowerUtils.isChargeLimitEnabledForUser`
  is secure `charge_optimization_mode == 1`; `BatteryControllerImplGoogle.isBatteryDefenderMode`
  is `CHARGING_STATUS == 4` and (limit off, or level >= 80);
  `BatteryInfoBroadcast` reads `android.os.extra.CHARGING_STATUS` from
  `ACTION_BATTERY_CHANGED`. `dumpsys battery` shows it as "Charging state"
  (HAL `BatteryChargingState`: 1 normal, 2 too cold, 3 too hot, 4 long life,
  5 adaptive) beside "Charging policy" (2 long life with the limit on). Adaptive
  Charging's own stage comes from the vendor `IGoogleBattery` HAL, which the
  module does not touch. `dumpsys battery set` cannot fake the charging state,
  but root can send SystemUI alone a battery broadcast that does (below). Temperature from the battery broadcast's
  `temperature` (tenths of a degree). Verified on device with `dumpsys battery set usb 1`, `set status 2`
  and `reset`: line above "70% • Charging", white with shadow, on AOD too,
  gone when unplugged.
- Burn-in: SystemUI translates `DeviceEntryIconView` for burn-in on the
  always-on display, and the ring, its child, moves with it. On top, while it
  draws on the always-on display, the ring turns (±3.5°) and scales (±1 dp)
  its canvas, or slides rows (±3 dp), by `AodBurnIn`'s fixed per-minute walk,
  redrawing once at each minute's turn (`postDelayed` to the next minute).
  Verified on device: two AOD captures across a minute boundary differ.
- Cost when off: the ring registers one `ContentObserver` on
  `Settings.Secure.CONTENT_URI` (descendants, filtered by name prefix) and
  nothing else; the playback callback and display listener are registered
  only while the visualizer or charging effects are on, and the audio service
  is asked `isMusicActive` only while the visualizer is.
- Measured cost (Pixel 8 Pro, CP4A.261105.040.A1, 2026-12-02): installing
  the patch 0.5–0.8 ms; attaching the view 3.0–3.2 ms (9.7–11.2 before the
  optimization); visualizer on, music playing, about +40 ms/s on SystemUI's
  main thread over an idle lock screen that already draws about 124 frames a
  second. Method and full tables: docs/lock-icon-effects.md.
- Unlock steps: `FingerprintManager$FingerprintServiceReceiver` and
  `FaceManager$FaceServiceReceiver` (framework binder stubs, so names hold)
  `onAcquired(int,int)`, `onAuthenticationSucceeded(…, int, boolean)`,
  `onAuthenticationFailed()`, `onError(int,int)` (7 and 9 are the lockouts).
  Only SystemUI's own keyguard authentication reaches these receivers in
  SystemUI's process; they run on binder threads.
- Audio: `PlaybackCapture` (since 2026-12-23; see the section of that date), an
  `AudioPolicy` loopback, not `android.media.audiofx.Visualizer`.
  Verified on device: no privacy indicator and no recording activity while it
  captures. Capture starts from a draw on an awake display and stops on doze
  (`Display.getState() != STATE_ON`, heard through `DisplayListener`), on
  pause (`AudioPlaybackCallback` then `isMusicActive`, asked again 800 ms
  later; measured 0.8 s from pause to stop), on detach, or after 1 s without a
  draw.

## Double tap to turn off screen

Read off `CP3A.261005.005`; design and test record in
[docs/double-tap-to-sleep.md](docs/double-tap-to-sleep.md).

- `keyguard.ui.composable.LockscreenTouchHandlingKt.LockscreenTouchHandling`:
  a `Box` around the lock screen's elements whose `pointerInput` runs
  `detectTapGestures`; its `onDoubleTap` asks `FalsingManager.isFalseDoubleTap()`
  and calls `KeyguardTouchHandlingInteractor.onDoubleClick()`.
  `ConnectedDisplayConstraintLayoutKeyguardPresentation` calls it too.
- `KeyguardTouchHandlingInteractor.onDoubleClick()` reads field
  `isDoubleTapHandlingEnabled` (`ReadonlyStateFlow`; `$$delegate_0` is a
  `StateFlowImpl`, which keeps `setValue(Object)`): true logs "going to sleep
  due to double tap" and calls `PowerManager.goToSleep(uptimeMillis)`; false
  calls `PulsingGestureListener.onDoubleTapEvent()`. The constructor builds the
  flow as `flowOf(false).stateIn(...)`. `KeyguardTouchHandlingViewModel`
  hydrates it into `isDoubleTapHandlingEnabled$delegate`, whose getter nothing
  calls. The interactor keeps its `context` field.
- The tap callbacks are
  `LockscreenTouchHandlingKt$LockscreenTouchHandling$3$1$$ExternalSyntheticLambda0`
  (`invoke(Object)`, field `$r8$classId`, read off the packed-switch: 0 double
  tap, which ignores its `Offset` and calls `onDoubleClick`; 1 long press; the
  default (2) tap, which calls `onClick(x, y)`). `Offset.packedValue`
  packs x in the high 32 bits and y in the low 32, as float bits.
- Screen-off reveal: `LightRevealScrimRepository` picks the effect from the
  last wake: `PowerButtonReveal` after a power button wake (a circle from the
  button), `CircleReveal` after an AOD tap (around that old point), else
  `LiftReveal`. Each has `setRevealAmountOnScrim(float, LightRevealScrim)`;
  `LightRevealScrim.setRevealGradientBounds(4 floats)` and
  `setRevealGradientEndColorAlpha(float)`. `statusbar.CircleReveal` keeps its
  fields and `setRevealAmountOnScrim`, but has no constructor.
- CP4A.261105.040.A1 adds `statusbar.DoubleTapReveal` (field `delegate`, a
  `CircleReveal` around the tap) for the double tap's screen off. Its
  `setRevealAmountOnScrim` calls the delegate's, then sets
  `LightRevealScrim.startColorAlpha` (the circle's centre) to
  `clamp((0.5 - amount) / 0.4, 0, 1)`: opaque once the screen is dark. Only it
  and the fold effects (`LinearLightRevealEffect`,
  `LinearSideLightRevealEffect`) write that field. `LiftReveal`,
  `PowerButtonReveal` and `CircleReveal` never do, so the next wake by the
  power button, a lift or an AOD tap left the scrim black behind the whole lock
  screen and its notifications. `SleepReveal` sets it back to 0 after each of
  those three effects' steps. Found by a dexdump of SystemUIGoogle.apk;
  verified on device by a double tap to sleep, then a wake.
- Located by DexKit when the name misses (`HostContracts.locators`, checked
  on device with deliberately misspelled names on CP4A.261105.040.A1): the tap
  callbacks by field `f$0` and an `invoke` calling `Float.intBitsToFloat`.
- AOD tap to wake: `shade.PulsingGestureListener.onSingleTapUp(float, float)`
  needs `isDozing`, `singleTapEnabled`, not docked, `!isProximityNear()` and
  `!isFalseTap(int)`, then sets `_lastDozeTapToWakePosition` and calls
  `wakeUpIfDozing(..., "PULSING_SINGLE_TAP")`. It logs each condition to the
  `ShadeLog` buffer (`dumpsys activity service
  com.android.systemui/.SystemUIService logbuffer ShadeLog`).
  `classifier.BrightLineFalsingManager.isFalseTap(int)` is behind
  `FalsingManagerProxy`.
- Settings: `com.google.android.settings.gestures
  .DoubleTapScreenToSleepPreferenceController` (key
  `gesture_double_tap_screen_to_sleep`) over secure `double_tap_to_sleep`
  (`pkg:android default:1`); `getAvailabilityStatus` returns 3
  (`UNSUPPORTED_ON_DEVICE`). `config_supportDoubleTapSleep` is false in
  `framework-res.apk` but true at run time (a Pixel overlay), so it says nothing
  about the flag. Nothing in SystemUI, Pixel Launcher, `services.jar` or
  `framework.jar` reads the setting.

## Lock screen spacing

With the large clock the rows are 40dp apart from ink to ink. Measured on a
Pixel 8 Pro: the status bar is 151px tall and its icons end 19dp above its
bottom; a date line's capitals start 16dp below its top; the smartspace card's
first line starts 38dp below its top. `LockScreenInsets` subtracts these.

## Lock screen previews of another wallpaper

Wallpaper & style asks SystemUI for lock screen previews through
`KeyguardRemotePreviewManager.preview(Bundle)`. The request's keys are read in
`KeyguardPreviewRepository.<init>`: `host_token`, `width`, `height`,
`highlight_quick_affordances`, `display_id`, `hide_clock`, `wallpaper_colors`
and `clock_id`. The picker draws the wallpaper itself behind the preview, so
`wallpaper_colors` is all SystemUI hears of it: null in the lock screen tab's
preview of the wallpaper already set, and the photo's `WallpaperColors` in the
preview shown while a new photo is looked at before it is set.

```
KeyguardPreviewRenderer
  Context context
  KeyguardPreviewViewModel previewViewModel
  static Object access$updateClockAppearance(KeyguardPreviewRenderer, ClockController, Resources, Continuation)
KeyguardPreviewViewModel
  KeyguardPreviewInteractor interactor
KeyguardPreviewInteractor
  KeyguardPreviewRepository repository
KeyguardPreviewRepository
  WallpaperColors wallpaperColors
```

`access$updateClockAppearance` runs for each preview's clock as it is set up,
holding the renderer and the clock's `ClockController` proxy.
`host/KeyguardPreviewWallpapers.kt` hooks it, and a preview whose colours are
set and differ from `WallpaperManager.getWallpaperColors(FLAG_LOCK)` (or
`FLAG_SYSTEM`) gets no depth layer: before, the current photo's subject showed
over the new photo's time.

## Wallpaper layers on SystemUI's own surface (`CP4A.261205.008.B2`)

**Move wallpaper layers** draws on the surface `ImageWallpaper$CanvasEngine`
draws the lock screen photo on (`mSurfaceHolder`, already a contract of the
wallpaper feed), from a thread of the module's, and only while the tilt has
the layers away from rest; nothing of the engine is hooked or called. The
engine draws with `Surface.lockHardwareCanvas`, or the hidden
`lockHardwareWideColorGamutCanvas` for a wide gamut photo, which the module
reaches by reflection on the framework's `Surface` (no host symbol) and falls
back to sRGB without. Should both lock the surface at once, the second gets
`IllegalStateException`: the module skips its frame; the engine, which catches
it and logs, would skip a redraw of the photo at rest, which the next tilt
frame draws over. Checked on the device: layers drawn and the clock's cut-out
following them under a faked tilt, no exception in logcat.

**Move on home screen too** adds one hook to the feed:
`WallpaperService$Engine.onVisibilityChanged(boolean)` (framework, not a host
symbol; `ImageWallpaper$CanvasEngine` does not override it), after, for the
tracked lock screen engine only, to re-read `Engine.isVisible()`. The engine's
`getWallpaperFlags()` tells shared (`FLAG_SYSTEM` set) from lock only. The
keyguard is read with public `KeyguardManager.isKeyguardLocked` and
`PowerManager.isInteractive`; no `KeyguardStateController` is touched.

## Depth effect model

The subject is found by BiRefNet_lite (fixed 1x3x1024x1024 input, ImageNet
mean and deviation, logits out) on ONNX Runtime 1.29 in the module's own app.
Measured on a Pixel 8 Pro with a 575 by 1024 photo, the phone warm from the
runs before:

| Model | Graph optimisation | Time | Peak RSS |
|---|---|---|---|
| BiRefNet_lite, own export (shipped) | all | 11-17 s | 2.25 GB |
| BiRefNet_lite, onnx-community fp16 | basic | 32-39 s | 5.9-6.5 GB |
| BiRefNet_lite, onnx-community fp32 | all | 25 s | 6.3 GB |
| RMBG-1.4 fp32 | all | 10-12 s | 0.94 GB |
| RMBG-1.4 int8 (dynamic) | all | 4-9 s | 0.96 GB |

onnx-community's export writes each deformable convolution (torchvision's
`deform_conv2d`, in the decoder's `ASPPDeformable`) as `GatherND` and
`ScatterND` sampling at full resolution; every run of it made the low memory
killer end background apps. ONNX has had `DeformConv` since opset 19, and ONNX
Runtime's CPU provider implements it (1.29 included), so
`scripts/export_subject_model.py` exports the op directly. On a desktop CPU the
two exports took 5.0 s and 2.3 GB against 13.0 s and 7.7 GB, and the own export
matched PyTorch exactly where onnx-community's differed by 0.015 on average.

The own export stores weights in half precision with a `Cast` to float before
each, which ONNX Runtime folds as the session loads: 91 MB, under GitHub's
file limit, differing from full precision by 0.00005. Computing in float16
instead is worse on ARM: the fp16 export fails with extended optimisation
(ONNX Runtime fuses GELUs into `com.microsoft.Gelu`, which has no float16 CPU
kernel), and at basic optimisation its mask differed by 5/255 and had a hole
at an earring. Dynamic int8 quantisation of `MatMul` made the file larger and
the mask worse (0.025). Running the model below 1024 does not work: it was
trained at 1024, and at 768 it took in the floor behind the subject and at 512
lost the hair and horns. RMBG-1.4 kept much of the photo's lit floor as subject
and left a haze beside thin shapes.

## Depth effect through the light reveal

Waking from the always-on display, `LightRevealScrim` (id `light_reveal_scrim`
in the notification shade window) reveals the photo from a point outward as
`revealAmount` goes from 0 to 1, in step with the clock's doze fraction going
from 1 to 0. Its `onDraw`:

```
if (revealGradientWidth <= 0 || revealGradientHeight <= 0 || revealAmount == 0) {
    if (revealAmount < 1) canvas.drawColor(revealGradientEndColor)
    return
}
if (startColorAlpha > 0) canvas.drawColor(getColorWithAlpha(startColorAlpha, revealGradientEndColor))
shaderGradientMatrix.setScale(revealGradientWidth, revealGradientHeight, 0, 0)
shaderGradientMatrix.postTranslate(revealGradientCenter.x, revealGradientCenter.y)
gradientPaint.shader.setLocalMatrix(shaderGradientMatrix)
canvas.drawRect(0, 0, width, height, gradientPaint)
```

`gradientPaint` is a two-stop `RadialGradient` ending in white, `SRC_OVER`,
under a `MULTIPLY` filter of `revealGradientEndColor` (black).

The depth layer used to fade by `1 - revealAmount`, so the time showed through
the subject until the reveal finished. `KeyguardScrims.darkenAsRevealed` now
repeats that `onDraw` over the subject in the scrim's coordinates with
`SRC_ATOP`. It only darkens the subject when the layer view is in its own
hardware layer, set only while the reveal runs (the layer is as big as the
photo). Drawn straight on the window, `SRC_ATOP` darkened the time behind the
subject too; inside a `Canvas.saveLayer` around the subject it darkened
nothing on screen, whether the scrim's `RenderNode` was drawn or its paint.

Since Android 17 QPR1 none of that is needed: the subject is no longer a copy
drawn over the time but its shape erased (`DST_OUT`) from the face, drawn as
one hardware layer while it erases (`host/DepthLayer.kt`). The photo itself
then shows through, so the reveal scrim, the lock screen's dimming and the
always-on wallpaper cover it as they cover the photo, and `KeyguardScrims` was
removed. The copy had a worse flaw on the composed lock screen: the scene fades
the clock per drawn element rather than as a group, so a half-faded copy let
the digits show through as the display woke or a screen saver ended.

Erasing whole while the scrim was dark showed the subject as holes in the time
over the black; erasing by the doze fraction instead could not follow the
scrim either, since on `CP4A.261105.040.A1` the doze jumps to 1 the moment the
screen goes off while the scrim takes about 400 ms to darken (so the time came
in front in one frame). Since 2026-11-28 the depth layer reads the scrim as the
always-on wallpaper does (`host/ScrimReveal.kt`, the scrim of the face's own
window): none erased while `revealAmount` is 0, all of it at 1, and between,
the subject drawn into a `saveLayer` composited `DST_OUT`, less the scrim's
darkness drawn `DST_OUT` (`ScrimReveal.drawDarkness`), so the time is cut only
where the photo shows. The darkness is drawn as the scrim's own `onDraw` lays
it: `startColorAlpha` flat, then the gradient shader through the gradient
paint's own colour filter. The shader alone is not the darkness: the filter
multiplies it by `revealGradientEndColorAlpha`, and without it the time was
cut over black for most of a wake. Painted as a strip on the scrim and set
beside the photo in a screen recording, the darkness drawn so matched the
photo's own light within 0.03 once the lock screen's constant 20% dim was
taken out (2026-11-28). The scrim fills its window from the origin, so its
pixels are taken as the window's; read through `ViewBounds.toWindow` (the
Compose holder path), the darkness landed elsewhere and the cut led the photo.

The cut's layer is put down with its alpha doubled (a colour matrix on the
layer's paint): the time is seen over the subject only where the photo is
under half up. Cut in step with the photo's light, white digits lingered at
half strength over the dark subject for some 130 ms of each wake. Checked
frame by frame on screen recordings (2026-11-28) with the reveal amount drawn
into each frame: for a wake key (`LiftReveal`) and the power button
(`PowerButtonReveal`), waking, the time is whole while the photo is dark and
the subject cuts it within three frames of the photo showing; going to sleep,
the subject stays in front while the photo dims and the time comes back over
about four frames as it goes dark. The depth layer redraws on every frame of a
reveal and stops when it ends (none at rest, logged on the device). Where the
always-on wallpaper patch is off, the doze times it (`AodClockMotion`). The
always-on wallpaper still keeps itself by the shader alone (`DST_IN`), as
before.

## Depth effect notification

The module's app has no activity, so it cannot be granted `POST_NOTIFICATIONS`;
SystemUI posts the notification instead (`host/DepthProgressNotice.kt`), in a
channel of its own that appears under System UI's notification settings. Its
text is read from the module's resources through
`PackageManager.getResourcesForApplication`, and its small icon is
`Icon.createWithResource(modulePackage, R.drawable.ic_notification_depth)`.
The channel is `IMPORTANCE_DEFAULT` with no sound or vibration, so the icon
shows in the status bar without a heads-up; `IMPORTANCE_LOW` would count as
silent, which Pixel hides from the status bar by default.

## Wallpaper on the always-on display

SystemUI has its own dimmed wallpaper for the always-on display.
`WallpaperRepositoryImpl.wallpaperSupportsAmbientMode` is true when the secure
settings `doze_always_on` and `doze_always_on_wallpaper_enabled` are both 1 and
the device supports it: SystemUI's integer `config_dozeSupportsAodWallpaperOverride`
(0x7f0b0027: 0 no, 1 yes, -1 on a Pixel 8 Pro, meaning ask the framework), then
the framework's bool `config_dozeSupportsAodWallpaper` (0x01110163, false on a
Pixel 8 Pro). `DozeScreenBrightness`, `KeyguardViewMediator`,
`LightRevealScrimRepositoryImpl`, `LightRevealScrimInteractor`,
`NotificationShadeDepthController` and `WindowRootViewModel` follow that flow.
Neither `framework.jar` nor `services.jar` reads the framework bool, so only
SystemUI decides.

Setting `doze_always_on_wallpaper_enabled` to 1 alone left the always-on display
black. Hooking `Resources.getBoolean(int)` to answer true for
`config_dozeSupportsAodWallpaper` made SystemUI keep the wallpaper, blurred and
dimmed, but gave no say over its brightness, colour or burn-in, so the module
does not use it.

Where the device supports it (`host/StockAodWallpaper.kt`, looked up by
resource name: on a Pixel 11 Pro, `CP4A.261205.008.B2`, the override is
`0x7f0b0028` -1 and the framework bool `0x01110179` is false in framework-res
but overlaid true), Color is SystemUI's own and the module leaves it alone.
With SystemUI's own on, `LightRevealScrim` stays at alpha 0.4 while dozing and
the module's layer drawn on it showed the blur through its dots (checked on
the 11 Pro, 2026-12-07), so SystemUI (`AodWallpaperSetting.keepStockInStep`,
on every change of the module's settings) turns `doze_always_on_wallpaper_enabled`
on only for Color and off for every other style; the scrim then goes dark at
alpha 1 as on a Pixel 8 Pro. A device that never chose here reads the page's
switch from that setting, and nothing is written until it does. Elsewhere
Color is blurred by the module: a `RenderNode` with
`RenderEffect.createBlurEffect` (20 dp, clamped edges) around the shader's
fill, Color's light times 2.5, matched by eye and mean level to the 11 Pro's own.

With one of Google's clocks no `ClockControllerAdapter` is tracked, so the
layer starts its settings from the scrim's first draw and reads the doze as
`!PowerManager.isInteractive`; the display's state is no use there, as it
turns to `DOZE` only once the scrim has finished darkening.

Instead `host/KeyguardAodWallpaper.kt` keeps a copy of the lock screen photo
(half the screen's size, `Bitmap.Config.HARDWARE`, about 5MB) and draws after
`LightRevealScrim.onDraw`. The reveal scrim sits above the real wallpaper and
below the composed lock-screen elements, so the clock, smartspace and unlock
affordances stay above the custom wallpaper. Adding a child beside the Compose
root no longer works on Android 17 QPR1: Compose draws its opaque AOD surface
over that child, while `AndroidViewsHandler` only draws registered interop
views. How far in it is (`aodProgress`) is how dark the scrim is
(`1 - revealAmount`), once the clock dozes or the wallpaper was showing; not the
doze fraction, which on `CP4A.261105.040.A1` jumps to 1 the moment the screen
goes off (logged: doze 1.0 from the first frame while `revealAmount` eases from
1 to 0 over ~470 ms), so following it blinked the finished, opaque dots over the
lock screen, and drops to 0 at once on a fingerprint unlock. The layer is then kept only where
the scrim is dark, by drawing the scrim's own `gradientPaint` over it with
`DST_IN` after `onDraw` has placed it, so it leaves in the reveal's shape (the
ripple from the sensor, a tap's circle, the lift). Read on `CP4A.261105.040.A1`
from `onDraw`'s bytecode: with `revealGradientWidth` or `revealGradientHeight`
at 0, or `revealAmount` 0, the scrim is dark all over; otherwise it draws
`startColorAlpha` and then `gradientPaint` over the whole view. All four fields
are optional contracts; without them the layer fades with the doze as before.
It uses one AGSL
`RuntimeShader`: the photo, through a `BitmapShader` placed as
`WallpaperPlacement` places the wallpaper, multiplied by the brightness, made
grey, or sampled at each dot cell's middle (5dp) to light a disc whose radius
is 0.36 of the cell times
`smoothstep(0.3, 0.95, lightness)`, times the depth cut-out's alpha there when
the depth effect has one (`KeyguardDepthEffect.addSubjectListener`, copied to
the GPU at the same half size). Every minute the photo drifts on a 3dp circle
and the dot grid moves 7px across and 4px down within its cell, both prime to
its 15px, so every offset comes round; between two minutes 6.4% of lit dot
pixels stayed lit. On a Pixel 8 Pro, with brightness 25%, dots lit 11.7% of
pixels (mean level 8 of 255), and 8.4% with the subject alone (6 of 255); a
3.5dp cell and `smoothstep(0.18, 0.85)` had lit 42.6% (27 of 255). Colour and
grey light every pixel.

The photo is drawn once as SystemUI starts, often before the style setting is
read, and not again until it changes, so its copy is always kept. While
charging, turning the screen off with the power key starts the clock
screensaver, not the always-on display; `KEYCODE_SLEEP` dozes.

Over the always-on wallpaper the depth layer is not darkened by the light reveal
scrim, whose black it hides, and only fades with the doze. BiRefNet_lite leaves
alpha of a few percent across a wide area around the subject, which showed as a
box around the time wherever what lay beneath differed from the photo, so
`DepthCutout.cutOut` drops mask alpha up to 26 of 255 and stretches the rest.

The lock screen photo and its placement come from `host/LockWallpaperFeed.kt`,
which hooks `ImageWallpaper$CanvasEngine.drawFrameOnCanvas`, `onOffsetsChanged`
and `WallpaperService$Engine.onZoomChanged` once for the depth effect and the
always-on wallpaper. The options are rows of `host/PickerLockScreenOptions.kt`,
switches over `pixel_lock_screen_evolved_aod_wallpaper`, `..._aod_dots` and
`..._aod_black_and_white`, and a `SeekBar` over
`pixel_lock_screen_evolved_aod_wallpaper_brightness` (percent, 5 to 60, 25
until set), written once let go. A row that only matters while another option
is on is faded to 0.38 and disabled until it is. The picker process holds the
module's code until it is killed, so it has to be restarted with SystemUI after
installing a new build.

## Minute roll

`IosTimeView` lays the time out as a path per character. When `setText` changes
the text while the view is shown, `IosDigitTransition` lines the old and new
texts up from their right ends, and over 600ms (`PathInterpolator(0.2, 0, 0, 1)`)
each changed digit rises by 45% of the numerals' height and fades by 55% of the
way, while the new digit comes up from below, fading in from 15%. The face's
layout clips the time to its box, so the digits roll out of and into it. On the always-on display
the roll ran at about 30 frames a second. The depth layer holds its answer on
whether the subject may stand in front of the time while `ClockFace.isChanging`.

## Always-on display outline

`ClockAnimations.doze(fraction)` is passed on to faces implementing
`DozingClockFace`. The iOS time lays itself out as one `Path`
(`Paint.getTextPath` for the digits, stretched by a `Matrix`, plus the colon's
circles) and fades from filling it to an outline as the fraction rises. Roboto
Flex and Inter build glyphs from overlapping contours (the 4's bar crosses its
stem), so a plain stroke drew lines inside the digits. `Path.op(UNION)` with an
empty path returned the path unchanged. The outline is instead stroked at twice
its width in a layer and the filled path erased from it (`DST_OUT`), leaving
the outer half of the stroke.

## Font

The iOS clock is set in the font of SystemUI's default clock, the first in the
picker's list: `DefaultClockProvider` loads it as
`Typeface.create("google-sans-flex-clock", NORMAL)`, a `new-named-family` in
`/product/etc/fonts_customization.xml` (`GoogleSansFlexClock-Regular.ttf`, then
`GoogleSansClock-Regular.ttf`). `GSFAxes` declares `wght` 1-1000 (400),
`wdth` 25-151 (100), `slnt` -10-0, `ROND` 0-100, `GRAD` 0-100, `opsz` 6-144
and `ITAL`. `FlexClockController.BASE_PRESETS` are the seven width stops (with
`ROND` 0 and `slnt` 0), and `FontTextStyleImpl` sets the feature settings
`pnum`: without it the font draws its tabular figures, a different design (the
6 and 9 lose their curl). The iOS time is never stretched: a size is a text
size: the smallest draws numerals as tall as the stock large clock (393 px
drawn on the Pixel 8 Pro; the lock screen scene draws both clocks at about 0.88
of their laid-out size), and none draws the widest time of the chosen stop and
hour format past 96% of the screen's width. Measured drawn heights against
the stock 393 px: narrowest stop 99% to 113%, `wdth` 55 99% to 110%, `wdth`
80 (capped) 82% to 97%. With proportional figures the
widest 12-hour time fits at the stock height only from `wght` 600 / `wdth` 80
narrower; wider stops cap below it.

The other module clocks use Roboto Flex (`/system/fonts/RobotoFlex-Regular.ttf`, family `roboto-flex`), which has
the registered axes `wght` 100-1000 and `wdth` 25-151 and the parametric axes
`XTRA` 323-603 (counter width), `XOPQ` 27-175 (vertical stroke), `YOPQ` 25-135
(horizontal stroke) and `YTFI` 560-788 (figure height). Larger sizes move from
`wght 600` to `wght 700`, so strokes stay even, and the chosen width sets `wdth`
from 50 to 150; the time is set as large as the height and the screen width
allow, and is stretched vertically by at most 1.6 for the rest. Past that a
stretched diagonal (the stem of a 7) reads clearly thinner than a bar. `YOPQ`
is divided by the stretch so horizontal strokes keep their weight.

Android sets `opsz` from the text size when a variation leaves it out, so the
stroke would change with size. The module always sets it.

`Paint.setFontVariationSettings` (and `TextView`'s) returns early when given
the settings it last applied, even after `setTypeface` replaced the derived
typeface they were applied to, so the time view clears them before setting
them again. Otherwise every relayout after the first draws the font's default
instance.

R8 rewrites string literals naming `kotlin.*` classes in the release build, so
methods taking a `Continuation` are found by name and parameter count instead.

## Clock position (`CP3A.261005.005`)

No new hooks in SystemUI. The large face's existing pin
(`ClockFacePlacement.pinComposedTop`) takes its awake top from
`ClockLayout`; `docs/clock-position.md` describes the model.

- The fingerprint sensor is read from the framework, not SystemUI:
  `FingerprintManager.getSensorPropertiesInternal()` (hidden, readable by
  SystemUI) → `FingerprintSensorPropertiesInternal.isAnyUdfpsType()` /
  `getLocation()` → `SensorLocationInternal.sensorLocationY` /
  `sensorRadius`, in natural pixels at the largest display mode. The SDK 37
  stubs no longer carry `FingerprintManager`, so it is fetched by the service
  name `"fingerprint"`. On the Pixel 8 Pro `AuthController` dumps
  `udfpsBounds=Rect(557, 2146 - 787, 2376)` at 1344×2992, matching
  `y − radius`.
- In Wallpaper & style, `ClockFloatingSheetBinder$bind$13$1` also captures
  `$viewModel` (the `ClockPickerViewModel`), `$colorUpdateViewModel` and
  `$lifecycleOwner`; the last two colour the position switch through
  `SwitchColorBinder.bind`. Which clock the sheet previews is
  `ClockPickerViewModel.overridingClock` (a `StateFlowImpl` of
  `ClockMetadataModel`, null until a clock is tapped) → `clockId`.
- `ClockPickerViewModel$isClockAxisStyleEdited$1` compares the chosen
  `IndexedStyle`'s style with the stored one, null-safe; for a clock without
  `AxisPresetConfig`, the stored side is null, so choosing any preset there
  enables Apply, and the picker carries its axes to the preview
  (`onFontAxesChanged`) and to `applySettings`.
- The width preset slider's rebinding (`ClockFloatingSheetBinder$bind$13$1$12$1.emit`)
  is no longer hooked: it only fires for clocks with width presets.
- The Size tab's switch row (`layout/floating_sheet_clock_size_content`:
  `clock_style_clock_size_title`, `_description`, `_switch`, constrained to
  each other) is inflated again for the position switch, with new ids and its
  constraint fields re-pointed.
- Position tab: `ClockFloatingSheetBinder$bind$13$1` captures `$tabAdapter`
  (`FloatingToolbarTabAdapter`, `submitList(List)`) and `$viewModel`.
  `FloatingToolbarTabViewModel(Icon, String text, boolean isSelected,
  Function0 onClick)`; `Icon$Loaded(Drawable, Text$Loaded)`. The selected tab
  is `ClockPickerViewModel._selectedTab`; `ClockFloatingSheetBinder$bind$13$1$2$4`
  shows `$clockStyleContent`, `$clockColorContent` or `$clockSizeContent` by it
  and animates the sheet to the matching recorded height. Tab clicks are
  `ClockPickerViewModel$tabs$1$1.invoke`, an R8-merged lambda keyed by
  `$r8$classId` (2 Size, 3 Color, 4 Style here; 0 and 1 are unrelated).
  Located by DexKit when the name misses, all checked on device on
  CP4A.261105.040.A1 with deliberately misspelled names: this one by exactly the
  fields `$r8$classId` and `this$0` and an `invoke` calling
  `StateFlowImpl.updateState` (`$toOption$2$1` has the same shape plus more
  fields); `$isClockAxisStyleEdited$1` by exactly `L$0`, `L$1`, `label` and an
  `invokeSuspend` calling `AxisPresetConfig$IndexedStyle.getStyle`;
  `$clockStyleOptions$1` by its `$context` and `$resources`. A
  drawable in the module's own resources cannot be loaded in the picker
  (package visibility: `Icon.loadDrawable` answers null), so the tab icon is
  drawn in code.
- The adapter's diff (`AsyncListDiffer$1$1`) matches tabs by `text` and
  compares `text`, `isSelected` and `icon.equals`, never `onClick`; a tab view
  keeps the click of the list that last bound it. The Size tab's view therefore
  still holds the picker's own click while Position is open, from whichever
  earlier list bound it; it selects Size, which is selected already, so
  nothing is emitted. The module remembers every click the picker's lists
  carried and closes Position when one runs with Size still selected. (Before,
  only the newest list's clicks counted: a tap on Size from Position did
  nothing.)
- The tab list's animator (`TabItemAnimator`, a `DefaultItemAnimator`) only
  animates a selection (payloads 3024/1114 from `getChangePayload`). Adding or
  removing the Position tab through it left the removed tab's view in the
  `RecyclerView`, drawn over its neighbours and taking their taps. R8 inlined
  `RecyclerView.getAdapter/getItemAnimator/setItemAnimator`; the fields
  `mAdapter` and `mItemAnimator` and `hasPendingAdapterUpdates()` remain, and
  `DefaultItemAnimator.endAnimations()`. Once a list with another count is laid
  out (`getItemCount` matches, no pending updates), `endAnimations` is called
  before its first draw, which drops the removed view at once.
- The drag hint is a plain `TextView` added to `android:id/content`, placed
  from `lock_preview_card`'s drawn bounds before each draw. The sheet is bound
  before it joins the window (`rootView` is then the sheet itself), so both it
  and the tab list are looked up once the sheet is attached.
- The Size slot's height (`ClockFloatingSheetHeightsViewModel.clockSizeContentHeight`)
  is read when the picker animates the sheet to the slot. Recorded at the next
  layout after the Position rows replaced the size rows, the sheet first grew
  to the old height and then snapped; it is recorded as the rows change.
- A Size tab view can keep the module's Size click after Position closes (the
  diff ignores clicks); that click selects Size itself then.

## Clock width on the composed lock screen (`CP3A.261005.005`)

The large clock element measures the face with `AT_MOST 1248` on a 1344 px
screen (48 px each side), inside `FrameLayout` → `ViewFactoryHolder` →
`AndroidViewsHandler` (none clip), and the scene draws it at about 0.88 of its
laid-out size at rest, so a face that only fills its box ends about 123 px from
each edge. The iOS face measures its column unbounded, in width and height (`IosClockFace.WideFace`)
and centres it back over the holder, which puts it at its start; it cannot rely
on overflowing its own bounds, because the depth effect draws the face as one
hardware layer, which ends there. The scale is the face's drawn height over its
laid-out height ([ClockFacePlacement]), divided by the window root's own drawn
scale (the picker's preview draws the whole lock screen scaled down), handed to
the face only once two frames in a row agree, so a wake's zoom never resizes the
time. The small face gets the scale too (it is never pinned). The scene
caps the small clock at `small_clock_height`:
`ClockRegionElementProvider$SmallClockRegionElement` gives the clock element
`heightIn(min = ClockEventController.smallClockBounds.height, max =
dimensionResource(R.dimen.small_clock_height))` inside a column with the
date/weather row and the cards, so a taller face overflowed upward. The
`dimensionResource(int, Composer, int)` read of that one id
(`com.android.systemui.customization.clocks.R$dimen.small_clock_height`)
answers the module small face's measured height instead (`KeyguardSmallClockBand`);
it runs during composition only. The scene then lowers the whole band by
what it grows, so room added under the small face is lifted back by the same
translation. AOD: the released pin can leave a tall face reaching the
sensor; it is lifted to `LockScreenFloor` while dozing, and scaled about its
top to the screen's text margins (the scene's always-on scale is larger than
its awake one). Clock size on the composed scene: the old
`ClockSizeTransition` hook is gone, so `KeyguardClockSizeMotion` is gated off.
The scene fades the outgoing clock element out (about 6 frames blank for
Google's clock, 9 for this module's) and only then the incoming one in; it
composes the incoming element while its view is detached. Running
`ClockSizeMorph` from there was tried: the carried time only slid into place
after the fade, which read worse than the scene's plain crossfade, so it was
dropped. The small band's height is read from the small face on screen
(`isInNotificationShade`), or measured unbounded while it is still detached,
so the room is right on the first frame.


## Renamed host symbols, located with DexKit (`CP4A.261105.040.A1`)

The November build broke three contracts that were literal names:

- Wallpaper & style renumbered the clock sheet's binding coroutine from
  `ClockFloatingSheetBinder$bind$13$1` to `$bind$16$1` (three lambdas were
  added earlier in the file). Same captured fields.
- SystemUI renamed `KeyguardTouchHandlingInteractor.onDoubleClick()` to
  `onDoubleTap(Float, Float)`; it now receives the tap point itself, and still
  calls `PowerManager.goToSleep` while `isDoubleTapHandlingEnabled` holds.
- `SmartspaceSection` lost all its fields on the composed lock screen. Its
  `keyguardClockViewModel` was only read by the legacy `applyConstraints`
  path, so it is now classed with that path's members and not checked on a
  composed build. Before, its absence turned off the whole smartspace feature.

`HostContracts.locators` gives each fragile name a structural fingerprint
(`Locator`): the nested class holding given fields and methods, or the method
calling a given framework method. When the name misses, `DexLocator` searches
the host APK with DexKit (about 100-200 ms), caches the answer against the
host APK and system build, and `HostSymbols` hands it to the contract check
(reported as resolved, with the name it was located under; reported as a
fallback before 2026-12-03) and to every lookup (`hostClass`, `hostMethod`). A
fingerprint matching nothing or more than one class is left unanswered, so the
feature stays off rather than hooking a guess. Host descriptions record what
was found as `relocated` lines, and `HostCompatibilityTest` applies them.

The module packs native libraries compressed, so Vector's class loader (which
reads `base.apk!/lib`) cannot find `libdexkit.so`; it is loaded by path from
the module's `nativeLibraryDir`.

## Depth effect on Google's clocks, and in previews of a photo not yet set (`CP4A.261105.040.A1`)

```
com.android.systemui.shared.clocks.ClockRegistry
  ClockController createCurrentClock(Context)
com.android.systemui.plugins.keyguard.ui.clocks.ClockController
  ClockFaceController getLargeClock()
  ClockFaceController getSmallClock()
com.android.systemui.plugins.keyguard.ui.clocks.ClockFaceController
  View getView()
```

Both faces get the subject in front: the small one shows beside notifications
(`getSmallClock`, an optional contract; a build without it keeps the large
face only).

`createCurrentClock` builds whichever clock is chosen, this module's or one of
Google's. `host/KeyguardStockClockDepth.kt` reads its result (a result hook,
handed back unchanged) and, for a clock whose `ClockConfig.getId` is not one
of this module's, hands its large face's view to the depth effect as a
`StockClockTarget`: the whole view is the time, its text changes each minute,
and the display's interactive state stands in for the doze fraction. Verified
on the device with `{"clockId":"DEFAULT"}`: the photo's subject is erased from
Google's large clock.

Wallpaper & style (`com.google.android.apps.wallpaper`):

```
com.davemorrissey.labs.subscaleview.SubsamplingScaleImageView
  void setImage(ImageSource)
com.android.wallpaper.picker.preview.ui.WallpaperPreviewActivity
```

Every preview binder (`StaticWallpaperPreviewBinder.setFullResImage`,
`common...StaticPreviewBinder.setFullResImage` and `StaticWallpaperPreviewBinder2`)
hands its photo to `SubsamplingScaleImageView.setImage`, so that one call is
hooked. The view lives in a `SurfaceControlViewHost` whose context holds no
activity, so `host/PickerDepthPreview.kt` asks the picker's own task
(`ActivityManager.getAppTasks`) whether `WallpaperPreviewActivity`, the screen
that previews a photo before it is set, is on top; elsewhere the picker shows
the wallpaper already set. The view is drawn into a 1024 px bitmap once it has
loaded (it draws one flat colour until then) and handed to SystemUI.

The picker cannot bind the module's service: package visibility hides the
module's app from it (`bindService` answers false), and its manifest cannot
be changed. So it sends an explicit broadcast to `com.android.systemui`
(`DepthPreviewBroadcast`) carrying the photo as JPEG, with
`BroadcastOptions.setShareIdentityEnabled(true)`. SystemUI registers the
receiver with `SET_WALLPAPER_COMPONENT` as the sender's required permission
(signature or privileged; the picker holds it) and drops any broadcast whose
`getSentFromPackage()` is not the picker. SystemUI segments the photo with its
own client and erases the subject from the preview's clock, spread over the
whole preview.

## Hot reload and views SystemUI keeps (`CP4A.261105.040.A1`)

Views SystemUI keeps across a hot reload of this module, such as the
smartspace card, kept the replaced code's pre-draw listeners, which placed
them by that code's state: the card stood over the large clock until SystemUI
restarted. `onHotReloading` now retires the replaced code
(`BeforeEachDraw.retire`): its pre-draw listeners take themselves off, its
`SceneFrames` stop, and its secure-setting observers unregister instead of
acting (they had segmented the photo again beside the new code). The new code
finds the card SystemUI already built by its id, `bc_smartspace_view`, when
its large clock is first attached (`ComposedSmartspacePlacement.adopt`).

The date rows needed the same, plus a hand-over: the replaced code had hidden
the row beside a large clock, and the new code, which neither knew it had been
hidden nor followed it (SystemUI does not build its rows again), left the row
hidden under the small clock until SystemUI restarted. Seen on device
(`CP4A.261105.040.A1`): `date_smartspace_view` INVISIBLE with notifications on
the lock screen. Now the replaced code shows the rows it hid as its last act,
before the row's next draw or, if the row was detached when the code was
replaced, as it is next attached (`BeforeEachDraw.follow`'s `onRetired`); the new
code adopts `date_smartspace_view` and `date_smartspace_view_large` by id
alongside the card.

## Small clock at lock, and clock size swaps (`CP4A.261105.040.A1`)

With "show only new notifications" on, locking with the power key showed the
small clock on the always-on display for about a second before the large one.
`KeyguardClockInteractor.dynamicClockSize` combines `isDozing` with
`ActiveNotificationsInteractor.areAnyNotificationsPresent`, and the notifications
the person has already seen leave that list only once the keyguard transition
away from GONE has finished. Logged on device: the status bar state turned
KEYGUARD at t, the doze fraction jumped to 1 at t+43 ms, the small face attached
at t+52 ms, and the large face at t+1269 ms.

A hold that kept the small face transparent for 1.5 s after the status bar
state turned KEYGUARD was tried and removed: the scene keeps the small face
whenever notifications stay on the lock screen, the usual case, so the clock
then reached the always-on display 1.5 s after the rest of it (recorded on
device: date row at lock + 1.0 s, clock at + 1.45 s). Nothing SystemUI exposes
at the lock says whether the list will drop, so the module shows what the scene
chooses at once, as stock does (stock's small clock is on the always-on display
0.4 s after the screen turns off).

The composed scene swaps clock sizes by fading one face out and only then the
other in (see the composed lock screen notes above). Each module face now plays
its own entrance (`ExpressiveClockFace.enter`) when the scene attaches it on an
awake lock screen, so the incoming size moves into place instead of popping in.

## Clock list jumps when a clock is chosen (`CP4A.261105.040.A1`)

Choosing Hyper in Wallpaper & style slid the clock list two clocks past it.
The picker centres the list on the chosen option
(`ClockFloatingSheetBinder$bind$16$1$10$1$1.run` calls
`RecyclerView.smoothScrollBy` by the distance from the list's centre to the
child at `ClockPickerViewModel.previewingClockStyleOptionIndex`). Each option's
click (`ClockPickerViewModel$toOption$2$1.invoke`, R8-merged with the colour
options' clicks on `$r8$classId`) writes the `$index` it captured when the
option was built, which is the stock position, before `PickerClockSection`
regroups the module's clocks. `PickerClockSection` now remembers the order it
returns and, before a clock option's click runs, sets its `$index` to that
clock's shown position (looked up by `ClockMetadataModel.clockId`; a colour
option's `$this_toOption` has none and is left alone). The lambda is found by
its fields `$index` and `$this_toOption` when its name misses
(`HostContracts.locators`).

## Clock sheet tabs: "Position" written twice, and the jump leaving it (`CP4A.261105.040.A1`)

The picker's `TabItemAnimator` never gives back a tab view it animated a
selection change on: each change leaves the view's
`RecyclerView$ViewHolder.mIsRecyclableCount` one higher (logged: `not
recyclable(2)` on Style and Position after a few taps). The picker never
removes a tab, so it never shows. The module removes Position when a Google
clock is previewed; RecyclerView then keeps the removed view as a child
(`removed not recyclable(2)`), and when Position came back it was drawn twice,
a few pixels apart. Before a tab list that adds or removes a tab,
`PickerPositionTab` now takes those marks back (`setIsRecyclable(true)` once
per count; `RecyclerView.getChildViewHolder(View)`).

Leaving Position for Style or Color swapped the Size slot's rows back and
recorded their height while the picker was fading that slot out, which cut the
fade short: the sheet jumped straight to the other tab. `PickerSizeTab` now
waits until the slot is hidden before swapping when another tab is selected.

## Clock rotation (`CP4A.261105.040.A1`)

No new SystemUI members: the large face is turned with `View.setRotation` on
the module's own view, and every reader of where the face is drawn already
goes through its full matrix (`ViewBounds`, `ComposedViewPlacement`). The axis
`PIXEL_LOCK_SCREEN_EVOLVED_ROTATION` rides in the clock setting beside the
position axes. See `docs/clock-position.md`, Rotation.

Wallpaper & style:

- `com.google.android.material.slider.BaseSlider.tickVisibilityMode` (optional,
  Clock position): set to `TICK_VISIBILITY_HIDDEN` (2) on the Rotation slider,
  whose 181 one-degree stops drew a solid row of marks. Without it the marks
  stay.
- The preview's view hierarchy above the clock (`ClockConstraintLayoutHostView`
  < `FullPreviewFrameLayout` < `DisplayAspectRatioFrameLayout` <
  `ClickableMotionLayout` < … < `DecorView`) splits pointers: each `ViewGroup`
  records, as the first finger lands, which pointer ids each child gets, and a
  second finger never reached the clock (logged: every event `pointers=1`,
  also for two-pointer `MotionEvent`s injected through
  `InputManagerGlobal.injectInputEvent`). Turning splitting off on the first
  finger's `ACTION_DOWN` came too late, the ids were already recorded; it is
  turned off on those ancestors while the Position tab is open and given back
  when it closes (`PickerClockDrag.holdPointersTogether`). Plain
  `View.isMotionEventSplittingEnabled`, no host member.
- The twist is measured with `MotionEvent.getRawX/getRawY(pointerIndex)`: the
  event's own coordinates are the turned clock's, and measured there the turn
  fed back on itself and came out at about half the fingers' angle (35°
  twisted landed on the 15° detent).

## Twist zone and adaptive size (`CP4A.261105.040.A1`)

- The preview's gestures moved from the clock's own view to a transparent view
  over the whole band the preview stands in (`host/PickerGestureZone.kt`),
  added to `android.R.id.content` as the drag hint is and gone outside the
  Position tab; the owner found twisting a half-size clock hard. With both
  fingers in that one view the pointer splitting above is no longer in play,
  and the workaround that turned splitting off on the clock's ancestors was
  removed. The zone finds the clock shown by comparing the face's `rootView`
  with the window's root (`DecorView`), not with the content view.
- Adaptive size adds no host members. SystemUI reports where the subject's
  edge stands in the clock's columns in secure setting
  `pixel_lock_screen_evolved_clock_subject_edge` (permille of the screen
  height, 0 for none), beside `_clock_adaptive` and `_clock_floor`, written off
  the main thread on change only. It is written only while the large clock is
  on screen (only the large face is pinned), so with notifications showing the
  small clock the picker keeps the last edge seen.

## Figures around the subject, and the squashed Size slot (`CP4A.261105.040.A1`)

- SystemUI also reports the subject's top edge in 24 slices across the screen
  in secure string `pixel_lock_screen_evolved_clock_subject_profile`
  (comma-separated permille of the screen height, 0 for a slice without it),
  written off the main thread when it changes, read by the picker's preview
  with a `ContentObserver`. Like the edge, it is written only while the large
  clock is on screen.
- The Size and Position tabs share the picker's `clockSizeContentHeight`
  (`ClockFloatingSheetHeightsViewModel`), which the picker measures again as it
  binds the sheet anew. `PickerSizeTab` compared a new height only with the one
  it had last written, so after the picker wrote its own (the bare Large clock
  row) the module never wrote back, and both tabs stayed squashed. It now always
  goes through `PickerSliderApi.recordSheetHeights`, which compares with the
  picker's current value; every layout of the slot repairs an overwrite.

## iOS font and the picker's small previews (`CP4A.261105.040.A1`)

- The iOS time is set in Inter (OFL 1.1, `assets/fonts/Inter.ttf`, from
  google/fonts `ofl/inter/Inter[opsz,wght].ttf`, Inter 4.001) at `opsz` 32, the
  Display cut. Hosts cannot load this module's resources, so `IosClockFont`
  copies the font out of the module APK (`moduleApplicationInfo.sourceDir`,
  read with `ZipFile`) into the host's `cacheDir` once per APK and loads it with
  `Typeface.Builder(File)`; on failure the Pixel's `google-sans-flex-clock`
  numerals stand in. Figures stretched more than 5% are drawn from `wght` 100,
  stretched, and thickened with a round stroke by the difference between the
  chosen weight's stem and the thinnest's (the ink width of "I"), unioned with
  `Path.op`.
- SystemUI also draws the module's faces into the picker's small lock screen
  previews (KeyguardPreviewRenderer windows, scaled down). Adaptive size and
  the figure contour map screen-pixel measurements and ran the figures off
  those cards; they now run only where the face is in the notification shade
  window, and those previews keep the stepped size.
- A profile slice without the subject now gives its figures nothing to reach
  for (NaN), so a figure over empty wallpaper keeps the size's height instead
  of running to the band's floor.

## Full sweep since v0.0.8 (`CP4A.261105.040.A1`, 2026-11-26)

All eight styles on the lock screen, the always-on display and the small
clock beside notifications, at the smallest and largest sizes and turned.
Found and fixed:

- **Condensed figures on the always-on display.** Headline (`wdth` 30) and
  Cinema (`wdth` 25) thinned to `wght` 200 at their bold advances and fell
  apart into widely spaced hairlines. `NumeralView.dozesAsOutline` now defaults
  on for every cut narrower than `wdth` 60, as Hyper already did.
- **Poster's title on the always-on display** stayed solid bold text. It is now
  traced (`OutlinedText`), stroked twice as wide with its inside cut out, as
  `DozeInk` does, so the overlapping contours of Roboto's bold letters do not
  show through.
- **Turned faces wider than the screen.** Hyper and Cinema at 30 degrees ran off
  the screen's side. `ClockFacePlacement.fitAcrossScreen` now shrinks any face
  whose turned box is wider than the text column, on the lock screen and in the
  picker preview.
- **The turned iOS face vanished** once fitted: the drawn scale it sizes its
  time against included the fit, so it grew to undo it and was fitted smaller
  again until it disappeared. The scene's own scale (`sceneScale`, without the
  face's) is what faces are told now.
- **A fitted face stood too high**: the pin aligned the fitted face's top with
  the top meant for the face at its own size, raising it by half of what it
  lost (Hyper on its side ran under the status bar). The pin now aligns the
  face's middle, and converts translations with the scene's scale.

Picker part (after the owner unlocked the phone): every style's preview in
the clock sheet, the size slider, Apply, Adaptive size and the twist on Dot.
Found and fixed:

- **Poster's thumbnail** drew its title as a smudge in the corner: the
  fit-to-width ratio was multiplied by the title share a second time. Not
  re-checked on device (the phone locked again).
- **A hot reload left the depth effect without a subject**, so the subject no
  longer stood in front of the digits and adaptive size found no edge, until
  SystemUI restarted or the wallpaper changed: the new code's feed is reached
  by no wallpaper draw. The replaced code now hands the wallpaper engine on
  (`KEY_WALLPAPER_ENGINE`), and the new feed reads the photo again with
  `WallpaperManager.getDrawable(FLAG_LOCK or FLAG_SYSTEM)` off the main thread
  (`LockWallpaperFeed.replay`), finding the cached subject. Verified: v91 to v92
  reload, "Depth effect ready" logged, edge 174 kept, hair in front again.
- **A tall iOS figure's flag ran down like a second leg** (the 1 stretched to
  the subject). Figures now keep their top and bottom 22% as drawn and stretch
  only the middle (`TallFigures`, remapping each glyph's points with
  `android.graphics.PathIterator`), as iOS draws its tall clock.

## Small clocks across the column, and an optimization pass (`CP4A.261105.040.A1`)

- Beside notifications, Poster, One, Horizon, Dot, Headline and Cinema stood at
  a Pixel small clock's height (13% of the short side) in the middle of empty
  space. `OneLineSmallFace` now runs the time across the text column (86% of the
  short side) up to 24% tall; Dot's small line is 19% tall; Poster's small serif
  time is measured to run "00:00" across the column. SystemUI's small clock band
  already follows the face's height (`KeyguardSmallClockBand`). Poster's small
  time traces an outline on the always-on display, as its title does.
- iOS contour: a figure runs at most twice the height its size gives it
  (`IosTimeView.MAX_REACH`); a shoulder met at the very bottom of a column ran a
  lone 1 four times taller than its neighbours, and that slice's edge came and
  went with the band's floor. A newly mapped contour is taken only once it has
  held still for 250 ms: the first awake frame mapped it with the face still at
  the always-on display's place.

Optimization (no new host members):

- `ClockFaceAdapter.followContour` ran before every resting frame and allocated
  two arrays and a `Contour` each time; it now maps into reused scratch and
  allocates only when the contour moved.
- `ClockRotation.extentHeight` / `uprightRoom` return at once for an upright
  face, so the per-frame fit runs no trigonometry.
- Adaptive size's nine-step search measured the iOS face by building every
  glyph, with a `Path.op` union per stretched figure, at each step;
  `IosTimeView.setSizeAtOnce` now only lays the time out, and the glyphs are
  built once, for the size found, before the next frame.
- Inter is subset to the figures, the colon and the capital I with both axes:
  15 KB instead of 860 KB in the APK and in each host's cache, and a smaller
  font to load at startup.

## The iOS clock brought back to how iOS draws it (2026-11-27)

Supersedes the earlier iOS notes on spanning the column, the minute roll, the
always-on outline and the contour; those sections stay as history.

- One text size (`IosClockScale.NUMERAL_TO_SHORT_SIDE`, numerals 0.2 of the
  short side, estimated from an iPhone 14 Pro screenshot), so the width follows
  the figures; it was resized every minute to span the text column.
- Characters stand at the font's own advances and kerning
  (`Paint.getRunAdvance`), centred on their ink; equal ink gaps are gone.
- Size stretches every figure by the same amount, up to 3.3 times, as the
  iOS 26 clock does. The per-figure contour is off: the iOS face no longer
  implements `ContouredClockFace`, so the host's contour mapping has no user.
- A new minute replaces the digits at once; no roll.
- The always-on display keeps the time filled; no outline.
- With weather, the date reads "Sat 13" and the temperature "26°", as iOS
  writes the date beside an inline widget.
- Device (Pixel 8 Pro, `CP4A.261105.040.A1`, v101): EXECUTED. Small face and
  always-on display checked by screencap. Large face NOT RUN: notifications
  kept it small.

### Size measured against iOS, and the contour code removed (same day)

- Apple's iPhone Lock Screen guide (support.apple.com `iph4d0e6c351`, 490 x
  1008 screenshots, screen 444 px wide). iOS 18 default clock: "9:41" ink 200
  px wide, figures 80 px tall (0.45 and 0.18 of the width). iOS 26, clock
  dragged tallest: about 0.70 wide and 0.68 tall. So iOS widens the time as it
  grows, not only taller. `IosClockScale` now sets the text size so "9:41"
  spans the size's width and stretches the figures to its height, both
  interpolated between those two ends. iOS 26 writes the date as "Tue Apr 1"
  (`DATE_SKELETON` `EEEMMMd`).
- `ContouredClockFace`, `Contour`, `SubjectProfile`, the profile report
  (secure `pixel_lock_screen_evolved_clock_subject_profile`, no longer written
  or read) and `AdaptiveFit.contour` are deleted; `AdaptiveFit` is a
  `fun interface` with `fit(height)` only.
- Device (v102): EXECUTED install; small face seen on the lock screen. Large
  face NOT RUN: the phone was locked behind fingerprint and notifications kept
  the clock small.

### An own font for the iOS clock (same day)

- `IosClockFont` first loads `context.filesDir/pixel_lock_screen_evolved_clock_font`
  (SystemUI `/data/user_de/0/com.android.systemui/files/`, picker
  `/data/user/0/com.google.android.apps.wallpaper/files/`), then Inter. Never
  bundled: the owner supplies it. Copied in with su it needs the folder's
  owner and its full SELinux context with categories (`restorecon` left them off).
- iOS 26's clock font (`.SF Adaptive Soft Numeric`, CFF2; axes `HGHT`
  100-500, `wdth` 60-100, `wght` 1-1000, `SOFT` 0-100 default 70; only the
  figures, colon, comma, full stop). Measured with fontTools: `HGHT` keeps the
  figures' top and runs them down linearly, `HGHT`/100 times their height,
  colon included, widths nearly unchanged. Detected at load by a zero drawing
  taller at `HGHT` 200; the view then sets `HGHT` from the size's stretch and
  draws the font's own colon, with no `TallFigures` or even strokes.
- Device (v103): EXECUTED. Logged "iOS clock set in ... (HGHT axis: true)"
  in SystemUI; the small face draws in it. Large face NOT RUN: phone locked
  behind fingerprint.

### The iOS clock with notifications (same day)

- iOS keeps its clock with notifications: date above, time at its default
  size (a tall iOS 26 clock shrinks back to it). The small iOS face is now the
  same face as the large one, at size 0, with its date (`drawsDate` true).
- `ModuleClockFaces.datedIn` (was `largeIn`) also answers a shown small face
  that writes its own date, so `ComposedSmartspacePlacement` hides SystemUI's
  date row and stacks the card under it there too. This also applies to
  Hyper's small face, which already wrote its date and had SystemUI's row
  under it as well.
- Device (v106, lock screen with notifications and always-on display):
  EXECUTED. The date is shown once, above the time; the card sits under the time.

### Gap above the notifications, and transitions with notifications (same day)

- The date row beside a dated face is now `GONE` instead of `INVISIBLE`: the
  row's interop holder then measures nothing, and the card and the
  notifications close up under the clock. Notifications now start 12 px under
  the card's laid-out box (uiautomator: card holder 666-1038, first row from
  1050, on a 1344 x 2992 screen). What still looks like a gap is the card's own
  empty lower part (its text ends near 880).
- Clock ratio with and without notifications: both faces are told the scene's
  drawn scale and sit at size 0 with notifications, so the time is 0.18 of the
  width tall either way (0.175 measured on the lock screen). Only a clock made
  taller by the size slider or Adaptive size shrinks back to the default when
  notifications come, as iOS 26's tall clock does.
- Device (v107, four notifications), screenrecord at 672 x 1496, frames
  checked: lock screen to always-on display, always-on display to waking,
  unlock to home, home to always-on display (power and the launcher's double
  tap), notification shade down and up on the lock screen: EXECUTED. Clock,
  date and card held still in every one; no jump or blank frame. A
  recording that went black after an unlock swipe was the secure PIN screen
  (face not recognized), which screenrecord cannot capture.

### At a Glance hidden with large clocks (2026-12-03, `CP4A.261205.008.B2`)

- Secure `pixel_lock_screen_evolved_glance_hide_lock` and `_glance_hide_aod`
  (`AtAGlanceSettings.kt`), set on the picker's At a Glance page.
- `ComposedSmartspacePlacement.placeCard` asks `ModuleClockFaces.largeDoze`
  for the doze fraction of the face the card stacks under (null for a small
  face, iOS's dated one included) and mixes the two settings by it
  (`presence`, `GlancePresenceTest`). The card's transition alpha is the morph
  fade times that; at 0 the card is `GONE`, as the date row is, so the
  notifications close up and `LockScreenFloor` stops keeping room for it. A
  hot reload puts it back (`onRetired`).
- Device (v208, Hyper large clock, a weather card in At a Glance): EXECUTED.
  Lock screen setting on: the card went at once, the clock unchanged. Always-on
  display setting alone: the card stayed on the lock screen and was gone on the
  always-on display (it showed there with both off). No warning or crash in the
  log. Both settings put back off. Not checked frame by frame: the fade during
  the doze between a hidden and a shown state.

### Pages left by a hot reload, and the advanced always-on display (same day)

- A hot reload leaves the Lock screen list's rows built by the replaced code;
  their pages are that code's, and its setting observers ended themselves the
  first time they heard a change (`BeforeEachDraw.retired`), so the page drew
  once and never again. Observers are now `SettingObservation`s; one a page
  keeps (`PickerPage.keep`) is the page's to close and keeps working.
  Device (v211 installed with the picker open, Always-on display page opened
  from the v210 rows): EXECUTED. Wallpaper off: Color, Black & white, Dots
  `enabled="false"`; after tapping the switch, `enabled="true"` at once.
- `AodWallpaperPaint`'s shader gained `outline` (a Sobel filter on lightness,
  sampled `EDGE_DP` apart, threshold from the brightness) and `halftone` (a
  45° grid at 0.7 of the dot cell, vivid photo colour, contrast stretched so
  dark parts stay black), `kept()` for only the subject in every style, and a
  `brightness` uniform (`AodBrightness`, default 0.25 as the constant was).
- `AodLook.of` decides the low-battery look; `KeyguardAodWallpaper` follows
  `ACTION_BATTERY_CHANGED` and `ACTION_POWER_SAVE_MODE_CHANGED`.
  `AodClockLook` recolours this module's faces' doze colour
  (`ClockFaceAdapter.recolor`, SystemUI only).
- Device (v213, always-on display, no key events): EXECUTED. Outline and
  Halftone drawn over the whole photo; Dots unchosen keeps only the subject;
  clock at 50% visibly dimmer; level faked to 15% unplugged: least power fell
  back to sparse dots, Hide wallpaper left the clock only. Faking 15% turned
  on the phone's automatic Battery Saver; it turned itself off at the
  `dumpsys battery reset`. All AOD settings put back as they were.
- Found on device and fixed: the page set the Only the subject switch to
  follow the appearance, and that write stored the setting, making Dots'
  default a choice for every appearance. It now writes only a real change.
- NOT RUN: the clock's Accent colour judged by eye (the tint is pale), and
  the on-screen look of the clock section in light theme.

### Located names no longer counted as fallbacks (same day)

- `ContractAnalyzer.check` now resolves a contract found through `HostSymbols`
  (DexKit) with `alternative` set to the name found; `FALLBACK` is only a
  declared `alternatives` entry. `ContractReport.located` counts the former.
- Device (v209): EXECUTED. Snapshots after the hot reload: SystemUI 116
  resolved, 1 located (`onDoubleTap(Float, Float)`); Wallpaper & style 96
  resolved, 7 located (`ClockFloatingSheetBinder$bind$16$1` and its fields);
  no fallback, no missing contract.

### The smartspace card cut to its content (same day)

- `BcSmartspaceView` (the composed card, `bc_smartspace_view`) measures itself
  at `enhanced_smartspace_height` (104 dp, 312 px) whatever it is offered:
  neither `minimumHeight` 0 nor a wrapping pager changed that (logged: 312
  under `UNSPECIFIED` and `AT_MOST`). Its pager is centred in it (a
  `FrameLayout`), and two lines leave 67 px empty above and below.
- `SmartspaceCardCrop` hooks the card class's own `onMeasure` (found from the
  card instance, walking up to the first class that declares it; filtered to
  followed cards) and, beside a dated face, sets the measured height to the
  bottom of its lowest shown `TextView` or `ImageView`. The pager is pinned
  to the card's top first; left centred, cutting raised it by half the cut and
  the next measure cut again, until the card was 179 px with its text against
  the clock. A card showing anything beside its pager (page dots) keeps its
  height. `ComposedSmartspacePlacement` asks for a new measure before a frame
  whenever the wanted height differs from the shown one.
- Device (v116): EXECUTED. The card is 245 px and the first notification
  stands 77 px under its last line (was about 190). Lock screen to
  always-on display, waking, unlocking, and power from home re-recorded: no
  jump; a notification arriving while the phone was awake slotted in.
- The large faces' floor (`LockScreenFloor`) reads the cut height too, so a
  large face with Adaptive size gets the card's empty 67 px back. NOT RUN on
  the large face: notifications never cleared during the test.

### Previews against the lock screen, the Position hint, rotation reset (same day)

- Wallpaper & style shows two lock screen previews drawn by different
  processes: the main screen's carousel is SystemUI's (`KeyguardPreviewRenderer`,
  root `ConstraintLayout` scaled 0.486 to the card), the Clock screen's is the
  picker's own. Both stood lower than the lock screen:
  - The Clock screen's took `maxOf(largeClockTop, ClockPreviewConfig.getClockTopMargin())`;
    that margin leaves room for SystemUI's date row above a Pixel clock. It now
    takes `largeClockTop`, as the lock screen pins it; `getClockTopMargin` is no
    longer read (contract removed).
  - SystemUI's runs the composed lock screen's pin (`pinComposedTop`), which
    measured the face in the window, root scale included, against tops in the
    root's unscaled pixels: the face was translated 175 px down
    (166 x (1/0.486 - 1)). The pin now removes the root's own transform first
    (identity on the lock screen), and reports the resting scale with the
    root's scale put back, as every other caller does.
  - Device (v121, Top position, adaptive size, notifications snoozed): lock
    screen, main preview and Clock preview, scaled to one height, put the date
    and the time's top on the same rows. EXECUTED. Still different, as SystemUI
    previews are: no smartspace card, sample weather, no depth effect in front
    of the time.
- The Position tab's hint (`PickerDragHint`) outlived the sheet after Apply:
  the tab stays open while the sheet slides away, so it stood over the main
  screen's "Lock screen" label for about 0.6 s. It now hides at once, without
  its fade, when the sheet reaches below the content's bottom. Recorded on
  device: gone within two frames of the title changing. EXECUTED.
- Rotation reset: a "Reset" text button at the end of the Rotation label's
  line (the row is a vertical `LinearLayout`; the label is wrapped in a
  horizontal line with it), `colorPrimary`, dimmed to 0.38 and disabled at 0
  degrees. Device: 45 degrees, Reset, 0 degrees and Apply disabled again.
  EXECUTED.
- After Apply the preview drops the clock for about 0.6 s and fades it back
  in; that is the picker reloading the preview, not this module.

### Card motion as notifications come and go, and the clock jumping after a setting changes (same day)

- Measured with a per-frame log of the card's holder and a screenrecord of a
  first notification arriving and the last one leaving:
  - `ModuleClockFaces.largeIn` picked the highest dated face. While the scene
    swaps sizes both faces are shown, and the card's target flipped from one
    to the other part way (logged: clock 461 px tall at y -233, then 775 px at
    y 75 a frame later). Now `datedIn` takes the face attached last, the one
    the scene is swapping to.
  - The card's glide counted from its own translation, while the scene moved
    its holder by hundreds of pixels a frame (holder top 208 to 666): the card
    lagged over the notifications for about 0.3 s. The glide now keeps where
    the card was drawn in the window, and the translation is worked out from
    that each frame.
  - The scene morphs the card between the two sizes: it lays the card out
    1545 to 1583 px wide (window 1344), scales it to 0.79 to 0.81, slides its
    holder 100 to 122 px left, and snaps all of it back at the end. The view
    scale can be undone, but its lines stayed shrunk and off the left edge (a
    layer of the holder's). Since the card stands in the same place under
    either iOS face, it now sits that morph out: `transitionAlpha` 0 from the
    measure that lays it out wider than the window (`SmartspaceCardCrop.cut`),
    faded back in over 200 ms once it fits again.
  - SystemUI's date row beside the small clock was hidden with a 150 ms fade:
    it showed for a tenth of a second as a notification arrived. Now hidden at
    once, and again whenever the scene shows it anew.
- Clock jump after Apply: every clock setting makes SystemUI build new faces,
  and a new face had no resting scale until 0.4 s into the next wake, so
  adaptive size fitted it only then (logged: shown 0.333, refit to 0.436 after
  the wake). The last resting scale per face size is now kept
  (`ClockFacePlacement.restedScales`) and given to a new face at once, and the
  fit runs on the always-on display too, so the clock is at its new size
  before the wake.
- Device (v133): EXECUTED. Notification arriving and leaving with the screen
  on (screen kept on while charging for the test, setting put back): card,
  date and clock hold; the card fades out and back during the size swap;
  the date row never shows. Setting changed with the phone dozing, then woken,
  twice (rotation 15 to 0 and back, written to the clock setting as Apply
  does, since the phone was locked behind fingerprint): fitted size already on
  the always-on display, no jump after the wake. Your clock setting was put back
  byte for byte.

### The clock resizing into the other size (same day)

- Android 17's composed lock screen does not run the constraint transition
  `KeyguardClockSizeMotion` hooks, so `ClockSizeMorph` never ran there. Logged
  per frame: when the first notification arrives the large face stays put and
  the scene fades it on a Compose layer (its view alpha stays 1); the small
  face's holder is attached and slides from 233 px above the screen to its
  place in about 0.25 s. When the last one goes, the scene hides the small
  face at once and attaches the large one about 50 ms later. The face left is
  detached once the scene is done with it.
- `ComposedClockSizeMorph`, started by `ClockControllerAdapter` when one face
  attaches while the other is on an awake lock screen: the arriving time is
  drawn over the time just left (its middle, its size and its turn, read from
  the outgoing time's window matrix) and carried to its own place on the
  expressive spatial spring. Its place is read before every frame, so the
  scene's slide is taken out. The face left is hidden (`transitionAlpha`) from
  the arriving time's first frame and shown again when the morph ends, as the
  scene can show the same view again without attaching it anew (kept hidden, a
  clock went missing). Turned faces (Rotation) turn on the way.
- Not removable from here: the scene fades the arriving face in on its Compose
  layer, and leaves one or two frames (about 50 ms) with neither face drawn.
- Device (v138, Rotation 15 degrees): first notification arriving and last one
  leaving, each recorded twice: EXECUTED. The turned large time shrinks and
  straightens into the small one, and back.

### Audit since v0.0.8 and optimization of this session's code (same day)

- Audit of `158c704..` (86 main files, +5918/-1683) against AGENTS.md:
  compiler warnings none; of 211 functions and 689 properties added, none is
  unused; no host class name is spelled outside `HostContracts` and the one
  `*Api` or patch that reaches it, except two that duplicate a contract's
  name (`PickerClockSection.OPTION_CLICK`, `PickerDepthPreview.NEW_PHOTO_PREVIEW`),
  left as found: both predate this session.
- Optimized, per frame on the lock screen:
  - `SmartspaceCardCrop.check` walked the card's whole view tree before every
    frame to compare its content height. It now only compares whether a dated
    face is beside it with how the card was last measured; the card's own
    content changes measure it anew without help. `cut` skips the walk when
    no dated face is there.
  - `ComposedSmartspacePlacement`: one `glides` map lookup per frame instead of
    two, the card gap read from resources once, and the morph fade-in
    animator built once per card and reused (was a new animator and listener
    per size swap).
  - `ComposedClockSizeMorph`: the arriving face's box is reused, not allocated,
    on each of the morph's frames.
  - `IosTimeView.setText`: a new minute lays out its characters only; it no
    longer re-reads the font's bounds, the reference width and the stem
    widths, which do not depend on the text.
- Device (v140): EXECUTED. Minute turned 10:09 to 10:10 centred; test
  notification leaving with the card in place; no crash in the crash buffer.

## Bundled iOS clock font (2026-11-27)

- The iOS clock now defaults to AXS66Clock in the APK. See
  [iOS clock font loading](docs/architecture.md#ios-clock-font-loading) for
  the lookup order and the host cache.
- Pixel 8 Pro on `CP4A.261105.040.A1` (versionCode 143): **EXECUTED.** Moved
  both override files aside and installed the signed APK. SystemUI logged
  `iOS clock set in bundled AXS66Clock.otf (HGHT axis: true)` after hot reload.
  Wallpaper & style logged the same on a fresh process and showed the iOS style
  on the Clock screen.
- **MEASURED.** The SHA-256 digest of the source font matched the APK entry,
  both host cache files and both previous overrides.


## Always-on display page preview (`CP4A.261205.008.B2`, 2026-12-03)

> Superseded on 2026-12-07 by SystemUI's own preview, below: the picker-built
> face showed nothing for Google's composed clocks.

The page's pinned preview draws the clock the person chose, built by the
picker's own registry and put to sleep as SystemUI does on the always-on
display. All of it is reached through `ClockPluginApi`:

  ClockController ClockRegistry.createCurrentClock(Context)
  void ClockController.initialize(boolean isDarkTheme, float dozeFraction, float foldFraction)
  ClockAnimations ClockFaceController.getAnimations()   ClockAnimations.doze(float)
  ClockFaceEvents ClockFaceController.getEvents()       ClockFaceEvents.onTimeTick()

`initialize` is called with as many fractions as the build's method takes.
A missing `getAnimations`, `getEvents`, `doze` or `onTimeTick` leaves the face
awake or its minute stale, never the page broken; with no registry or no
`createCurrentClock` the preview draws a plain time and date instead. Google's
faces keep their own colours there, since the AOD clock colour choice applies
to this module's faces only; this module's faces are tinted to the chosen
colour through a hardware layer's colour filter.

- Pixel 8 Pro (v217): **EXECUTED.** The Hyper clock showed on the preview in
  thin outline; White tinted it (255, 255, 255) and Accent (227, 225, 236) on
  the same pixels. Settings restored after.

### Where the preview's photo sits, and an optimization pass (same day)

The preview first centred the whole photo, then the middle of its crop; both
were wrong. `dumpsys wallpaper` on the device (shared wallpaper, `mWhich=3`):
original 5984-wide photo, `mCropHint` (1955, 445 - 6611, 3481), portrait crop
(3238, 445 - 5965, 3481). `WallpaperManager.getDrawable(FLAG_SYSTEM)` gave the
stored crop scaled to 3442 x 2245, and `getBitmapCrops([1344 x 2992],
FLAG_SYSTEM, false)` gave (948, 0 - 2963, 2244) in it, which matches. That
crop is twice the screen's shape: it holds the room the home screen scrolls
across, and the lock screen shows its left edge. The preview now places the
crop's start at the screen's left edge, its height centred
(`PickerAodWallpaper`, through `LockWallpaperApi.crop`).

- Pixel 8 Pro (v221): **EXECUTED.** The preview put the subject in the middle
  of the screen, as the always-on display does.
- Not covered: the picker cannot read where the home screen is scrolled, so a
  launcher that rests a shared wallpaper elsewhere than its start would show
  it shifted by that much.

Optimization pass over the code this session touched:

- `KeyguardAodWallpaper`: the look is worked out again only after a setting,
  the photo, the subject or the battery changes, not on every frame of the way
  in; the screen size object is kept while the size holds.
- `AodWallpaperPaint`: the photo's and subject's placed shaders are kept while
  the photo, subject and placement are the same objects (two `BitmapShader`s
  and two `Matrix`es per frame before).
- `ComposedSmartspacePlacement`: `largeDoze` returns NaN for none instead of
  a boxed `Float?`, and nothing is looked up while neither hide setting is on.
- `ClockPluginApi`: the five members only the preview uses are looked up when
  it first opens, not while hooks install. `getBitmapCrops` is looked up once.
- Preview: the photo is decoded, cropped and scaled once, off the main thread,
  to half the screen, and shared by the preview and the tiles; the outline is
  built per size, not per frame; an offscreen layer only while the wallpaper
  fades; the fallback time formatted once a minute; tiles redraw only on a
  real change.
- Device (v219): **EXECUTED.** The always-on display drew the wallpaper after
  hot reload. Tests pass.

## Always-on display page preview from SystemUI (`CP4A.261205.008.B2`, 2026-12-07)

Wallpaper & style's lock screen preview is not drawn by the picker: its
`lock_preview_card` stacks two `CustomizationSurfaceView`s, the wallpaper and
SystemUI's lock screen (`workspace_surface`); the picker's own
`clock_host_view` is empty. The picker asks SystemUI for it in
`PreviewUtils.renderPreview`:

  ContentResolver.call(content://com.android.systemui.customization/preview, "get_preview", "preview", request)
  request: host_token (SurfaceView.getHostToken), display_id, width, height[, wallpaper_colors, ...]
  result: surface_package (SurfaceControlViewHost.SurfacePackage), callback (Message)
  end: callback.replyTo.send(callback)              (PreviewUtils.cleanUp)

`KeyguardRemotePreviewManager$preview$preview$2` builds a
`KeyguardPreviewRepository` that keeps the whole request in its `request`
field. The page (`PickerAodPreviewSurface`) asks the same way and adds
`pixel_lock_screen_evolved_aod = true`; `KeyguardAodPreview` reads it back
from the renderer:

  KeyguardPreviewRenderer.previewViewModel -> KeyguardPreviewViewModel.interactor
    -> KeyguardPreviewInteractor.repository -> KeyguardPreviewRepository.request (Bundle)
  KeyguardPreviewRenderer.mainHandler (Handler), .host (SurfaceControlViewHost)

After `KeyguardPreviewRenderer.updateClockAppearance(ClockController,
Resources, Continuation)` it posts, on `mainHandler`,
`ClockController.initialize(true, 1, 0)` and `ClockAnimations.doze(1)` on both
faces, and hides what the always-on display does not show (again on each
global layout, since the shortcuts bind after the clock): the shortcuts by
resource name, `start_button` and `end_button` (`LaunchableImageView`), and
the disc behind the fingerprint icon, which is the `GradientDrawable`
background of the unnamed 230 px `ConstraintLayout` holding
`com.android.systemui.keyguard.ui.view.UdfpsLottieViewWrapper` (found by that
class's simple name). The preview's tree on this build, read with a temporary
dump: `KeyguardRootView` > that layout, the two shortcuts,
`date_smartspace_view_large`, `date_smartspace_view`, `FlexClockViewGroup`. This module's faces take the always-on
clock colour from `AodClockLook` as they doze, so the colour choice shows live.
The surface sits on top (`setZOrderOnTop`, transparent), over the page's own
always-on wallpaper drawing, which keeps every appearance, brightness and dot
size easing as before. Where SystemUI gives no preview, a thin time and date
stand in.

Not shown: the always-on display's dashed fingerprint and its battery line;
the preview keeps the solid fingerprint icon, and always the large clock.

- Pixel 8 Pro (v222): **EXECUTED.** The page showed SystemUI's preview with
  Google's default clock dozing (thin weight) over the Color wallpaper; before
  it showed no clock.
- Pixel 8 Pro (v224): **EXECUTED.** The shortcuts were gone; the disc stayed,
  since no view by the names first guessed exists. v226 clears the layout's
  background instead.
- Pixel 8 Pro (v226): **EXECUTED.** Shortcuts and disc gone; the fingerprint
  icon, the dozing clock and the date remain over the Color wallpaper
  (`docs/screenshots/page-always-on-display.png`). Wallpaper & style's own
  lock screen preview, which sends no marker, kept its shortcuts and awake
  clock (seen with v222).

## Clock size morph drawn over the scene's fade (`CP4A.261205.008.B2`, 2026-12-07)

No new SystemUI members. Recorded on a Pixel 11 Pro with Hyper: the large clock
vanished, about seven frames showed no clock, then the small clock slid in
(the same the other way). The scene fades the arriving face in on its own
Compose layer and clips it to its holder, so moving the time inside the face
(`ComposedClockSizeMorph` before) was mostly cut away or faded out. The
arriving face is now drawn in the window's overlay (`View.getOverlay` of the
face's root view) through its own window matrix, in a layer of its own
(`saveLayer`) so the depth effect's eraser still cuts the subject out of the
time; the face itself is hidden (`transitionAlpha`) and its clipping groups
are unclipped meanwhile. It draws itself again only once the spring has
settled and the scene has left the face where it was the frame before (under
0.5 px), so the hand-over draws the same pixels.

The scene's own path for the arriving face, logged per frame on the 11 Pro:
the small face's holder runs 39 → 476.5 px in about 0.33 s; the large face
stands at 1015 px; after waking from the always-on display it runs
702 → 1103.5 → 1015 px. The first frame after attach still has the face
wherever it last stood (small 422.5 px, large 1103.5 px); the scene lays it
out from the frame after.

When the change is undone before the morph is done (a notification gone
within about 0.4 s of coming), the scene does not attach the face it brings
back: it reverses its transition, carries the arriving face back the way it
came (39 → 134 → 39 px) and detaches it about 340 ms in, while the other face
stays attached. Before, the morph kept drawing the leaving clock on its way
out with the other hidden, which then popped in. The morph now takes either
sign (the arriving face detached while the other stays attached, or carried
back more than halfway to where the scene first laid it out, after at least
16 dp) as the change undone and carries the time from where it was drawn back
into the other face. Counted from the scene's second frame: from the first,
every ordinary post read as undone.

- Pixel 11 Pro (v192, Hyper), screen recordings analysed per frame
  (`snaps`: a frame changing by more than 3 levels with stillness after it):
  **EXECUTED.** Four post-and-clear cycles: 8 morphs, no lone jump, no
  reversal taken. Post then clear 0.25 s later, and post then clear 0.4 s
  later: both reversals taken, no lone jump (v185 before: two jumps of 22,
  the clock popping in 0.4 s late). Notification arriving on the always-on
  display, wake, clear: no gap, no reversal taken (v189 before: a false
  reversal left 0.5 s without a clock). Swiping the notification away, and
  the shade opened and closed over the lock screen: smooth.
- v193 (the same without logging): unit tests pass; installed. The size
  cycles could not be re-run on it, as a real notification held the small
  clock: **NOT RUN.**
- Still seen: Hyper's small clock is one line and its large clock two, so the
  morph starts and turns back with the layout changing at once, and on the
  way the time is stretched between the two shapes.

## Clock font import and size animation fixes (`CP4A.261205.008.B2`, 2026-12-08)

No new hooks. The font and type rows reuse the clock sheet's own switch row and
sliders (`PickerSwitchRow`, `PickerClockSliders.sliderRow`). All of it is Kotlin:
it runs inside SystemUI, Wallpaper & style and the module's APK, which neither XAX
nor BBC can build into.

- **Font transport.** Wallpaper & style cannot see the module's app (no
  `QUERY_ALL_PACKAGES`: "Failed to find provider info for `<module>.clockfont`");
  SystemUI can. The picker opens `ClockFontImport` with `startActivityForResult`,
  and the result carries `FLAG_GRANT_READ_URI_PERMISSION` for the provider's URI,
  which makes the module visible to the picker for a while. The picker reads the
  stamp and name then and writes them to secure
  `pixel_lock_screen_evolved_clock_type_font` / `..._font_name`. Each host copies
  the font from `ClockFontProvider` (read-only, callers limited to the two hosts)
  when the stamp changes. `-1` means never imported: a font placed by hand is left
  alone.
- **Sheet lifecycle.** The picker detaches the clock sheet while the import covers
  it, so the rows follow the activity's lifecycle (`onActivityResumed`,
  `onActivityDestroyed`), not the sheet's attach state.
- **Alignment margin.** Aligned to the screen's side, the face keeps SystemUI's
  `notification_side_paddings` dimen, read by name (0 where missing).
- **Size jump at the end of the swap morph.** Measured with screenrecord on the
  Pixel 8 Pro, awake. The scene draws both faces at 0.9. A face built while the
  display dozed had already "rested" at 1.0, because its doze fraction reads 0
  until SystemUI first sets it. So on the next swap it kept 1.0 until the new
  scale had held 0.25 s, then re-laid out its time in one frame (text 365.8 to
  406.5 px; drawn 255 to 282 px tall) just as the morph landed.
  `ClockFacePlacement` now reads the scale afresh on every attach and reports the
  first one after 32 ms; `IosTimeView` glides to a new drawn scale while on screen.
- **Hook at the start of the morph.** When the small face arrives, the scene
  slides its holder from about 400 px above to its place in about 0.25 s, with
  uneven frames. The morph's spring ran on its own clock and lerped toward that
  moving place, so the time rose toward it (up to about 100 px with notifications
  turned back on), then fell in one frame. The move's clock now stands still
  while the scene moves the face more than 2 dp a frame.
- **Seen while testing, not module behaviour.** Recordings made while the display
  dozed show the always-on display: there the stock clock also changes size in one
  frame about 0.35 s after a notification leaves (824 to 700 px tall), as ours did
  (216 to 185 px). Waking to the large clock, the whole column (date, time,
  weather card) steps about 67 px in one frame after a dropped frame. It all moves
  together, so that is SystemUI's wake motion, not the face.

## iOS clock place on the always-on display (`CP4A.261205.008.B2`, 2026-12-08)

No new host member. The choice is two secure settings,
`pixel_lock_screen_evolved_aod_place_clock` (0 Top, 1 Middle) and
`pixel_lock_screen_evolved_aod_place_glance` (0 under the clock, 1 at the top).
The Always-on display page writes them, and `IosAodLayout` follows them in
SystemUI. Only clocks whose style says `choosesAodPlace` (the iOS clock) read
them. Every other clock still hands its place to SystemUI as it dozes.

- **Top:** `ClockFacePlacement.pinComposedTop` keeps the awake pin through the
  doze, where otherwise `AodClockMotion.placement` hands it over. It adds
  a burn-in walk of `AodBurnIn.slide` + `MAX_SLIDE_DP` dp (0 to 6 dp down),
  scaled by the doze. The floor and status-bar clamps still apply.
- **Middle, card at the top:** `ComposedSmartspacePlacement.moveUnder` blends
  the card's wanted top from under the clock to the scene's own place
  (`laidOutTop`) by `AodClockMotion.towardAodPosition` of the clock's doze, so
  the card moves with the clock. On the always-on display the scene's own place
  is the top, where stock clocks show the card.

This is Kotlin: it runs inside SystemUI and the picker (reflection, views),
which XAX cannot patch into this module, as AGENTS.md says.

Evidence, Pixel 8 Pro, build 253: MEASURED by screenshots of the awake lock
screen and the always-on display for each of the three layouts.

- Top: the time stands where it does awake, with the card under it.
- Middle with the card under: as before.
- Middle with the card at the top: the card at the top, the clock in the middle.

The Always-on display page itself was NOT RUN: the phone was locked. The
Pixel 11 Pro was NOT RUN.

### The card lagging over the clock (2026-12-09)

Logged frame by frame on build 254 (Middle, card under the clock), MEASURED:

- **Waking:** one frame moved the clock 130 px (bottom 1224 to 1095). The
  card's glide took that for a leap and followed on its spring, up to 260 px
  behind the clock.
- **Going to sleep:** the card, taken out on the lock screen, had no height
  in its first shown frame. The placement wrote the scene's own top (331) as
  where it was drawn, so the next frame glided from 331 to 587 across the clock
  (top 166, bottom 581).

Fix in `ComposedSmartspacePlacement`: a leap is now counted against how far the
clock's bottom moved that frame, so a card follows a moving clock one to one. A
frame with no measured card records no place to glide from. The card is never
drawn above the clock's bottom unless it is on its way to the top
(`glanceTowardTop`).

Build 256 on the Pixel 8 Pro: unit tests and static checks EXECUTED. Sleep and
wake recordings of every layout show the clock moving smoothly. The card itself
was NOT RUN on the phone: after midnight At a Glance had nothing to show (the
stock clock showed only its date row), so there was no card to film.

## Settings reorganised (`CP4A.261205.008.B2`, 2026-12-09)

New host members: none in Wallpaper & style. SystemUI's preview provider
(`content://com.android.systemui.customization/preview`, `get_preview`) is asked
as before; `PickerPreviewSurface` (was `PickerAodPreviewSurface`) adds a second
request flag, `pixel_lock_screen_evolved_motion` (`KeyguardAodPreview.MOTION_KEY`).
SystemUI marks the preview's host view in `TiltPreviews`, and `DepthLayer.place`
lets a marked preview's clock follow `MotionParallax`, which a preview of the
current wallpaper never did (it needs `isInNotificationShade`). The subject
cut-out is not drawn there. (Superseded the same day: see below.)

- `AodClockLook` and the AOD clock colour (`AodClockColour`) are deleted: the
  clock sheet's Color tab is the one clock colour. A stored
  `pixel_lock_screen_evolved_aod_clock_colour` is ignored.
- Rotation is deleted from `ClockPosition`, `ClockLayout`, `ClockFacePlacement`,
  `ClockAxes` and the picker; a stored `PIXEL_LOCK_SCREEN_EVOLVED_ROTATION` is
  ignored.
- `PickerSheetTabs` (was `PickerPositionTab`) adds Position and Custom on the
  Size slot. With more than four tabs it trims each `id/tab_container`'s side
  padding to 60% (resource looked up by name; a missing id leaves the picker's
  padding), found from the sheet's `id/tab_list` once the sheet is attached.
  MEASURED on the Pixel 8 Pro: at the picker's padding Custom ended at x 1260
  of a 1260 list clipped mid-word; trimmed, all five fit (Custom 1051-1213).
- `PickerSizeTab` keeps a tab view's own height (the Custom band, 240 dp): the
  slot's constraint params had made it wrap, and the band covered the preview.
- Stutter: `PickerGestureZone` changed its height on every pre-draw as the
  sheet animated, so each frame requested a layout, the slot's global-layout
  listener ran `showFor` (reflection) and measured the tab content again. The
  zone is now full size and only records the card's bounds; the slot caches
  its measurement by width, style and tab. NOT MEASURED with frame stats.
- `TypedClockFace` now covers `NumeralClockFace` (Headline, Hyper, Cinema,
  Horizon, One) through `NumeralView.setType` (typeface, `textScaleX` width,
  weight over the cut, stretch, tracking, fill) and Poster's time line; the
  imported font comes from `IosClockFont.imported`, without the bundled
  fallback, so a phone with no imported font keeps Roboto Flex.

Device (Pixel 8 Pro, v261): EXECUTED. Lock screen list order; Always-on display
preview shrinking with Normal / Low battery kept full size beside it; Motion
page showing SystemUI's preview; At a Glance, Charging effects and Music
visualizer previews pinned; Position tab with the AOD rows; Custom tab under
the preview; Hyper drawn Bold from the Custom tab's Weight (restored to 0
afterwards). NOT RUN: a real tilt on the Motion page (the phone lay flat),
frame timing of the tab switch, an imported font on a numeral clock, the
Pixel 11 Pro (not connected).

### Depth preview, preview tabs, Lock icon page (same day, later)

- `MOTION_KEY` / `TiltPreviews` became `DEPTH_KEY`
  (`pixel_lock_screen_evolved_depth`) / `DepthPreviews`, asked by the Depth
  effect page as well as Motion. `DepthLayer.place` now runs its whole lock
  screen path for a marked preview (`inModulePreview`): the subject is erased
  from the time, without SystemUI's reveal scrim (a preview has none, and the
  lock screen's says nothing of it) and without the wallpaper's parallax shift
  (the picker's photo under the preview stands still). The picker draws the
  photo at the screen's size under the surface (`ScreenPreview`), so the
  erased time shows it through. No new host members.
- Pages that preview more than one screen (Always-on display, Charging effects,
  At a Glance) label them over the preview (`PickerPreviewTabs`), as Wallpaper
  & style labels Lock screen and Home screen, instead of buttons beside it;
  `CollapsingHeader` scales only the preview, the tabs keep their size.
  Music visualizer and Charging effects previews no longer collapse.
- At a Glance previews a picker-drawn screen with a sample card
  (`PickerGlancePreview`), not SystemUI's preview, which drew no card whenever
  At a Glance had nothing to say.
- Music visualizer and Charging effects moved under one **Lock icon** entry
  (`PickerLockIconPage`), each a subpage of it.- Labels: the Depth effect page's sections read Subject, Clock layer,
  Foreground, Subjects, Readability and Motion; options and status lines were
  shortened (stored values unchanged). The lock icon pages' option sections
  read Display.

Device (Pixel 8 Pro, v263): EXECUTED. Depth effect page preview shows the
subject's hair over the time (logcat "Depth effect shown in a Depth effect
preview (subject true)"); new labels; At a Glance sample card hides and the
notifications move up, Always-on display tab; Lock icon page and its two
subpages; Music visualizer preview stays whole while scrolling; preview tabs
on Charging effects and Always-on display. v264 (small previews lined up with
the rows, two-line Always-on caption, smaller sample clock, Display headings):
NOT RUN, the phone stayed locked. NOT RUN: tilt, transition frame timing,
Pixel 11 Pro.

## Picker transitions, preview surfaces and clock sheet tabs (2026-12-09, later)

No new host members. Found by screen recording on the Pixel 8 Pro:

- Clock sheet tabs: the picker's `FloatingSheetHeightAnimationBinder` fades
  the old slot out while the sheet's height animates (200 ms), then shows the
  new slot at full alpha in one frame, so the new tab popped in.
  `PickerSizeTab` now fades in any of the sheet's three slots
  (`id/floating_sheet_content_container`'s children) that turns visible.
  The five-tab padding (`keepTabsFitting`) no longer holds a frame back in
  pre-draw: it is applied as the list adds a tab view, before it is measured.
- Page transitions: SystemUI's preview is a `SurfaceView` over the window;
  Android 17's `SurfaceView.updateSurface` applies the view's own alpha to the
  surface, not its parents'. The page faded in and out around it, so its clock
  stood over the main screen while the page opened and stayed after it
  closed. `SharedAxisTransition` now sets each `PickerPreviewSurface`'s alpha
  with its page. The wallpaper under it is read when the Lock screen list
  binds, so a page no longer opens on black.

Device (Pixel 8 Pro, v265 to v267): EXECUTED. Nine tab switches: janky
frames 14 of 529 (2.65%), against 18 of 438 (4.11%) on v264; the new tab's
content rises over about 20 recorded frames instead of in one. Depth effect
and At a Glance open and close: no doubled clock, wallpaper from the first
frame. Screenshots: Depth Subject card with its buttons, Visualizer page,
Music visualizer Shape and Response cards, Charging effects detail switches
and the full sample line, Always-on display and At a Glance side toggles
("Always-on" on one line, v267). NOT RUN: the clock's fade-in on arrival
seen frame by frame, Pixel 11 Pro.


## Optimisation and transition pass (2026-12-09, later)

No new host members. Changes:

- Start-up: `ReflectedHostTypes` caches each class lookup by name (misses
  too) and answers `declaresMethod` from the class's declared methods
  grouped by name, so a contract no longer scans every method.
  `HostStartupReport` writes the snapshot from a daemon thread. `load()`
  logs `host checked in X ms, patches installed in Y ms`, and each patch
  slower than 8 ms by name.
- Picker pages: `PickerRows.animateChanges` puts a `LayoutTransition`
  (appearing, disappearing and changing, 200 ms, no stagger) on the page's
  content and its groups once the page has opened, not while it is built;
  `setEnabled` fades the row's alpha once laid out.
- `pinPreview` votes `REQUESTED_FRAME_RATE_CATEGORY_NORMAL` for the pinned
  preview, and `HIGH` while the page scrolls (back 300 ms after it stops).
  `PickerVisualizerPreview` waits for the next play between plays instead of
  invalidating each frame. `PickerChargingPreview` cross-fades its two looks
  over 200 ms (a `saveLayerAlpha` only while they cross).

Device (Pixel 8 Pro, v271 to v276, Android 17 QPR1 `CP4A.261205.008.B2`):

- MEASURED, start-up from logcat. Wallpaper & style cold start: host check
  7 to 18 ms, patches 11 to 25 ms (two runs each, noisy). SystemUI hot
  reload: host check 127 ms before the lookup cache, 33 ms after; patches
  105 to 135 ms before the report moved off the main thread. About 100 ms
  between Vector loading the class and the module's first line is Vector
  and ART loading the dex, outside the module.
- MEASURED, `dumpsys gfxinfo` with the page idle or scrolled by
  `input swipe`: Music visualizer page median frame 9 ms, GPU median 4 to
  7 ms by colour (v271); 5 ms and 2 ms (v274, v276). Always-on display and
  Visualizer pages: median 5 ms, no janky frames.
- EXECUTED, screen recording at 120 fps and frame differences (a frame
  whose change is over 2.5 times both neighbours' counts as a snap): every
  page's open and close, Always-on display, At a Glance, diagnostics, Depth
  effect: no snaps. Music visualizer style change and Charging effects
  switch and detail switches snapped on v271; none on v274.
- Not a module fault: during an `input swipe` drag the content changes
  every other frame (60 a second) on the module's pages and on the picker's
  own main page alike; the fling after it runs at 120. `input` injects the
  drag's moves at that rate.
- APK: 132 MB, of which the two ONNX models are 118.5 MB and ONNX Runtime
  12 MB; classes.dex 0.72 MB. Unchanged: the models are what Depth effect
  runs.
- NOT RUN: a finger drag on the preview pages counted frame by frame,
  Pixel 11 Pro (installed only).

## Clock morph behind the shade, unlock burst and album art (`CP4A.261205.008.B2`, 2026-12-18)

- Clock size morph: pulling the shade down during or right after an unlock
  made SystemUI attach the small face while the large one was still on its
  way out (`isShown` still true), so `ComposedClockSizeMorph` started and
  drew the face in the window overlay above the shade, redrawing every
  frame until the shade stopped. `ClockControllerAdapter` now morphs only
  while `KeyguardManager.isKeyguardLocked()` (one binder call per face
  attach). EXECUTED on device (v280): before, the clock shrank over the
  Quick Settings tiles for about a second; after, it fades with the unlock.
  MEASURED unlock then shade, three runs: 0.7 to 4.3 % janky frames,
  90th percentile 15 to 17 ms (no comparable run of the old build).
  NOT RUN: the notification-driven morph on a locked screen (shell
  notifications did not reach the lock screen).
- Visualizer unlock burst (`VisualizerPainter.burst`, `unlockSteps`): on
  success the music gathers in for 90 ms, then is thrown out on
  `FAST_SPATIAL` (stretched by its speed, faded by 0.42 s), a tonal bloom
  swells on an underdamped spring, and two scalloped rings (Material's
  cookie, 9 and 7 lobes) open and turn opposite ways. A check breathes a
  scalloped ring. Success no longer ducks the levels (`UnlockSteps.quiet`),
  only the icon (`duck`). EXECUTED in the picker preview (tap); NOT RUN with
  a real fingerprint unlock.
- Album art (`NowPlayingArt`, `NowPlayingBackdrop`): no hooks. A view at
  index 0 of the shade window's root (`scene_window_root`, a
  `SceneWindowRootView`), under the Compose scene and over the wallpaper.
  SystemUI holds `MEDIA_CONTENT_CONTROL` (`getActiveSessions(null)`) and
  `SUBSCRIBE_TO_KEYGUARD_LOCKED_STATE` (`addKeyguardLockedStateListener`).
  The lock screen's media player on this build is drawn in Compose with no
  view to read its bounds, so the art fills the screen from the top down to
  0.45 of the lock icon's height above `DeviceEntryIconView` (found by
  class name; 0.68 of the screen without it) rather than standing as a tile
  that collided with the player when the weather card moved it down.
  Spotify sends a new track's art only as `METADATA_KEY_ALBUM_ART_URI`
  after the first: read with `ImageDecoder` off the main thread, at most
  1024 px, while the last art stays. Depth effect stands aside while it
  shows (the subject's hole would show the art). EXECUTED (v282 to v287):
  shown on wake, hidden on unlock and on the always-on display, playing
  wave and paused still wave, skip while locked. Known limit: the shade
  pulled over the lock screen is translucent and the art shows through it;
  no public signal for the shade's expansion.

### Album art styles and sleep timing (`CP4A.261205.008.B2`, 2026-12-18)

- Double tap to sleep showed the art early on the next wake and kept it while the screen dozed: the display stays
  `STATE_ON` through the start of going to sleep. The backdrop now also listens for `ACTION_SCREEN_OFF`/`ON`
  (a dynamic receiver in SystemUI) and `PowerManager.isInteractive`: it fades out on screen off, and waking it waits
  180 ms so the lock screen leads. EXECUTED on the Pixel 8 Pro (v288, screen recording): on double-tap sleep the art
  was gone by 850 ms with nothing on the always-on display; on wake the player was up at 3300 ms and the art from 3350 ms.
- Styles (`pixel_lock_screen_evolved_now_playing_art_style`: 0 Wave, 1 Cover, 2 Full screen) on an Album art page
  in the picker. No new host members: the cover and the wave still stand on `DeviceEntryIconView`. EXECUTED: each
  style screenshotted on the lock screen with Spotify playing.

### Shade back up, sharp album art, charging unlock (`CP4A.261205.008.B2`, 2026-12-18)

- Clock size morph after the shade: pushing the shade back up on the lock screen attaches the large face and, about
  80 ms later, the small one, while the large is still sliding in (translationY -487, its time read as 826x1756:
  MEASURED with a probe). The morph from it drew a huge stretched time over the shade. `ClockControllerAdapter`
  now morphs only from a face attached at least 600 ms before. EXECUTED (v291, screen recording): shade down and
  up shows no stretched time.
- Album art: Spotify hands over a 960 px grey placeholder bitmap, then the real art under the same address (640 px
  read from `content://com.spotify.mobile.android.mediaapi/...`); the backdrop now follows the session's latest
  bitmap until the address is read, and the read art stands from then. Spotify's provider sometimes answers
  "Recently failed to load"; the bitmap stays and the read is tried again on the next metadata. EXECUTED.
- Charging ring: an unlock step plays round it as round the music (`VisualizerPainter.drawSteps`, `burstThrow`,
  `burstLeft`). EXECUTED in the picker's Charging effects preview (tap); NOT RUN on the lock screen (not charging,
  no fingerprint unlock possible over adb).
- Album art page preview (`PickerAlbumArtPreview`): SystemUI's lock screen preview over the backdrop in preview mode,
  with a made-up cover. EXECUTED: Wave, Cover and Full screen shown.

### Large media player, album art styles replaced, slower unlock burst (`CP4A.261205.008.B2`, 2026-12-18)

- Large player (`LockScreenLargePlayer`, feature `LARGE_MEDIA_PLAYER`): Android 17's lock screen media player is the
  Compose `remedia` UI. `MediaElementProvider$MediaCarouselElement` calls
  `com.android.systemui.media.remedia.ui.compose.MediaKt.Media(..., MediaPresentationStyle.Default, ..., Media$Location.LOCKSCREEN, ...)`;
  the Glanceable Hub (`CommunalHubKt.Umo`) passes `Large` (found by scanning `dexdump -d` of SystemUIGoogle.apk for
  `sget-object` of the two enums). Both `Media` overloads are hooked (`replaceArguments`) and handed `Large` at
  `LOCKSCREEN` while the setting asks for it; they are found by the two enum parameter types, as their other
  parameters are Dagger's generated `SwitchingProvider$N`, renumbered per build. EXECUTED (v294, screenshots): large
  card on the lock screen; shade and Quick Settings untouched. Its bottom edge reaches the lock icon's visualizer
  ring on the Pixel 8 Pro. NOT RUN: with notifications on the lock screen.
- Fixture: `com.android.systemui.txt` for `CP4A.261205.008.B2` recorded again (capture property, hot reload, no
  restart): only `MediaKt`, `MediaPresentationStyle` and `Media$Location` were added.
- The Wave and Cover backdrops are gone (the owner found both too busy beside the player); the backdrop is now only
  the full-screen art, so it no longer looks for `DeviceEntryIconView`. The style setting is
  `pixel_lock_screen_evolved_now_playing_art_look` (0 Large player, 1 Full screen, 2 Both).
- Unlock burst: slower and softer for both the music and the charging ring (gather 140 ms eased, throw on a 0.7/220
  spring, shapes faded in over 120 ms, 1.7 s in all; the minimal icon eases back instead of snapping). EXECUTED in
  both picker previews (frame sheets). NOT RUN with a real fingerprint unlock.
- Album art page preview with the large player drawn in likeness: BLOCKED (the phone locked itself; needs the
  owner's PIN).
- Album art page preview, after the owner unlocked the phone: EXECUTED (v295, screenshots). Large player over the
  lock screen wallpaper, Full screen art, and Both, each under SystemUI's own lock screen preview.

### Large player above the lock icon, full screen art going to sleep (`CP4A.261205.008.B2`, 2026-12-18)

- The large card ran onto the lock icon. `LockScreenLargePlayer` now also wraps the `Media` modifier in
  `OnGloballyPositionedModifierKt.onGloballyPositioned` (a `Proxy` of the host's `kotlin.jvm.functions.Function1`,
  one instance so the modifier compares equal) to read the card's top through `LayoutCoordinatesKt.boundsInWindow`
  and `Rect.top`, and, from the next composition, `SizeKt.heightIn-VpY3zN4` caps it to end 48 dp above
  `DeviceEntryIconView` (MEASURED: card top 948 px, icon top 2146 px, density 3; a 24 dp gap left the visualizer
  ring 11 dp from the card). All optional: without them the card keeps SystemUI's size. Fixture recorded again
  (four Compose classes added, nothing else). EXECUTED (v300, screenshots): Large player and Both clear the icon.
- Full screen art going to sleep: faded out on `ACTION_SCREEN_OFF`, it was gone at 330 ms while SystemUI's scrim
  darkened until about 500 ms, so the photo behind showed bright in between. It now stays and darkens under the
  scrim, and goes as the display leaves `STATE_ON`. EXECUTED (v300, screen recording): no photo between the art and
  the always-on display; waking, the lock screen leads and the art follows (3650 to 3700 ms).

### Full screen art gone at sleep, a plain unlock (`CP4A.261205.008.B2`, 2026-12-18)

- The owner still saw the full screen art during the double-tap sleep animation, so keeping it under the scrim was
  undone: it is now taken away at once on `ACTION_SCREEN_OFF`. EXECUTED (v301, screen recording): no art from the
  first recorded frame of the sleep.
- The unlock burst read as too big and cheap. The bloom, the two scalloped rings and the gather and thrown spring are
  gone; success eases the music out 18% of the icon's radius as it fades (0.36 s, emphasized decelerate), then grows
  it back by 1 s. Charging uses the same helpers. EXECUTED (v301, Music visualizer preview frames). Real fingerprint
  unlock: NOT RUN.
- Going to sleep from an app or the home screen the art still came in: the keyguard locks while the screen still
  counts as on, 264 ms before `ACTION_SCREEN_OFF` (MEASURED, logs), and `PowerManager.isInteractive` was still true
  then too (EXECUTED, v302: one run in three let the art in). A lock while the screen is on is now taken as going to
  sleep, until the next `ACTION_SCREEN_ON`. EXECUTED (v303): four sleeps from the home screen with no art, by log,
  and a 40 Mbps screen recording from the launcher to the always-on display with none; the art came back on the
  next wake. Locking without sleeping (lockdown) would keep the art away until the next wake.

### Album art preview clock, Notification pulse (`CP4A.261205.008.B2`, 2026-12-18)

- Album art preview: SystemUI's preview drew the person's large clock behind the mock large player. The preview now
  sends Wallpaper & style's own clock-size message (`what` 1119, `clock_size` = `clock_size_small` /
  `clock_size_dynamic`, read in `PreviewLifecycleObserver.handleMessage`) while a large-player style is chosen, and
  the mock card ends at 0.69 of the screen, clear of the lock icon. EXECUTED (v307, screenshots): small clock over
  the card for Large player and Both, the large clock for Full screen.
- Notification pulse (`EDGE_PULSE`): `after` on `com.android.systemui.statusbar.NotificationListener
  .onNotificationPosted(StatusBarNotification, RankingMap)`, whose own `Context` is never attached (SystemUI
  registers it as a system service), so the shade window's context is used. The light is a
  `TYPE_SECURE_SYSTEM_OVERLAY` window (`FIRST_SYSTEM_WINDOW + 15`, hidden from the SDK), not touchable, added per
  pulse and removed after it. Which posts light it is `EdgePulse.shouldPulse` (desk-tested). The palette's tones
  read grey at first (v305, v306), so their hues are made vivid. Fixture recorded again: `NotificationListener` and
  its supertypes added, nothing else. EXECUTED (v307, screen recordings): a shell notification on the home screen
  lit the edge for about 1.5 s; none on the always-on display; the picker page's preview plays as it opens.
  Heads-up from a real app and the lock screen: NOT RUN.

### Overhead trimmed in this session's code (2026-12-18)

- `EdgeGlow`: shaders and the rounded outline made once per size, not per frame (a `ComposeShader` picks up its
  children's new matrices); one `ValueAnimator` for every pulse, read through `animatedFraction` (no boxing); its
  root is `GONE` between pulses, so the kept window's surface is hidden.
- `EdgePulse`: the setting is followed into a volatile flag, read first on the listener's binder thread, so a post
  with the pulse off allocates nothing and never reaches the main thread; only posts that would alert are posted
  there. The shade context, `PowerManager` and the window are found once and kept (the window is no longer added
  and removed per pulse); a window a hot reload left is removed. EXECUTED (v308): two pulses, one window
  (`dumpsys window`), both lit.
- `LockScreenLargePlayer`: the Compose lookups for fitting the card are made on the first lock screen composition,
  not at hook installation, and a composition bringing the same modifier and cap gets the last answer back without
  reflective calls. EXECUTED (v308, screenshot): the card still ends above the lock icon.
- Desk tests pass (v308). Frame times and allocation counts: NOT RUN (no profiler capture).

## Clock sheet tabs, music without the microphone, and new visualizer styles (`CP4A.261205.008.B2`, 2026-12-23)

All on a Pixel 8 Pro, release builds v324 to v330.

- **Music levels.** `android.media.audiofx.Visualizer` needs the microphone's app op. EXECUTED (v324, a probe since
  removed): with music playing its FFT peak was 0 with **Microphone access** off, and 0 with it on as well on this
  build. `PlaybackCapture` registers an `android.media.audiopolicy.AudioPolicy` with one mix:
  `ROUTE_FLAG_LOOP_BACK_RENDER`, 16 kHz mono PCM, usages media, unknown and game,
  `allowPrivilegedPlaybackCapture(true)`. SystemUI holds `MODIFY_AUDIO_ROUTING`. Without the privileged flag the
  loopback was silent; with it, sample peaks were 9,000 to 17,600 in both microphone states. MEASURED: registering
  took 34 to 80 ms, on the capture's own thread. EXECUTED: no privacy indicator in the status bar; the deep buffer
  output counted 0 underruns. NOT RUN: offloaded and MMAP players, which a new policy may reroute. A 16 kHz copy ends
  the spectrum at 8 kHz.
- `SpectrumBands` takes the first six audible reads (about 0.1 s) in before it shows any. Before (v329), music already
  playing pinned every peak to the top at each wake; after (v330), three wakes with the microphone off did not.
- **Styles.** Halo (stored 2) became Bloom, so a stored Halo opens as Bloom; Spectrum is 3. EXECUTED (v329,
  screenshots, real playback): both, in both layouts, at the default and the largest size, and on the always-on
  display. Multicolor was seen with the phone's neutral (Spritz) theme only. Their frame cost: NOT RUN.
- **Clock sheet tabs.** `PickerSizeTab` glided the sheet's height by writing the picker's state each frame, which laid
  the sheet out again each time, and fought the picker's own transition. Heights are now recorded once for all tabs
  (`PickerSliderApi.recordSheetHeights`, `sheetHeightsWith`, desk-tested), and the picker's own transition moves the
  sheet. Color's height counts its content too (view id `clock_floating_sheet_color_content`), so it is not cut off.
  MEASURED from screen recordings of the same tab taps: before (v326), the sheet jumped in one step with gaps of up to
  787 ms between frames; after (v327), each switch took about 20 steps over about 200 ms, longest gap 15 ms. EXECUTED
  (v328): rapid switching settles on every tab at full height. NOT RUN: the stock clocks' Size tab, a dark theme change
  with the sheet open.
- **Headline's thumbnail.** Its lines are justified to the tile (`ClockThumbnail.justified`). `Paint.reset()` keeps the
  text alignment on this build, so a shared paint let one tile's text spill into the next; each draw has its own.

### Large player: room above the lock icon, and larger controls (v331, v332)

- **Cause of the overlap.** The height cap was worked out once per composition of `MediaKt.Media`, and the lock screen
  passes its modifier marked unchanged, so a later, smaller room was ignored. MEASURED before: the same card ended at
  1644 px in one wake and at 1722 px in another. The room is now a Compose state (`LockScreenLargePlayer.Fit`): read
  as the card is positioned and up to four times a second while the shade window draws, taken only once two readings
  agree, never while dozing; the unchanged marks are taken off. With too little room the card keeps SystemUI's
  `Default` presentation (`LargePlayerLayout.largeFits`, desk-tested).
- `LayoutCoordinates.isAttached` is not in SystemUI (R8 removed it): with it the fit did not install (v331).
  `boundsInWindow` is, and throws for a card no longer laid out.
- **Controls.** `LargePlayerControls` replaces `MediaKt.Navigation` with one view for the lock screen's `Large` cards,
  and leaves `PlayPauseAction` and `SecondaryAction` out there, driven by the card's own view model. SystemUI's play and
  pause are animated vectors that stay on their first frame, which is the other picture, in a plain view, so
  `PlayPauseGlyph` is drawn in their place; an app's own picture is kept.
- EXECUTED (v332, Spotify, lock screen): pause, play, next, a drag on the seek bar; the option turned off and on with the
  player showing; the card ended 48 dp above the lock icon through three wakes, a new notification and the shade
  pulled down and back; the shade's player unchanged; the long-press menu covers the controls. MEASURED over 8 s, twice
  each: 50th/90th/99th percentile frame 14/15/19 ms with the larger controls and 14/15/18 to 19 ms with SystemUI's, at
  most one janky frame in about 1,000. NOT RUN: the largest display size, two players at once, TalkBack, right-to-left
  languages, players without a seek bar.
- v334, after review: no measuring while the large player is off; a scrub the media stops taking ends; the middle buttons
  close up before any falls under 48 dp (desk-tested). EXECUTED (v334): a shade held half open leaves the card's size
  alone. Desk tests: 209 pass.

### Large player: expressive controls (v335 to v338)

- Previous, play and next alone share the row (`LargePlayerButtons`, dead zones of 20 dp or more between their targets,
  desk-tested at 348 and 384 dp). The additional actions take the place of `MediaKt.PlayPauseAction` in the title row,
  composed only where the card has a play model and its layout is `MediaCardActionButtonLayout.WithPlayPause`; otherwise
  they stay in the row.
- **Click as the finger lifts.** A plain view posts its click, by when `BrightLineFalsingManager` has already scored the
  touch as a generic gesture; a few of those made "bad history" and it turned real taps down. MEASURED (v335, v336,
  injected taps): 3 of 16 and then 7 of 16 presses lost, against 0 of 16 with SystemUI's layout. Clicking within
  `ACTION_UP` (v337): 1 of 32 lost, with no "bad history".
- **Taps that slide.** `SingleTapClassifier` rejects a tap that moves over 8 dp, and the taps after it with it.
  `LargePlayerControls.trustPresses` replaces `isFalseTap`'s answer, only within a large button's own click and only
  while `isProximityNear` is false. EXECUTED (v338): a press sliding 22 dp counts, as do those after it; one that slides
  off the button does nothing; a tap in the dead zone does nothing. A covered phone: NOT RUN.
- EXECUTED (v335 to v338, Spotify, screen recordings): the cookie and pill morph, press and give, the skip glyph's slide,
  the drag's time pill, the glide after a skip, the buffering spinner, new colours with a new track. MEASURED over 8 s,
  twice each, playing: SystemUI's process used 8.6 and 8.8 s of CPU time with the new controls, 8.4 and 8.7 s with its
  own; janky frames 3.8 to 4.0% against 3.1 to 3.3%. Desk tests: 211 pass. NOT RUN: the settings page's new preview on
  the phone, haptics by feel, TalkBack, players with app-made skip actions or without transport controls.

### Waking with the large player and the visualizer (v339 to v344)

- **The card's height snapped about 0.75 s into a wake.** On the way to the always-on display the card already stands
  lower while the display is still `STATE_ON`; that place was taken for the lit one, so the next wake opened too short
  and corrected itself. `LockScreenLargePlayer.Fit` now reads only while `PowerManager.isInteractive`, and a new room is
  glided to over 300 ms. MEASURED on screen recordings (Pixel 8 Pro): one frame differed by 15.8 of 255 at 748 ms before;
  four wakes of v344 have no change above 2 after 420 ms.
- **The visualizer went flat and then sprang up.** The outline was blended toward levels not yet heard, and the capture
  opened within the wake. The capture now opens 700 ms after it, the outline holding until then, and what is heard is
  blended in over 350 ms.
- **Less work.** The buttons' entrance, hidden by SystemUI's own reveal of the card, is gone, and with it a layer per
  button; the playing cookie is one GPU layer that is turned; it and the seek bar's wave stand still for the first
  500 ms; the card's place is not read every frame; the visualizer's gradients are made in 16 steps of the way rather
  than each frame.
- MEASURED cost, CPU cycles of SystemUI's process per wake (simpleperf, three wakes each). With the big cores held to
  about 1.16 GHz by heat: v338 3,023 and 3,027 million, v344 2,894, both features off 2,768. At 2.9 GHz: v344 3,263
  against 2,775 off. One run each for v344, so take the difference as modest.
- **Heat decides the frame rate, not the module.** Frames drawn in the first 600 ms of a wake, both features off: 50 and
  58 with the cores free, 35 and 30 at 1.1 GHz. With both on (v344's predecessors): 56 to 60 and 25. Compare builds only
  at the same `scaling_max_freq`.
- EXECUTED: the visualizer off the always-on display, three quick sleeps and wakes, both while playing. NOT RUN: Bars,
  Bloom and Spectrum through a wake on the phone, the glide seen in a recording.

### Several players with the large player, pulse only on the lock screen (v348, v349, `CP4A.261205.008.B2`, 2026-12-26)

- **Cause of the tiny second player.** `MediaKt`'s `PagerContent` lays the cards out in Material's
  `CarouselKt.HorizontalCenteredHeroCarousel` with an 8 dp gap and small items of up to 48 dp, and `Card` draws every
  card but the current one as `MediaPresentationStyle.Thumbnail`, a disc. Beside a tall card that is a stray bubble.
- **`LargePlayerDeck`.** While the lock screen's `Large` `PagerContent` composes, the carousel's gap and both small
  sizes are 0, so a card is as wide as the lock screen allows. `Card`'s two presentations are
  both `Large` there: left alone, a card on its way in or out shrank in height too and the notifications under it jumped
  (seen in v348). The other players are records composed after `MediaKt.AppIcon`, in the same header box; a tap calls
  `MediaViewModel.onCardSelected`, whose `currentIndex` the carousel's own effect scrolls to. At most three are shown.
- EXECUTED (v349, Spotify and YouTube Music, screen recording): a tap on the record, a swipe back, both at a constant
  height; Large controls off; Full screen style and the shade keep SystemUI's carousel. MEASURED once each over 4 s:
  SystemUI's process used 399 ticks with the playing card in front and 452 with it behind the paused one. NOT RUN: three
  or more players, right-to-left languages, TalkBack, a long output device name beside three records.
- **`LargePlayerSwap`: how one card gives way to the next (v357 to v363).** With no gap and no small size, Material's
  carousel is a straight curtain. Its item mask (`CarouselItemDrawInfoImpl.getMaskRect`, which both the item's layer and
  its clip draw by) is drawn in on every side by up to 7 dp while a card shows less than all of its width; what is on
  the card fades and shrinks through a layer on `CardForegroundContent`'s modifier (`CardForeground` has one too, but it
  is handed null and never used). Only the lock screen's carousel has a smallest size of 0, which tells its items apart.
  The inset and scale follow a `SpringFollower` on the expressive fast spatial spring, so a card lands with a bounce;
  the carousel's scroll and fling take the default spatial spring. `PagerState.scroll` only hands on to
  `scroll$suspendImpl`, and a hook on it never ran for a tap (v361, inferred: built into its caller); the hook is on the latter.
- EXECUTED (v362 and v363, screen recording, frame by frame): record tap both ways, slow swipe, fling, and a drag let go early,
  which springs back; the shade keeps its small preview card. The tap's movement took about 0.14 s before the spring
  and 0.24 s with it. NOT RUN: as above, and reduced motion.
- **Cards wiping back and forth.** Seen once (v350, first wake after a module reload that followed the camera over the
  lock screen): the card changed about every 0.8 s, from before any touch. NOT REPRODUCED in some 15 scripted runs since.
  From the bytecode: `MediaRepositoryImpl.currentCarouselIndex` is shared by every `MediaViewModel`, each carousel
  scrolls to it and writes it as it passes a card, so two alive at once and moving opposite ways overrule each other.
  `LargePlayerDeck.chosen` lets no carousel change the card within 1.2 s of another's change. That this was the cause is
  inferred, not observed.
- **Pulse.** `EdgePulse.onLockScreen`: the keyguard is locked, the shade's window is visible (it is not while an app
  occludes the lock screen) and the display is lit or dozing. A partial wake lock is held for a pulse on the always-on
  display. EXECUTED (v349, test notifications): lights on the always-on display and the lock screen; not on the home
  screen, in Settings, or over the camera opened from the lock screen (two posts). NOT RUN: an unlock in the middle of a
  pulse, a phone with no screen lock.
- XAX, BBC and XAX-MCP: not used by this module, so there are no pins to check.

### The large player: over the lock icon, and swiped small (v365 to v371, `CP4A.261205.008.B2`, 2026-12-26)

- **Cause of the overlap.** A smartspace line appearing pushes the card down at once, while a new height waited for the
  250 ms settle, two equal readings and a 300 ms glide. MEASURED (v365, line hidden and shown by a debug build): the
  card's bottom went from 2002 px to 2134, 12 px from the lock icon, for about 0.52 s. `Fit.hold` now cuts the card to
  the room it has as it is placed. MEASURED after (v366): one placement at 2134, 26 ms in the log and one frame in the
  recording, then never past 2002. Growing still waits and glides.
- **`LargePlayerSwipe`.** Touches are read at the window root's `dispatchTouchEvent`. That is
  `SceneWindowRootView`; `NotificationShadeWindowView` exists too but never ran here (v366, v367). A
  vertical swipe that starts on the card and goes the way it can is taken with a cancel to SystemUI; all else passes.
  Behind the open shade the lock screen's card has no bounds (seen in v370). Behind the unlock screen, an overlay, it is
  expected to keep them, so no touch is taken while the window's `SceneInteractor` lists any overlay.
- **Handover.** SystemUI draws the scenes of `Large` and `Default` over each other while the card changes size (seen in
  v368). `LargePlayerSwap.changed` fades the old one's controls out before the new one's come in.
- EXECUTED (v368 to v371, screen recording): slow swipes and flicks both ways, a short drag springing back, small kept
  through a sleep and wake, sideways swipes between players, a swipe down on the large card opening the shade. No swipe
  unlocked the phone. NOT RUN: the unlock screen (the phone was kept unlocked by a trusted source), the seek bar, one player only, TalkBack, landscape, reduced
  motion, Pixel 11 Pro. The small size is not kept over a SystemUI restart.

### The large clock snapping as the display wakes (v372 to v375, `CP4A.261205.008.B2`, 2026-12-26)

- **Cause.** SystemUI's always-on place, moved and scaled for burn-in (scale 0.942 asleep, 0.9 awake here), puts a tall
  clock past the floor above the sensor, so `ClockFacePlacement` lifts it. The lift was applied to the glide's current
  position rather than to its end, so the clock stuck to the floor, sank as the burn-in scale eased out, and left it at
  full speed. MEASURED (v372, Hyper clock, Pixel 8 Pro, recording at half size): top 94 to 106.6, then to 92.6 px within
  4 frames. The always-on place is now held on screen first (`heldOnScreen`) and the clock glides to and from that.
  MEASURED after (v374): 108.9 to 91.5, never down, at most about 1.3 px a frame.
- **Resize after a wake.** SystemUI draws the clock faces into the picker's previews too (here at scale 1.0), and those
  overwrote `restedScales` and the room, so a face built while the display dozed was 1756 px tall and grew to 2002 once
  awake. Only the lock screen's window writes them now, and `restedRoom` is given to a new face with the scale.
  EXECUTED (v375): width setting changed and put back while dozing, then woken; the clock kept its size.
- The first wake after SystemUI restarts still learns both, as before.
- **Every clock.** All large faces share this placement. MEASURED (v376, a debug build logging it each frame; one wake
  and one sleep each): all eight styles at their default, at the largest size, and at the largest size in the lowest
  position, iOS also with its always-on place at the top. None moved backwards, stepped while the doze held still, or
  went past the floor. Each clock handed to SystemUI's place stayed within 1.6 px of `AodClockMotion`'s curve. Widths,
  adaptive size, rotation and imported fonts: NOT RUN, nor was a Pixel 11 Pro.

### Charging effects redrawn as events (v378 to v385, `CP4A.261205.008.B2`, 2026-12-26)

- **Always-on display.** SystemUI does not draw `DeviceEntryIconView` there while the phone is kept unlocked, so its
  child, the ring, never showed. `ChargeStage` is a view at the front of the shade's window root, over the reveal scrim,
  visible only while not interactive. MEASURED: `Display.getState` stays `ON` about 4 s after going to sleep, so it goes
  by `PowerManager.isInteractive`; by the display's state the outline came 4 s late.
- **USB or a charger.** A computer's fast port reads as `plugged` 1 at first, so a connected `USB_STATE` makes it USB.
- **Room.** A first look sent energy up from the port through the bottom text and past Now Playing's chip. The chip's top
  is 96 px (32 dp) below the icon's circle (MEASURED, Pixel 8 Pro), so all is now held to 20 dp (`REACH_DP`).
- **Frames.** MEASURED (v385, no recording, 3 runs of 4 s each, wireless plug-in on the awake lock screen): 13, 0 and 1
  janky of 687, 590 and 585; 95th percentile 15 to 18 ms. SystemUI main thread 217 to 285 ms/s, against 125 to 185 with
  the effects off.
- **Long life is not "held".** A Pixel 11 Pro with the limit on tells charging state 4 while still charging at 48%
  (`dumpsys battery`, a real charger), so v388 called it done; v389 asks the status and level too. EXECUTED on that phone
  (v389, same build ID, simulated broadcasts, recorded): each source, 90% recalibrating, Adaptive at 80%, too warm awake,
  wireless and too cold on the always-on display, and the large clock's wake, one glide up. MEASURED there: 11 janky
  frames of 1,838. SystemUI's own "Use Extreme charging" button covers its own line, and the module's, with or without
  the module's line.
- **Extreme charging** ("bodega" in the code). SystemUIGoogle's `BatteryChargingRepository.setBodegaEnabled` sets the mode
  through `PowerExtManagerImpl` and keeps it in `Settings.Global` `bodega_enabled`, which its own flow observes;
  `handleDeviceUnplugged` clears it. A Pixel 8 Pro on the same build has no such key. The module only reads it. Android
  offers the mode at 50% and below. EXECUTED on a Pixel 11 Pro (v390, v391) by writing that key alone, at a
  simulated 60%: plugged in with it on, turned on while plugged in, always-on display. NOT RUN: the real mode.
- **Hand-overs (v393).** Seen frame by frame on a Pixel 11 Pro (v391): the energy crossed the shape coming out, on the
  always-on display the shape shrank inside the outline fading in, and at sleep it dropped to its dimmer strength, or
  vanished with the always-on effects off, in one frame. Now the energy and the shape are never out together
  (`ChargeShowTest`), an act that finds the shape out goes on from it (`ChargePose.easeFrom`), and strength, burn-in shift
  and radius ease over 300 ms. EXECUTED (v392, v393, simulated broadcasts, recorded): plug-in, unplug awake and on the
  always-on display, sleep midway and as the shape leaves, wake, a warning midway, always-on effects on and off.
  MEASURED, plug-in then sleep, 2 runs of 6 s each: 95 janky frames of 2,668 with the effects, 64 of 2,605 without.
- **With music (v397).** The charge no longer waits for the music to stop: the music parts round it (docs/lock-icon-effects.md,
  "Both at once"). EXECUTED with a test tone and simulated broadcasts, recorded: on a Pixel 11 Pro all four styles in both
  layouts, minimal icon on and off, cable, USB, wireless and Extreme, music starting and stopping mid-event, sleep, wake,
  unplugging awake and on the always-on display, always-on effects on and off; on a Pixel 8 Pro the wave in both layouts.
  NOT RUN: a finger or a face unlocking with both on, a real wireless or USB charger with music.
- **The icon goes before the screen does.** On a Pixel 8 Pro that is unlocked, SystemUI hides `DeviceEntryIconView` on sleep
  about 125 ms before `ACTION_SCREEN_OFF` arrives (MEASURED, v395), and fades it in again on wake. `VisualizerRing` now looks
  before each draw of the window and hands over to `ChargeStage`, the music too (v396), and the stage fades out on wake (v397).
- **Two-line text.** With it on, SystemUI's line wraps awake, inside a view of fixed height, so no layout runs and
  `IndicationLine` kept its old gap and overlapped it; it now also follows the text (v391). MEASURED, 8 s each: 20 janky
  frames of 1,749 with Extreme charging, 24 of 1,906 by cable, 23 of 1,837 with the effects off.
- **The dark circle behind the fingerprint** is SystemUI's `device_entry_icon_bg`; it stays with the module's icon effects off.
- **Warnings.** SystemUI's line tells no battery health warning: at most the level ("60%") on the always-on display,
  nothing awake (seen in v386 for health 3, 4, 5 and 7), so the module's line now writes each out.
- **Faking any state.** `am broadcast -p com.android.systemui -a android.intent.action.BATTERY_CHANGED --ei plugged 1
  --ei level 80 --ei status 4 --ei android.os.extra.CHARGING_STATUS 4 ...` as root reaches SystemUI alone, charging state
  included; `USB_STATE --ez connected false` likewise. `dumpsys battery reset -f` brings the real one back.
- EXECUTED on a Pixel 8 Pro with such broadcasts (screen recordings): plug-in by cable, USB and wireless; 80% reached and
  held; 90% with the limit on; Adaptive Charging waiting at 80%, going on at 90% and full (v387);
  too warm, too cold, over voltage and battery fault, awake and too warm and too cold on the always-on display (v386, v387); unplugging by USB; a sip while charging; sleep and wake; wireless plug-in on the always-on
  display; the picker's preview, both looks. NOT RUN: a real plug-in, a real wireless pad or a real recalibration, a real
  warning or Adaptive Charging night, animations off, music starting over an event, a locked (untrusted) phone.

## The large player's wake and swipe, the icons' tap, and the carrier name (v398 to v402, `CP4A.261205.008.B2`, 2026-12-30)

- **Stopping short on a wake, cause.** `Fit.hold` cut the card to the room at the place a wake starts it from, and only
  `measure` let it grow: 250 ms of settling, two equal readings, a 300 ms glide. MEASURED (v398, probes): the card's top
  went from 948 to 643 px in about 0.4 s with the height held at 351 dp, and the glide to 453 dp began some 380 ms after
  it had come to rest. A card once cut now takes the room it has at each placement (`LargePlayerLayout.held`).
  EXECUTED (v399, v401, screen recordings): it grows as it slides up, with no stop.
- **Swipe, causes.** The drag ended at 210 dp while SystemUI's small card is 176 dp (`Media.DEFAULT_HEIGHT`, now read), so
  the rest was a jump; and the whole scene of the large card was faded, taking along the title, the app's icon and the
  output chip, which SystemUI draws there for both. Only this module's own controls fade now, by the card's height too.
  Let go, the card goes to either end on one spring at the finger's speed.
- SystemUI's small presentation is taken on within 12 dp of the end. Taken on at the start of the way (v399) SystemUI
  clipped the title's top; with the small card uncapped (v400) it jumped to the large one's height for some 0.1 s.
- **The icons' tap.** SystemUI's click on the shelf calls
  `LockscreenShadeTransitionController.goToLockedShade(null, true)`; a notification's own passes its row. With
  `pixel_lock_screen_evolved_now_playing_art_shelf` on and the large card showing, the call makes the card small instead.
- **Carrier name.** After `com.android.keyguard.CarrierTextController.onViewAttached`, the view in `ViewController.mView`
  is taken where its id is `keyguard_carrier_text`. The name is a `TransformationMethod` over the view's own, so the text
  stays SystemUI's and clearing the name brings it back. The setting is secure `pixel_lock_screen_evolved_carrier_name`,
  checked on read and write: one line, no control characters, at most 50 UTF-16 units, blank for unset.
- EXECUTED (v399 to v402, screen recordings and screenshots): wakes with notifications; slow swipes and flicks both ways;
  the tap on the icons with the setting on, off, and with the card already small; small kept through a sleep and wake;
  the name set, changed, cleared, and kept over a hot reload; both settings from Wallpaper & style.
  MEASURED once (v402, three swipes): 824 frames, 5 janky, 18 ms median, 23 ms 99th percentile; not comparable with
  the earlier figures, taken over single drags.
- Known: flicked large, the title's top is clipped by SystemUI for about 0.15 s as it moves (seen in v402).
- NOT RUN: TalkBack, reduced motion, landscape, several players, a phone with a SIM or in airplane mode, a PIN-locked
  phone, Pixel 11 Pro.

## Optimisation pass over everything since PR 14 (v403 to v407, `CP4A.261205.008.B2`, 2026-12-30)

Pixel 8 Pro, Wave, horizontal, music playing, large player; SystemUI restarted before every set.

- **Cause of most of the cost: paths too large for the GPU.** Skia's path atlas takes a path of at most 1024 px a side and
  256 x 256 px in area. A larger one is drawn on the CPU (`SoftwarePathRenderer`, on `hwuiTask0/1`) and uploaded, every
  frame. Over the limit were the row's wave (both sides in one path), the wave and Bloom rings, Bloom's hills, and the
  seek bar's wave late in a track. Each is now drawn in pieces: a side, a quarter, or 900 px. A quarter of Bloom, being
  translucent, is cut only between whole pixels; on the way to the always-on display it stays whole. `hwuiTask` took 12%
  of SystemUI's cycles (v403) and none that showed in any style after (v406). No seams in screenshots at 1.7 to 3 times.
- **Hooks.** A call let through as it came (`replaceArguments`, `around`) goes on without its arguments being copied.
- **Allocations.** `until ... step` made two objects per pass of the FFT and per frame of the play glyph; the glyph's path
  is kept while it does not change; the charge's outline is worked out once a frame, not twice; Bloom's hills and the row's wave
  are worked out once for both sides.
- MEASURED, v403 and v407 installed in turn, twice each, two 5 s runs per install, means of four:

| | v403 | v407 |
|---|---|---|
| CPU cycles, SystemUI, 5 s | 6.18 G | 5.08 G (-18%) |
| CPU time, SystemUI, 5 s | 5,039 ms | 4,166 ms (-17%) |
| Frames, median / 90th / 99th percentile | 11-12 / 13-14 / 17-19 ms | 10-11 / 13 / 17-21 ms |

- MEASURED once each: this module's sampled allocations with music, 909 KB to 520 KB in 6 s; charging with music, 11.16 G to
  9.97 G cycles in 7 s (v406); three swipes, 16.5 G to 15.8 G (v406), within what one run can tell; always-on display, 20 frames and
  2 KB in 7 s before, not touched. Patches installed in 39 ms before and 37 ms after, no real change. The APK is 848 bytes larger.
- Left alone: the charge's own shape is still over the limit, for the seconds an event plays. A swipe composes the card
  anew each frame as its height changes, 1.5 to 4% of the CPU time while a finger moves it; measuring only would need more of
  Compose's internals.
- The secure setting `..._clock_subject_edge` reads 0 or 264 from one SystemUI start to the next, on v403 too: which comes
  first, the clock or the photo's subject. Only the picker's preview of an adaptive clock reads it. Not fixed here.
- EXECUTED (v407 unless noted): wake; swipes slow and flicked, both ways; the tap on the icons; Full screen and Both; edge
  pulse; plug-in by cable, USB and wireless (faked) with music; all styles in both layouts (lit v404 to v406, always-on in part, v404);
  unlock; carrier name; picker preview of Wave and Bloom, its unlock burst included. Unit tests: 246, 0 failures.
- EXECUTED afterwards (v407, screen recordings), on a Pixel 11 Pro and a Pixel 8 Pro unless one is named:
  - Pixel 11 Pro: wake, sleep, always-on display, music with a real charger. MEASURED: 1 janky frame of 402 and 1 of 378,
    5 s each, three players and music; 99th percentile 16 and 13 ms.
  - Several players: three sessions of a throwaway app beside YouTube Music. The records, a tap on one, a swipe between cards
    large and small, shrinking and growing; pause and next reached the player shown (Pixel 11 Pro).
  - Extreme charging (Pixel 11 Pro): by writing `bodega_enabled`, with the phone really charging, and as a simulated plug-in:
    bolts, star, unplugging, always-on display, all with music. The real mode, turned on by SystemUI's button: NOT RUN.
  - A refused fingerprint (Pixel 11 Pro): a throwaway build called `onAuthenticationFailed` on a receiver made round SystemUI's own
    callback. Red ring and dimming, circular Spectrum and horizontal Wave; nothing plays on the always-on display, as written.
    A trusted (unlocked) phone listens for no finger, so the Pixel 8 Pro had none to refuse. A real wrong finger: NOT RUN.
  - Tilt: a throwaway build added a made-up lean to the sensor's readings. The subject and the clock move over a still
    background on both lock screens, and on the Pixel 8 Pro's home screen. Tilting by hand: NOT RUN.
  - Animator duration scale 0: every state arrives at once and is right. FOUND in v407: shrinking the large player left the card
    without its title for about 0.1 s. `LargePlayerSwap.changed` faded the small card in whatever the scale; now it does not
    with animations off (v410). EXECUTED on both phones, animations off and on: the title is there in every frame.
    Unit tests: 246, 0 failures.
  - Landscape: SystemUI keeps the lock screen upright; locked from a landscape app it is right. Forced on its side
    (`wm fixed-to-user-rotation enabled`, Pixel 11 Pro) the large player runs off the bottom, and all is right again after.
