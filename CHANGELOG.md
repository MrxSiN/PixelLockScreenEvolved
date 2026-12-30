# Changelog

## 0.1.1 — 2026-12-30

### Added

- **Album art** (Visualizer page, off by default): while music plays, its art takes
  over the lock screen, as a **Large player** grown out of Android's own, **Full
  screen** as a dimmed wallpaper, or **Both**. The page previews each.
- **Notification pulse** (Lock screen list, off by default): the screen's edge glows
  in your wallpaper's colours as a notification that would alert arrives.
- Charging effects: **Extreme charging** (Pixel 11 Pro) has a look of its own. Jagged
  bolts race round the lock icon, then a sharp star fills in two colours.
- Charging effects: two more details, both off by default. **Peak power** is the
  most that flowed into the battery since plugging in, and **Charger's limit**
  the most the charger can supply, which is not what flows. With **Power now**
  (was Power) the line reads "18 W now · 22 W peak · 30 W charger". The peak
  leaves out the first 20 seconds after plugging in.
- Depth effect: **Move on home screen too** (Motion page, off by default) moves
  the wallpaper's layers with the tilt on the home screen as well. A home
  screen with a photo of its own gets that photo's layers, found the same
  way as the lock screen's. No clock moves there.
- Music visualizer: two new styles. **Bloom** layers soft scalloped shapes that
  swell and turn with the bass, mids and treble; **Spectrum** is an analyser
  with peaks that hold and fall.
- Album art: the large player has **larger, expressive controls**. Play is a
  scalloped shape that turns while music plays and becomes a wide pill when
  paused; previous and next stand well apart from it, and a tap between them does
  nothing. Like, shuffle and the rest moved up beside the title. Everything gives
  under the finger and springs back, and presses made on the move count even if
  the thumb slides a little. Turn **Large controls** off on the Album art page for
  Android's own layout.
- Album art: with **several players**, the large player keeps the whole width and
  shows the others as **small records** of their album art beside the app icon.
  Tap one, or swipe, and the two cards pull apart, one narrowing to a pill as the
  other grows out of one, then spring back to full size.
- Album art: **swipe the large player up** to make it Android's small one, so the
  notifications under it can be read on the lock screen, and **down** to make it
  large again. It follows your finger, and stays small until you swipe it back.
- Album art: **Tap notification icons to shrink the player** (Album art page, off by
  default). A tap on the notification icons under the large player makes it small,
  so the notifications can be read there. With it off, or with the player already
  small, the tap opens the notification shade as before.
- **Carrier name** (Lock screen list): show a name of your own at the top left of
  the lock screen in place of the carrier's, "No SIM" text included. The shade and
  Quick Settings keep the carrier's. Changes apply at once.
- Waking from the always-on display with the large player and the visualizer is
  calmer: the player opens at its right height, later changes of height glide,
  and the visualizer flows from its still outline into the music instead of going
  flat and springing up. Both also do less work while the screen wakes.

### Changed

- Charging effects: **redesigned, with no ring standing there all the time.**
  As you plug in, energy flows in round the lock icon, a Material shape blooms out
  from behind it and fills like a liquid, then it goes out of sight, coming back
  for a small sip now and then and as the screen wakes. A **charger's cable**
  (wavy lines, a burst), **USB** (blocks, a rounded square) and **wireless**
  (closing arcs, a flower) each have their own look. It all stays clear of text,
  chips and notifications.
- Charging effects: with **Limit to 80%**, 80% is full. When Pixel charges past it
  to recalibrate, the full shape fills once more, and the details line says so.
- Charging effects: the details line puts the USB speed first: "480 Mbps · File
  transfer".
- Music visualizer: Bloom takes the place of **Halo**. The colour that was called
  Spectrum is now **Multicolor**.
- Notification pulse: it plays **only on the lock screen and the always-on
  display**, no longer over apps or the home screen.
- Music on the lock screen takes about a sixth less processor time (Pixel 8 Pro, wave
  style): the visualizer and the seek bar's wave are now drawn wholly on the GPU.

### Fixed

- Large player: it stopped short for a moment on waking with notifications
  under it. It now grows in one motion.
- Large player: it jumped and went blank for a moment as it was swiped small or large.
  Now it goes all the way to the small size under your finger and carries on at its speed.
- Large player: it no longer covers the fingerprint area for half a second when the
  weather line appeared above it.
- Large player: with animations off, it no longer loses its title for a moment as it is
  made small.
- **Music visualizer and Charging effects show together.** The music used to hide the
  charge. Now it opens up round the charge's shape, in every style and layout, and closes
  in again after, on the always-on display too.
- Music visualizer: on a phone that is unlocked, where Android hides the lock icon as the
  screen goes off, **nothing showed on the always-on display**, and the charge blinked out
  for a moment on the way there and back. Both now go over smoothly.
- Charging effects: **nothing overlaps or jumps any more.** The energy sinks in behind the
  lock icon before the shape comes out, and leaves only once the shape has gone. Falling
  asleep, waking, a warning or unplugging go on from the shape as it stands, and on the
  always-on display it settles into the resting outline.
- Charging effects: the details line **no longer runs into Android's charging line** where
  that takes two lines, as "Extreme charging" does.
- Charging effects: with the 80% limit on, a phone that says "long life" all the way up
  (Pixel 11 Pro) **no longer counts as finished** below 80%, nor while it recalibrates past it.
- Charging effects: battery warnings (too warm, too cold, charger voltage, battery
  fault) and paused charging are now **written out**; Android's line does not tell them.
- Charging effects: **nothing showed on the always-on display** where SystemUI
  hides the lock icon there. The charge now shows there regardless, and plugging
  in, filling up and unplugging play there too.
- Large clock: **it no longer snaps into place when waking from the always-on
  display.** After a while asleep, a tall clock sank a little and then jumped up;
  it now glides straight to its place. It also no longer changes height just after
  a wake that follows a clock setting change.
- Album art: **the large player could still reach the fingerprint sensor.** It now
  follows the room above the lock icon as that changes.
- Album art: **a second player squeezed the large one** and showed as a tiny
  bubble beside it.
- Music visualizer: **it no longer depends on the microphone.** It hears what the
  phone plays itself, so it also moves with Microphone access turned off.
- Clock sheet: **switching between tabs stuttered**, and the Color tab was
  sometimes cut off.
- Clock page: the **Headline** clock's thumbnail was misdrawn, and could spill
  over the tile beside it.
- Depth effect: **Tilt motion made the lock screen and home screen drop frames**
  while swiping. The layers now stand still while the screen is touched and for
  a second after, move at about 60 frames a second, and take less of the GPU
  for each frame. A module update no longer leaves the old version's motion
  running beside the new one.

## 0.1.0 — 2026-12-09

### Added

- iOS clock: **its place on the always-on display**, in the clock sheet's
  Position tab. **Top** (the default) keeps it where it stands on the lock screen, as
  iOS does, moved a few dp each minute against burn-in. **Middle** leaves it
  where Android puts its clocks, with At a Glance either under it, as before, or
  at the top, as Pixel's own clocks show it.
- **Your own clock font and type**, in the clock sheet's new **Custom** tab, for
  every module clock but Dot: import a TTF or OTF font, and set the weight,
  height, width, spacing and opacity of the time; the iOS clock also takes an
  outline, gradient and alignment. The Custom tab's weight wins over the
  Style tab's width cut. Poster sets its time line in it and leaves its
  height to the size slider. The preview and the lock screen
  follow each change at once.

- Depth effect: **Clock layer** stands the clock in front of everything,
  behind the subject, or behind what the depth map finds near it too.
- Depth effect: **Move wallpaper layers** moves the photo itself in layers
  with the tilt (2.5D), side to side and toward you, the subject most and the
  background not at all, filled in where a layer moves off. **Motion
  strength** sets how far everything moves.
- Tilt motion follows the phone smoothly, frame by frame, and glides back to
  rest as the lock screen goes; a still phone draws nothing.
- The subject's editor has **Pick**: tap a whole subject to send it behind the
  clock or bring it back.
- Picker pages: the Depth effect page is grouped into Subject, Clock layer,
  Foreground, Subjects, Readability and Motion, and every page ends with **Reset to defaults**.

### Fixed

- Picker pages: rows and sections shown or hidden by a setting (the
  Spacing slider as the visualizer style changes, a feature's options as it
  is turned off) fade and slide into place instead of jumping, and rows
  greyed by a switch fade to grey; the section under a hidden row no longer
  jumps up over it while it fades.
- Charging effects: the preview's Lock screen / Always-on switch cross-fades
  the two looks instead of cutting.
- The Position tab no longer stutters as the sheet switches to or from it:
  its touch zone no longer changes size every frame, which made the sheet
  measure itself again on each one.
- Five tabs fit across the clock sheet's toolbar; the last one ran off its
  end.

- At a Glance under a large clock keeps to the clock frame by frame as the
  display goes into and out of the always-on display. It used to fall a third
  of a second behind and slide over the clock, and to glide across the clock
  from the top as it first showed on the always-on display.
- The clock no longer jumps in size as its animation ends when the first
  notification comes or the last goes. A face SystemUI had just built learned
  the scale the lock screen draws it at only 0.25 s after it arrived, and
  resized itself in one frame (up to 27 px taller and 12 px lower) as the morph
  landed. It now learns it within a few frames and eases there.
- When notifications come back (the first one arrives, or the lock screen's
  notifications are turned on again), the clock no longer rises up to 100 px
  toward the scene's slide and then drops back in one frame: it waits for the
  slide and moves one way, straight to its place.

### Performance

- Picker pages: the Music visualizer and Charging effects previews ask for
  60 frames a second (the full rate while the page scrolls), and the
  visualizer preview draws nothing between plays; each of their frames
  redraws the whole page. Music visualizer page, Pixel 8 Pro: median frame
  9 ms to 5 ms, GPU about 2 ms instead of 4 to 7.
- Start-up: the host check looks up each class and its methods by name once
  instead of scanning every method per contract (SystemUI about 127 ms to
  33 ms), and the compatibility report is written on a background thread.
  Each process logs how long the check and the patches took.
- The At a Glance preview formats its time once a minute, and the Charging
  preview fits its line when it changes, not every frame.

### Changed

- Settings pages are reorganised. The clock sheet has **Position** and
  **Custom** tabs; the iOS clock's always-on place and its At a Glance there
  moved from the Always-on display page into Position, and the Always-on
  display page's clock colour is gone (the Clock sheet's Color tab sets it).
  Sections no longer fold behind arrows. **Depth effect → Motion** is a page
  of its own with SystemUI's own preview, tilting as the lock screen does.
  The Always-on display preview shrinks as the page scrolls, as Wallpaper &
  style's do; Music visualizer, Charging effects and At a Glance have pinned
  previews, and pages that preview more than one screen choose it with a
  toggle at the preview's right. The Depth effect page pins SystemUI's
  lock screen preview with the subject in front of the clock, so each choice
  shows at once, and its sections read Subject, Clock layer, Foreground,
  Subjects, Readability and Motion. At a Glance previews a sample card, so
  hiding it always shows. Music visualizer and Charging effects sit together
  under **Visualizer**, and their small previews stay whole as the page
  scrolls. The Lock screen list reads Depth effect, At a Glance, Visualizer,
  Always-on display, Double tap, then Compatibility & diagnostics apart.
- Depth effect: the Subject section is a status card with **Edit subject**
  and **Detect again** buttons, in place of rows that looked like settings.
- Music visualizer: the five tuning sliders are two cards, **Shape** (size,
  thickness, and spacing for the styles it changes) and **Response**
  (sensitivity, smoothing).
- Charging effects: **Show charging details** has a switch for each detail:
  power, current, battery temperature and USB connection.
- Smoother transitions: a clock sheet tab now fades in rather than appearing at
  once once the old one has faded, and choosing a tab no longer makes the tab
  bar jump. Opening and closing a page fades SystemUI's preview with the page
  (it stood over the main screen during the slide), the preview opens on the
  wallpaper rather than black, and SystemUI's clock fades in when it arrives.
- Clock rotation is retired; a stored turn is ignored and the clock stands
  upright.

- Compatibility & diagnostics: a feature that works on the phone now reads
  **OK**, with "Works on SystemUI 37: every host API it needs was found",
  instead of "Compatible" or "SystemUI managed / no module hook is needed",
  which read as if the feature were off. A feature that cannot work reads
  **Not supported**; the counts read "Features not supported" and "Optional
  APIs missing".
- Charging effects: the charge's line no longer shows the charger's rating
  ("of 27 W"), which is not what it delivers. It shows the power flowing in
  now, the current, the temperature and the USB details ("18 W · 4.5 A ·
  31 °C · File transfer"); with no current reading, no watts.
- Always-on display on phones with Android's own always-on wallpaper (Pixel 10
  and later, found from SystemUI's and the framework's own configuration, not
  the model): **Color** is now Android's own, blurred and dimmed, and the
  page's switch starts from Android's setting. Picking another style turns
  Android's off so the module's draws on a dark screen as on older phones;
  going back to Color turns it on again, so its blur is never lost. On other
  phones Color is now blurred too, to look the same (20 dp, 2.5 times the
  light, matched against a Pixel 11 Pro); the tiles and preview show the blur.
- Fixed: the always-on wallpaper showed nothing with one of Google's own
  clocks, since it only started once one of this module's clocks was built.
- The Always-on display page's preview is now Wallpaper & style's own lock
  screen preview, drawn by SystemUI and put into doze, over the always-on
  wallpaper: the same card, no outline, and the clock exactly as the
  always-on display draws it, Google's clocks included (they showed no clock
  before). The shortcuts and the disc behind the fingerprint icon are hidden,
  as on the always-on display.
- Fixed: after an update applied without a restart, a page of the picker's
  opened from the Lock screen list stopped following its own settings; on
  the Always-on display page the appearance stayed greyed out after the
  wallpaper was turned on, until the page was opened again.
- Charging effects: the line of watts, USB mode and speed, and port warnings
  moved from over the lock icon's ring to just above SystemUI's own charging
  line at the bottom, as one more of SystemUI's indication lines: same colour,
  type, shadow, fade-and-rise animation and transitions (always-on display,
  burn-in, unlock), and as close to it on the lock screen as on the
  always-on display. It now also gives the charger's rating beside the live
  power, the current and the battery's temperature; its figures are averaged
  and change at most every 15 seconds.
- The charge's line now changes the other way round: the old text drops
  away and the new one comes down from above, with SystemUI's own timings
  and curves.
- Charging ring follows Pixel's Charging optimization: Limit to 80% ends the
  track in a stop dot at 80% with the rest in reserve as dots; held there (or
  by Battery Defender) the wave rests and the stop breathes; Adaptive Charging's
  wait runs a light along the reserve. Holding is not shown as a pause.
- `CP4A.261205.008.B2` (December 2026) recorded and verified: every contract
  resolves, the DexKit relocations included. `CP4A.261105.040.A1`'s
  descriptions are retired, as they predate the indication line's contracts
  and that build can no longer be captured.
- **Compatibility & diagnostics** is now a page of its own, like the other
  Lock screen pages, instead of a popup: the picker's rows with each value at
  the end, a Report group with **Copy report** (and **Restore features** while
  Safe Mode holds any), and the API probes last. It reads the hosts' snapshots
  again as they change.
- Names a build renumbers or renames, found at run time by what they do
  (DexKit), now count as resolved, with the name they were found under,
  rather than as fallback signatures: on `CP4A.261205.008.B2` the 8 shown
  (the clock sheet's `$bind$13$1` lambda, now `$bind$16$1`, and
  `onDoubleClick`, now `onDoubleTap(Float, Float)`) were all of that kind. The
  page counts them as **Located at run time**; a fallback is again only one of
  a contract's own declared alternatives, and a test keeps the newest recorded
  build free of them.

### Added

- **Advanced always-on display** (Wallpaper & style → Lock screen →
  Always-on display): **Outline** and **Halftone** appearances; **Only the
  subject** for any appearance; wallpaper **Brightness**; the clock's own
  colour there, apart from the lock screen's; and **When battery is low**
  (Battery Saver, or 20% unplugged): keep, use least power (the default) or
  hide the wallpaper. A phone-shaped preview of the whole always-on display,
  with your own clock dozing on it, pinned at the top of the page at the size
  of Wallpaper & style's previews (the wallpaper switch sits in the toolbar to
  give it room), eases into every
  choice: appearance, subject, brightness, dot size, clock colour, and the
  low-battery look at a tap. Appearances are tiles of your own wallpaper drawn
  in each; clock colours are swatches.
- **At a Glance** (Wallpaper & style → Lock screen): hide SystemUI's At a
  Glance card (and Smartspacer's targets in it) under this module's large
  clocks, on the lock screen and on the always-on display apart. It fades with
  the clock's doze between the two; hidden on the lock screen, the
  notifications move up under the clock. Small clocks and Google's clocks keep
  the card.

- **Music visualizer** on the lock icon (Wallpaper & style → Lock screen):
  Bars, Wave or Halo around SystemUI's own icon while media plays, in the
  wallpaper's accent, white or its colours, with size, sensitivity and
  smoothing sliders. Fingerprint and face unlock pulse, ripple and shake it;
  the always-on display shows a still ring and captures nothing. Circular or
  horizontal layout, thickness and spacing, an optional minimal lock icon
  while playing, and a live preview on the page. Settings: secure
  `pixel_lock_screen_evolved_visualizer` and `_visualizer_layout`, `_style`,
  `_color`, `_minimal_icon`, `_size`, `_thickness`, `_spacing`,
  `_sensitivity`, `_smoothing`. Bars are lit capsules with peak caps over a
  glow; Wave is a filled body with an outline and a trailing echo; the
  circle turns with the music; the visualizer arrives by tracing the sensor's
  circle from the top; unlocking scans, bursts or glitches. Every style now
  follows Material 3 Expressive: flat tonal colour, pill bars, Material's wavy
  line as a ring or as rows fading in from the sensor, flat halo rings, and
  calm unlock steps (breathing ring, one ripple, shake).
- **Charging effects** on the lock icon (Wallpaper & style → Lock screen):
  Material's circular wavy progress indicator at the battery's level, filling
  with one ripple as power arrives and draining as it leaves; one line of what
  SystemUI's charging line does not say (watts, USB mode and negotiated speed,
  port warnings); a still arc on the always-on display. Settings: secure
  `pixel_lock_screen_evolved_charging_effects`, `_charging_details`,
  `_charging_aod`.
- Music visualizer: **On always-on display** switch (secure
  `pixel_lock_screen_evolved_visualizer_aod`, on by default).
- Burn-in protection for both on the always-on display: dimmer, thin strokes,
  moved with SystemUI's icon shifts, and turned, resized or slid a little
  each minute by a fixed walk.

### Performance

- Attaching the lock icon effects to the icon, which recurs as the lock
  screen comes back, takes about 3 ms instead of 10 to 11 (one settings
  observer instead of twelve; nothing registered while both features are
  off). Unlock steps and icon changes no longer allocate per event. Measured
  on a Pixel 8 Pro: [lock icon effects](docs/lock-icon-effects.md#measurements).

### Fixed

- The large clock could vanish from the lock screen and always-on display
  until the clock was chosen again, after a notification came and went within
  half a second: the size morph left a pre-draw listener behind that hid it
  every frame.
- The clock no longer vanishes for a moment and pops in at its new size when
  the first notification comes or the last goes: the arriving clock is drawn
  over the scene's fade from the first frame, with the depth effect's subject
  still in front, and hands over without a jump.
- When a notification goes as soon as it came (or comes as the last goes), the
  clock now turns back into the size it is returning to, instead of carrying
  on its way out and the other clock popping in about 0.4 s later.

## 0.0.9 — 2026-11-28

### Added

- Depth effect: the subject now stands in front of the small clock shown beside
  notifications, for module and Google clocks.
- Depth effect: brushed subject edits snap to the photo's own edges.
- Always-on display: **Dot size**, a seven-stop slider (3 to 9 dp cells,
  Standard is the old 5 dp) under the Dots appearance, with a live preview of
  your own wallpaper drawn by the always-on display's own shader at the size it
  will be on screen. The preview follows every stop dragged across; the setting
  (secure `pixel_lock_screen_evolved_aod_dot_density`) is kept on release and
  the always-on display follows it live.
- Subject editor: hold-to-compare with the subject as found, tool-coloured
  brush ring, and a confirmation before **Reprocess wallpaper** throws a
  subject and its edits away.
- **Subjects in front** on the Depth effect page: all subjects, or only the
  main one.
- **Depth map**: Depth Anything V2 Small (int8) runs beside BiRefNet, and the
  clock can be set at a plane in the photo rather than behind one cut-out.
- **Edit subject**: a brush over the photo, in a window SystemUI opens over
  Wallpaper & style, to add to the subject or erase from it.
- **Tilt motion**: the clock shifts with the phone's tilt.
- The depth effect on Google's own clocks, and in Wallpaper & style's preview
  of a photo before it is set.

### Changed

- Depth map: the depth only adds what is about as near as the subject and
  touches it, and only removes what the subject model was unsure of; changes
  narrower than a few pixels (the depth model's soft edge) are left out, and
  only the edges it changed are snapped to the photo. It used to cut a band out
  of the subject's hair and shoulders, stand walls just behind the subject in
  front, and leave the time half erased in blotches.
- Depth map: choosing it for a photo whose subject was already found runs only
  the depth model (about 1.4 s instead of 23 s; `SubjectMaskContract.KEY_MASK_KNOWN`).
- The segmentation service runs its models on half the phone's cores, so the
  phone stays smooth while a subject is found (UI jank 1.8% during a look
  against 5.9% idle, measured), at no measured cost in time.
- Waking from and going to the always-on display, the subject leaves and joins
  the time with the photo itself, in the shape of SystemUI's reveal, rather
  than by the doze: the time is never cut over black, never pops in front, and
  slides into place behind the subject.
- Changing clock size, the time slides behind the subject rather than showing
  through a half-faded one; when the time comes forward or goes back for
  readability, it eases over about 0.6 s.
- Subject editor redesigned (glass bars, grouped history, Done) with a
  choreographed entrance and a matching exit; its window is translucent so the
  exit reveals Wallpaper & style instead of cutting from black.
- Always-on Dots: on the way in and out the dots grow from the photo itself and
  shrink back into it, cell by cell from the middle of the screen, and the
  layer leaves with the scrim's own reveal, so a fingerprint unlock from the
  always-on display no longer drops the dots in one frame. The way in follows
  the scrim rather than the clock's doze, which jumps to 1 at screen off and
  blinked the dots over the lock screen.
- Subject editor draws under the navigation bar (a strip of the screen behind
  showed there).
- The iOS clock now defaults to AXS66Clock, bundled in the APK for both the
  lock screen and the picker. Inter remains the fallback and custom font
  overrides still take priority.
- Clock styles: Stacked, Numerals, Analog and Split are replaced by **Hyper**
  (after HyperOS's magazine lock screen: outlined figures down the whole screen
  with a vertical date column), **Headline** and **Poster**
  (after HyperOS's headline and poster layouts), **One** (after One UI), **Horizon** (after ColorOS and
  OxygenOS), **Dot** (a dot matrix, after Nothing OS) and **Cinema** (towering
  condensed figures for the depth effect). A device that chose a removed style
  goes back to the default clock.
- Depth effect: whether the time comes in front of the subject now weighs the
  ink hidden, each digit, the hour and the minute, stroke weight, contrast
  against the wallpaper and accessibility settings, with hysteresis, in place
  of the 50% ink rule. **Clock and subject** on the Depth effect page chooses
  Balanced, Readability first or Depth first.
- Depth effect: subject edges are snapped to the photo with a guided filter.
  Masks are found once more after updating.
- Adaptive clock position weighs the subject over the top half of the clock
  above its foot, and lets a little overlap through.
- SystemUI keeps the subject as an alpha-only matte and the photo only at
  segmentation size: about a quarter of the memory.
- The guided filter needs 17 MB instead of 39 MB at 1024 px and runs in about
  three fifths of the time; the depth model runs only while the depth map is
  chosen; the patches of a host share one clock plugin lookup.
- Release builds default to versionCode 170.

### Fixed

- Waking from the always-on display, module clocks moved in steps: each doze
  step rebuilt every numeral line's glyphs and typefaces on SystemUI's main
  thread (Headline 13.8 ms a step), so SystemUI drew one frame in three or
  four. Doze steps now cost 0.7 ms or less, and the wake draws at 120 Hz for
  every style at every size.
- The segmentation service ran on the little cores alone whenever the phone
  was not in use (`background` cpuset), so a new wallpaper's subject took 60 to
  90 s; bound `BIND_IMPORTANT`, it takes 20 to 25 s.
- Heavy, narrow figures (Hyper, Cinema, Headline) ran into each other; they
  are now tracked apart.
- After a hot reload, the replaced code's setting observers still acted, and
  segmented the photo again beside the new code.
- After a hot reload, the smartspace card (and Smartspacer's) stood over the
  large clock instead of under it until SystemUI restarted: the replaced code's
  per-frame listeners kept placing it by that code's state, and the new code
  never picked up the card SystemUI had already built. Replaced code now stops
  its listeners, and the card is found again once the new clock is shown.
- The previous photo's subject was erased from the time over a new photo while
  the new one's subject was being found.
- The mask cache is written atomically with a checksum and size check, keeps
  the most recently used masks rather than the most recently found, and keys
  photos on a finer sample.

## 0.0.8 — 2026-11-12

### Fixed

- Black lock screen wallpaper, and a black backdrop behind notifications,
  after a double tap to turn off screen on `CP4A.261105.040.A1`. That build
  draws the double tap's screen off with its own `DoubleTapReveal`, which
  leaves `LightRevealScrim.startColorAlpha` (the reveal circle's centre)
  opaque; the lift, power button and AOD tap reveals never set it back, so the
  next ordinary wake kept the scrim black behind every lock screen element.
  Google ships the gesture off, so stock never shows it. The module now clears
  it after each of those reveals' steps.

### Added

- DexKit locators for the remaining numbered host names: the lock screen tap
  callbacks (`LockscreenTouchHandling$3$1$$ExternalSyntheticLambda0`) and
  Wallpaper & style's `ClockPickerViewModel$clockStyleOptions$1`,
  `$isClockAxisStyleEdited$1` and `$tabs$1$1`. A nested-class fingerprint can
  now also require a method calling a given method, or exactly the given
  fields, which tells apart lambdas R8 merged into one shape. Each was checked
  on the device with the name deliberately misspelled.

### Changed

- Every host class lookup goes through `hostClass`, so a relocated name
  reaches each feature, not only the ones that asked for it.
- Release builds default to versionCode 20.

## 0.0.7 — 2026-11-11

### Fixed

- Android 17 QPR1 November build (`CP4A.261105.040.A1`): three features had
  switched themselves off. Wallpaper & style renumbered the clock sheet's
  binding (`ClockFloatingSheetBinder$bind$13$1` is now `$bind$16$1`), which
  took the clock size slider and the Position tab with it; SystemUI renamed
  `onDoubleClick()` to `onDoubleTap(Float, Float)`, which took double tap to
  turn off screen; and the composed lock screen's `SmartspaceSection` lost
  its fields, which turned off the date row and smartspace placement although
  only the older constraint layout read them.
- Helper processes such as SystemUI's `:screenshot` no longer load the
  module; the freezer kept killing them.

### Added

- Renamed host members are found again by what they are, with DexKit
  (2.3.0): the nested class holding given fields, or the method calling a
  given framework method. Searched only when a name misses, once per host
  build (100–200 ms), and cached; a fingerprint matching zero or several
  candidates leaves the feature off rather than guessing. The compatibility
  page shows such a member as found by fallback.
- `CP4A.261105.040.A1` recorded and verified; host descriptions now record
  what was found renamed, and the CI compatibility check applies it.

### Changed

- Double tap to turn off screen takes the tap point from `onDoubleTap` where
  SystemUI passes it, so the closing circle no longer depends on a numbered
  Compose lambda there.
- Lighter on SystemUI: the lock screen photo the depth effect keeps for a
  re-run is held packed rather than as a screen-sized bitmap, the cut-out is
  written a row at a time, the wallpaper placement is reused while nothing
  moves, the zoom reaches the main thread through one task instead of one per
  frame, holder transforms are read once per frame, and an unchanged
  compatibility snapshot is not written again.

### Removed

- One-off reports of the 0.0.6 performance pass (`BEHAVIOR_PARITY.md`,
  `FRAME_PATH_AUDIT.md`, `MIGRATION.md`, `PERFORMANCE.md`,
  `SEGMENTATION_BENCHMARK.md`, `REWRITE_ARCHITECTURE.md`, `docs/perf/`);
  they remain in the history at `8292fb8`.

## 0.0.6 — 2026-10-09

### Added

- Clock position: a **Position** tab in Wallpaper & style → Clock for the
  module's movable clocks. **Adaptive position** stands the clock where it
  hides least of the wallpaper's subject; off, the clock is dragged in the
  preview itself, snapping to the top, the quarters and the bottom, and kept
  clear of the fingerprint sensor and the smartspace card. Stored as a share
  of the screen in the clock setting.
- Double tap to turn off screen: double tap an empty space on the lock screen
  to turn the screen off. SystemUI already carries Google's gesture with its
  flag off; the module sets that flag from the stock `double_tap_to_sleep`
  setting (default on) and adds no gesture of its own. Off under touch
  exploration, and left alone where SystemUI turns the flag on itself.
  Switch in Wallpaper & style → Lock screen. The screen goes dark as a circle
  closing on the tapped point (SystemUI's light reveal scrim, as Pixel
  Launcher Evolved's home screen double tap does).
- `CP3A.261005.005` recorded and verified; the `CP3A.260905.009` description
  predates the double tap contracts and is retired.
- Host compatibility tests: every host contract is checked in CI against a
  recorded description of each verified Pixel build (class, field and method
  names only, under `app/src/test/resources/hosts/`), starting with
  `CP3A.260905.009`. The hosts write these descriptions themselves on request
  (`scripts/capture-host-fixture.sh`).

### Changed

- The iOS clock is set in the Pixel clock's own font, the one Google's default
  clock loads (`google-sans-flex-clock`, its proportional figures), on one
  line. The "Clock face width" slider moves the same seven cuts as before.
- The iOS time always spans the lock screen's text column, from the edge the
  date row and the smartspace card start at to the one they end at, every
  minute. The size slider sets only its height: from the Pixel's own large
  clock to three times it, the numerals stretched vertically, the colon's dots
  kept round. The face beside notifications is the smallest size. The time may
  run past the scene's clock box, which is narrower and shorter than it, and is
  not clipped there. The rows around it keep one gap: status bar to date,
  date to time, and, beside notifications, time to SystemUI's date row to the
  smartspace card.
- Beside notifications, the lock screen's small-clock band is made as tall as
  the module's small face (SystemUI caps it at `small_clock_height`), so the
  date row, the card and the notifications stack below the time instead of
  under it.
- On the always-on display a tall face is lifted to stand above the
  fingerprint sensor, where SystemUI's own position would have it reach down to
  it, and shrunk to the screen's text margins, where the scene's larger
  always-on scale ran it past the screen's edges.
- The iOS time's characters are spaced by their ink, one gap between every
  pair, so the minutes no longer sit tighter than the hour.
- The iOS clock's size slider has four stops (the largest the old fourth);
  other styles keep six. Each style now says how many it has.
- As the clock changes size on Android 17's composed lock screen, the
  smartspace card glides to its new place instead of jumping, and SystemUI's
  date row fades in and out with the clock; the two faces crossfade as
  Google's do there. Carrying the time across was tried and dropped: the
  scene fades one face out before the other in, so the carried time only slid
  into place after the fade.
- The iOS time no longer resizes part way through a wake: it is fitted to the
  scene's scale only once that scale has held for a quarter second.
- Its minute roll travels 15% of the numerals' height, not 45%, so a tall
  time's old digits no longer rise past it and get cut off flat.
- In Wallpaper & style, the size and width sliders glide the time to each
  step on the expressive spatial spring instead of swapping it.
- Switching between the Size and Position tabs, whose content shares one
  slot, crossfades the rows and glides the sheet's height instead of snapping.
- Clock → Position is the last tab (Style | Color | Size | Position) and holds
  only the Adaptive switch. The Clock position row is gone: with Adaptive off,
  "Drag the clock to reposition it", with a fingertip-and-arrows icon, stands
  beside the preview and the preview clock is dragged.
- The depth effect's segmentation keeps only the newest waiting photo: the run
  under way finishes, and requests it replaces are dropped, so several
  wallpaper changes in a row cost at most two runs.
- Binding the segmentation service needs `STATUS_BAR_SERVICE`, which SystemUI
  holds and no downloaded app can, on top of the existing check of the sending
  uid; messages from anyone else are now dropped unanswered, before their data
  is read.
- The README keeps to screenshots, supported builds, install and recovery;
  implementation notes moved to `docs/`.
- A second inference in one segmentation session, as a careful look or a
  retry makes, peaks at 2.3 GB instead of 4.4 GB: ONNX Runtime's memory
  pattern planning is off. The masks found are byte-identical.
- The lock screen's per-frame work (the depth effect's placement, the large
  clock's pin, the smartspace placement) allocates about 4 objects per
  callback instead of about 48, and the clock faces' digits draw without
  allocating.

### Fixed

- The Size tab could not be tapped: adding or removing the Position tab left
  a tab view behind, drawn over its neighbours and taking their taps, and a
  tap on Size while Position was open did nothing.
- The clock size slider's label was announced as "Clock face width", and its
  row stood lower in the sheet than its padding below.
- Opening Position from Style or Color first grew the sheet to the size rows'
  height, the Adaptive row at its top, then snapped to its own; its height is
  now recorded before the sheet animates, as the picker's own tabs are.

## 0.0.5 — 2026-09-22

### Added

- Four clock styles beside iOS, each with Google's Style, Color and Size tabs:
  **Stacked** (hour over minute, flush to the start, date below),
  **Numerals** (giant Roboto Flex figures whose minute grows heavier and wider
  as the hour passes), **Analog** (a dial with rounded hands, only the hands in
  outline on the always-on display) and **Split** (the time drawn down the
  screen until it meets the depth effect's subject, and a little past it, so
  the subject stands in front of the ends of the numerals). Every face writes
  its own date where its design puts it, and SystemUI's own date row is hidden
  beside it.
- Custom clocks take their colour from the Color tab's seed and tone, as
  Google's clocks do, on the lock screen, in the preview and dozing.
- **Depth effect page**: whether the wallpaper's subject was found, and
  **Reprocess wallpaper** / **Try again**, which forgets the mask kept for the
  photo and looks again more carefully, without clearing app data.
- **Always-on display page**: **Show lock screen wallpaper** and one
  **Appearance** (Color, Black & white or Dots). The old Dots and Black &
  white switches are read once, so a choice already made carries over.
- Each feature hooks through hooks of its own. One that keeps failing at run
  time, or fails to install, is stopped alone until its host restarts, and the
  compatibility page and its entry say so; every other feature carries on.
- The compatibility page says whether the system build is one the module was
  tried on; on any other, each feature is still checked on its own.
- The module's own motion (the depth effect's subject easing in front of the
  time, and the clock carried between sizes) follows **Remove animations** and
  the animator duration scale.
- The module's pages in Wallpaper & style open and close with Android 17
  Settings' shared X axis motion (the page slides in from a quarter of the
  width as the picker slides away, 450ms on the emphasized curve), and back
  closes them the same way. **Depth effect** carries Settings' chevron and
  divider before its switch, marking that it opens a page.
- The new clocks move through Roboto Flex's axes, as Google's clocks do: their
  strokes thin to a light cut on the always-on display and fill out again on
  waking, grow in as the lock screen appears, and thin and fill once as the
  charger is plugged in. Their digits roll at each minute, as the iOS clock's
  do. Analog's hands step on each minute with a little spring, sweep in as the
  lock screen appears, and nudge as the charger is plugged in.

- **Compatibility & diagnostics**, at the end of Wallpaper & style's Lock screen
  list: the module's and Android's versions, SystemUI's and Wallpaper & style's
  versions, the libxposed API and framework, whether each feature is compatible,
  how many required host APIs resolved, which fallbacks were used, which
  optional APIs are absent, and every contract checked, with
  a copyable report. Each host checks the members its features need as it
  starts, and logs the whole report the first time it runs on a new version.
- A feature whose required members are gone is no longer installed. Its switch
  in Wallpaper & style is greyed out and says it is unavailable on that SystemUI
  and to update the module, and the iOS clock is not offered while SystemUI
  cannot draw it.
- **Safe Mode.** Three SystemUI (or Wallpaper & style) crashes within a minute
  hold this module's features in that process off on the next start. SystemUI
  posts a notification, and Wallpaper & style asks as it opens, whether to
  **Restore feature** or **Keep disabled**.
- On the always-on display the large clock first comes in front of the depth
  effect's subject, then moves to Pixel's fingerprint-aware clock region.
  Waking reverses that order: it returns before the subject stands in front again. A
  notification arriving on the always-on display carries it to the small clock.

### Changed

- The Lock screen list's four switches became two entries, **Depth effect**
  (with its switch) and **Always-on display**, each opening a page.

- The iOS clock is set in Roboto Flex alone. Its Style slider is the picker's own
  **Clock face width**, the same seven cuts Google's flex clock steps through,
  the middle one by default.

- **Split**'s thumbnail shows the time split by a cut-out figure, so the style
  reads apart from iOS in the clock list rather than as a second plain line.
  Its small face, shown beside notifications, stands taller than a Pixel small
  clock's figures: dropping to the usual height read as the clock shrinking
  away from a large face that fills the screen.
- **Split** is now one heavy line drawn down the screen rather than an hour and
  a minute stepped across it. It reads where the depth effect's subject stands
  and stretches until it meets it, and a little past it, so the subject stands
  in front of the ends of the numerals. With no subject found, or the effect
  off, it reaches toward the middle of the screen.

### Fixed

- Every module clock now stays in the picker's section beside iOS, before the
  divider, instead of fixed-width clocks being mixed among Google's clocks.
- Module clocks now use SystemUI's stock always-on placement, which leaves room
  for the fingerprint sensor, instead of forcing the time to screen centre.
- At the largest clock size, every **Clock face width** now has the same numeral
  height; the widest face no longer becomes shorter than the narrowest face.
- **Clock face width** now changes how wide the iOS clock is drawn, as it does
  on Google's clocks. Every width of one size is set at the size the widest
  width needs, so a narrower width draws a narrower time instead of the same
  block of the screen in a different cut.
- The width slider now steps through the same seven cuts as Google's own flex
  clock, read from its `FlexClockController.BASE_PRESETS`: `wght` 200 at `wdth`
  120 through to `wght` 800 at `wdth` 30, widest and lightest first. The
  numerals grow heavier as they narrow, as stock's do, instead of holding one
  weight across a wider range of widths than the font is drawn for.
- The depth effect no longer loses the photo it is cutting the subject from.
  Scaling a photo already the size of the wallpaper surface hands the engine's
  own bitmap straight back rather than copying it, and the engine recycled it
  long before segmentation returned, so the first photo after a restart ended
  in **No subject found** instead of a cut-out.
- The rows under a small module clock are spaced as SystemUI spaces its own.
  A module face is only as tall as its numerals, so the date row came up to
  meet it while the notifications below stayed put, leaving the clock, the date
  and the notifications unevenly gapped on the always-on display; a small face
  is now given the band SystemUI lays its own small clock out in.
- Android 17 QPR1 no longer reports seven removed legacy clock-transition APIs
  as failed hooks. Its Compose scene owns clock-size motion, while older builds
  keep the module's legacy motion hooks.
- Compatibility checks now select either the Compose or legacy smartspace path,
  so QPR1 no longer counts two removed optional constraint APIs against its total.
- SystemUI's QPR1 `ClockRegistry.querySettings` entry point is reported as its
  active API instead of as a fallback for the removed `registerListeners`.

### Removed

- The **Pixel Minimal** and **Editorial** clock styles. A device set to either
  goes back to the default clock.
- The Inter, One UI (Manrope) and Nothing (Doto) fonts.
- The clock's unlock flight to the status bar clock, and the overlays that held
  the status icons and brought in the notification icons through an unlock.

## 0.0.4

### Changed

- The always-on wallpaper's dots are lit nearly as brightly as the clock beside
  them, and the brightness they are given is spent on their width instead of on
  their grey: the always-on display holds greys unsteadily, and dimmed dots
  flickered. A dot narrower than a pixel now lights nothing at all. About 4% of
  the screen's pixels are lit where 11% were, for the same light and the same
  power, and the photo's black is black again.

- **Black & white** sits above **Dots** in Wallpaper & style's Lock screen list.

### Removed

- The **Always-on brightness** slider. The always-on wallpaper keeps a quarter
  of the photo's light, which is what the slider started at.

### Fixed

- The depth effect's subject no longer lights up as a block in the time's
  bounds while the display wakes or goes to sleep. The light reveal scrim was
  drawn over the subject through the wrong transform, so it landed off the
  subject entirely and darkened nothing; the subject kept the photo's full
  brightness while the photo itself was still blacked out.

- The always-on wallpaper is drawn over the subject as well as behind the lock
  screen, so it no longer stops at the subject's edges: no box around the time
  on the always-on display, and no seam across the screen as it wakes.

- Nothing is drawn in front of the time on the always-on display. The subject
  is gone by the time the display has dozed, where it used to sit over the
  clock and break its outline.

- The subject goes as soon as an unlock is committed. It is the module's own
  copy of the photo, drawn inside the keyguard, so a launcher that blurs the
  wallpaper on unlock left it sharp, as a clear block in the time's bounds
  while everything around it blurred.

## 0.0.3

### Added

- **Wallpaper on always-on display** in Wallpaper & style's Lock screen list,
  below Depth effect, with a **Dots** switch, a **Black & white** switch and an
  **Always-on brightness** slider from 5% to 60%. The always-on display then
  keeps the lock screen photo, placed exactly where it sits on the lock screen,
  dimmed, instead of turning black, as on iOS. Switches that only matter while
  another is on are greyed out until it is. Dots draw the photo as sparse white
  dots on black, bigger where it is lighter; where the depth effect has found
  the photo's subject, only the subject is dotted. On a Pixel 8 Pro dots lit
  about 12% of the screen's pixels, and 8% with the subject alone, where the
  dimmed photo lights them all. To protect the screen from burn-in, the photo
  drifts a few pixels and the dots' grid steps through its cell every minute,
  so no pixel stays lit; from one minute to the next, only about 6% of the lit
  dot pixels stay lit. It fades in as the display dozes and out as it wakes, while
  the photo is revealed beneath it. It needs the always-on display turned on,
  and uses more battery than a black one.

- The iOS time rolls to each new minute, on the lock screen and the always-on
  display: each digit that changes rises and fades while its new one comes up
  from below, and the digits that stay glide to their new places when the
  time's width changes, as from 9:59 to 10:00.

### Changed

- With the depth effect on, the time stays in front of the subject when the
  subject would hide more than half of it, as on iOS, so it can still be read.
  The share is measured on the time's own digits once the lock screen holds
  still, and again as the minute, size or font changes.

- The time moves between the small and large clock on a Material 3 Expressive
  spring that sets off from rest, instead of an easing that covered most of the
  way in the first few frames and crawled for the rest. The date and the depth
  effect's subject fade in around it, where the subject used to appear at once.

- The time flies to the status bar clock on unlock even when the lock screen
  shows no smartspace card, and on a fast swipe that has already faded the lock
  screen, starting as faint as the time was and coming up to full as it flies.
  It used to stay still in both cases.

- The flight to the status bar clock is smoother. One spring carries it from
  the swipe to the landing, firming up gently when the unlock is committed
  instead of switching to a timed path; the time shrinks by a steady ratio
  instead of seeming to collapse at the end; it arrives still gently moving
  instead of creeping the last pixels and snapping; and a frame SystemUI is too
  busy to draw no longer makes it leap.

- The flight is got ready while the lock screen is up: its window is added and
  its pictures are drawn once the display is awake, and drawn again only when
  the minute, the clock or the depth effect's subject changes. Starting it on
  unlock takes about half a millisecond instead of about 20, and the time is on
  its way two or three frames later instead of waiting some 46ms for a new
  window. The window that holds the status icons through an unlock is kept
  ready the same way. It is all let go while the display dozes.

### Fixed

- The depth effect's subject no longer brings a faint box around the time into
  view as the lock screen wakes. The subject mask's faint haze around the
  subject is dropped.

- Previewing a new photo in Wallpaper & style no longer shows the current lock
  screen photo's subject over the preview's time. The lock screen tab's preview
  of the photo already set still shows its depth effect.

- Waking from the always-on display, the time no longer shows through the
  depth effect's subject, looking brighter and in front of it, before sinking
  behind it. The subject used to fade in by one amount as the photo was
  revealed; it is now darkened pixel for pixel as SystemUI's light reveal
  darkens the photo beneath it, so it stays solid in front of the time and
  appears with the photo around it.

## 0.0.2

### Added

- A notification while the depth effect is being prepared for a new lock
  screen photo, so the few seconds before the subject shows in front of the
  clock are not mistaken for the effect not working. Its icon shows in the
  status bar and it sits with the notifications, without sound, vibration or a
  pop-up, and cannot be swiped away until the subject is found. It then reads
  "Depth effect ready" and goes by itself after five seconds, or says the
  effect is unavailable, in which case the photo is tried again the next time
  the lock screen shows it. A photo whose subject was already found shows no
  notification. It is the "Depth effect" channel in System UI's notification
  settings.

### Changed

- On the always-on display the iOS time is drawn in outline, a thin line
  around each digit's outer edge, instead of solid, so its wide strokes do not
  keep the same pixels lit. It fades between solid and outline as the display
  dozes and wakes.

- The depth effect finds the subject with BiRefNet_lite instead of U²-Net lite.
  It looks at the photo at 1024 by 1024 instead of 320 by 320, so the whole
  subject is kept, hair and thin edges included; U²-Net lite could keep only
  part of it. The APK grows by about 87 MB, and finding the subject of a new
  photo takes about 12 seconds on a Pixel 8 Pro, using up to 2.3 GB of memory
  while it runs. The model is this project's own ONNX export
  (`scripts/export_subject_model.py`), which runs three times faster in a third
  of the memory of the published export. Masks the old model found are deleted.

### Fixed

- The status icons no longer jump sideways when the status bar takes them over
  after an unlock: the lock screen spaces its status icons further from the
  battery, so the picture carried through the unlock now lands the icons and
  the battery each on their own place.
- The status icons no longer blink out for a frame as an unlock begins.

## 0.0.1

First release on GitHub.

### Added

- **iOS** lock screen clock style, listed in Wallpaper & style → Clock beside
  Google's clocks. The large face is the date over a large, centred time, set
  in Roboto Flex and pinned under the status bar, with SystemUI's own date line
  hidden so the date is not shown twice; the small face is the time alone,
  centred. Follows the wallpaper's light or dark text colour, dims in always-on
  display and moves for burn-in protection.
- **Font** slider for the iOS clock, in Wallpaper & style → Clock → Style:
  Roboto Flex or Inter 4.1, the open font closest to SF Pro, bundled under the
  SIL Open Font License. The preview switches as the slider moves.
- **Clock size** slider for the iOS clock, in Wallpaper & style → Clock → Size,
  which replaces the Large switch for this clock (the large clock always shows
  when notifications allow); Google's clocks keep their switch and show no
  slider. Six steps, each taller than the last in either font: the numerals move to a bolder cut, so strokes stay even, and the rest
  of the height comes from stretching them vertically. The colon stays round
  and centred between the digits. The preview follows the slider as it moves,
  and Apply stores the size and the font together with the clock setting, so
  choosing one keeps the other. Moving the slider alone enables Apply, which
  greys out again once the size and font are back to what is stored.
- With notifications showing, the iOS clock is the time alone at the smallest
  size step, with Pixel's date and weather line centred below it, spaced
  evenly between the clock and the notifications.
- On unlock, the iOS time flies to the status bar clock: it rises and shrinks,
  curves toward the clock below any camera cutout, turns into the status bar
  clock's own text as it arrives, and stays until SystemUI shows that clock.
  A swipe drags it and takes it back if let go.
- As the last notification goes or the first arrives, the iOS time moves and
  resizes in one piece between the small and large clock, instead of blinking
  out and back in; the date row below the small clock fades rather than
  vanishing, and the smartspace card glides instead of jumping.
- With the depth effect on, the time's flight to the status bar starts behind
  the photo's subject, as the lock screen showed it, and comes out from behind
  it on the way.
- The status icons and battery on the right of the lock screen status bar stay
  put through an unlock instead of fading out and back in with the status bar.
- After an unlock, the notification icons and chips beside the status bar
  clock grow in one after another on Material 3 Expressive springs instead of
  reappearing.
- The status bar, date, time and smartspace card are spaced evenly, 40dp from
  the ink of each to the next.
- With no notifications, the smartspace card (weather forecast, events) sits
  below the large iOS clock instead of at the bottom of the screen.
- The picker's preview no longer draws Pixel's date line over the large iOS
  clock; it matches the lock screen, where the clock writes its own date.
- The picker's Style slider is labelled "Font" for this module's clocks and
  keeps Google's "Clock face width" for Google's own.
- GitHub Actions workflow that runs the project checks and unit tests, builds a
  signed release APK, and attaches it to a GitHub Release for `v*` tags.
- **Depth effect**, switched on at the bottom of Wallpaper & style's Lock
  screen list: the subject of a still lock screen photo is found on the device
  (U²-Net lite on ONNX Runtime, once per photo) and drawn in front of the large
  clock's time, placed exactly where the window manager puts the wallpaper and
  following its scroll, zoom and dimming.
