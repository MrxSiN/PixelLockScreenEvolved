# Lock icon effects

The music visualizer and the charging effects on SystemUI's lock icon, which
SystemUI stands on the under-display fingerprint sensor. This page covers how
they are drawn, where their data comes from, what they cost, and how they keep
the icon, unlocking and the display safe. Every setting is in
[features](features.md); `HOOK_NOTES.md` has the SystemUI
and framework signatures.

<table>
<tr>
<td align="center" valign="top" width="25%"><img src="screenshots/lock-visualizer-bars.jpg" width="180" alt="Bars round the sensor"><br><sub>Bars</sub></td>
<td align="center" valign="top" width="25%"><img src="screenshots/lock-visualizer-horizontal-wave.jpg" width="180" alt="Horizontal wave"><br><sub>Horizontal wave</sub></td>
<td align="center" valign="top" width="25%"><img src="screenshots/lock-visualizer-charging.jpg" width="180" alt="Music and charge together"><br><sub>Music and charge</sub></td>
<td align="center" valign="top" width="25%"><img src="screenshots/aod-visualizer.jpg" width="180" alt="Visualizer on the always-on display"><br><sub>Always-on display</sub></td>
</tr>
</table>

## One view on the icon

`LockIconVisualizer` finds SystemUI's `DeviceEntryIconView` (each time
SystemUI asks `getIconState`, which also finds it after a hot reload) and gives
it one child, `VisualizerRing`, drawn behind the icon's circle and glyph. The
icon's states, its touch handling for fingerprint unlock and what it tells
TalkBack stay SystemUI's: the child takes no touches and is hidden from
accessibility. The minimal icon fades the circle (`setTransitionAlpha`) and
shrinks the glyph (`setAnimationMatrix`), two properties SystemUI never sets,
and puts both back the moment a finger or a face is being checked, when
playback stops, or when the child is removed.

The child hosts two things:

| | Class | Draws with |
|---|---|---|
| Music | `VisualizerRing` (capture, levels) | `VisualizerPainter` |
| Charge | `ChargeEffects` (state, events), `ChargeShow` (timing, shapes), `ChargeWatcher` (data) | `ChargePainter` |

On the always-on display SystemUI may hide the icon, and its child with it, so
the charge is drawn there by `ChargeStage`, a view over the lock screen's window
that is gone whenever the phone is awake. Where the icon is hidden, as on a phone
that is unlocked, the music is drawn there too. SystemUI hides the icon about a
tenth of a second before the screen-off broadcast, so the child looks before each
draw of the window whether it is hidden; as the screen wakes the stage fades out
while the icon fades in.

### Both at once

The charge stands nearest the icon and the music round it:

- `ChargeEffects.part` opens the music's room over 260 ms as an event is about to
  begin (the event waits for it), holds it while the event plays or the always-on
  outline stands, and closes it after.
- `VisualizerPainter.room` and `taken` move the music's inner edge out to where the
  charge ends. Round the icon it gets shorter by as much, down to the smallest Size,
  so the two together take little more room than the music alone. Bars, waves and
  columns are counted from where the music stands on its own, so none pops in or out.
- `ChargePainter.snug` draws the charge, and the depth of its shapes, in to 65% as the
  music arrives, and out again as it leaves, also in the middle of an event.
- With the minimal icon the charge keeps clear of the icon, as on the always-on display.
- An unlock throws both out together.

### Events

Energy comes round the icon and sinks in behind it before the shape comes out, and in
reverse on unplugging, so the two are never out together (`ChargeShowTest`). An event
that finds the shape out goes on from where it stands. Going to and from the always-on
display, strength, burn-in shift and radius ease over 300 ms, and an event that ends
there settles into the resting outline.

Both painters speak one Material 3 Expressive language: flat tonal colour,
pill bars and the wavy line of Material's progress indicators (`wavyArc`,
shared); Bloom adds its soft cookie shapes. The preview in Wallpaper & style (`PickerVisualizerPreview`) draws
with the same `VisualizerPainter`, fed a made-up beat, so it shows what the
lock screen will.

## Data

| What | From | When |
|---|---|---|
| The music's levels | `PlaybackCapture`: an `AudioPolicy` that loops back a 16 kHz mono copy of what media, games and players of unstated usage play, a 1024-sample FFT (`Spectrum`) every 256 samples, `SpectrumBands` into 32 log-spaced bands from 20 Hz to 8 kHz with gain based on recent levels and emphasis on new peaks | Only while media plays, the visualizer is on, and the view is drawn on an awake display |
| Whether media plays | `AudioPlaybackCallback`, then `isMusicActive` (asked again 800 ms later) | Only while the visualizer is on |
| Unlock steps | The framework's `FingerprintServiceReceiver` and `FaceServiceReceiver` (acquired, succeeded, failed, lockout) | Always; they only time an animation |
| Charge | The sticky battery broadcast; live current once a second | Current only while an awake lock screen shows a charge |
| Extreme charging | SystemUI's own global setting `bodega_enabled` (`ExtremeCharging`), read only | As it changes |
| USB link | The sticky `USB_STATE` broadcast; `UsbManager` port status (SystemUI holds `MANAGE_USB`) | On USB state and port changes |

The microphone is not involved: the capture works with **Microphone access**
turned off. (The framework's `Visualizer`, used before, is an effect that
needs the microphone's app op, so it heard only silence then.) SystemUI holds
the permissions an audio policy needs, so nothing new is granted. As the
system's own playback capture, it also hears apps that keep other apps from
recording them; the samples live in one buffer in SystemUI until the next ones
replace them, and only the band levels leave it, to be drawn. The levels
and readings stay in SystemUI and are only drawn; nothing is written to the
battery, the USB port or any setting. The capture shows no privacy indicator
and no recording session (checked on device). Live USB transfer speed is not
shown: Android has no source for it.

## Not repeating SystemUI

SystemUI's own charging line, on the lock screen and the always-on display,
already says the percentage, how fast and the time to full. One more line, just above it, says only what it does not: the
power flowing in now, and where turned on its peak since plugging in and the
charger's limit (labelled "charger", as it is not what it delivers), the current, the battery's temperature, the USB link's negotiated speed and mode, and
warnings: the battery's (too warm, too cold, charger voltage, a fault, paused) and
the port's (liquid or debris, an unreliable cable, a charger limiting power).

That line is SystemUI's own kind of view: a third `KeyguardIndicationTextView`
made as `KeyguardIndicationArea` makes its two (centred, live region,
`TextAppearance.Keyguard.BottomArea`, their padding and text size, coloured
with the theme's `wallpaperTextColor` and given the double shadow when that is
light, as `KeyguardIndicationController` and the view do), put first in the
area. It changes with `switchIndication`'s choreography turned over: the old
text fades in 216 ms while dropping by `keyguard_indication_y_translation`
over 1000 ms, the new one comes down from that far above over 1000 ms
(SystemUI's own `Interpolators.EMPHASIZED`) and fades in over 833 ms after
166 ms (`LINEAR_OUT_SLOW_IN`). Where those interpolators cannot be read it
calls `switchIndication`, which rises. It moves with the area for burn-in,
doze and unlock.

## Battery protection

Pixel's Charging optimization is read as SystemUI reads it: secure
`charge_optimization_mode` 1 is Limit to 80%, and the battery broadcast's
`android.os.extra.CHARGING_STATUS` is the health HAL's charging state (4 long
life: held at the limit or by Battery Defender; 5 adaptive: Adaptive Charging
waiting for the alarm). With a cap, the level is shown against the cap
(`ChargeState.fill`, desk-tested): at 80% the shape is full, and reaching the hold
plays the finish a full battery gets. A limited battery still charging above 80%
is recalibrating (`ChargeState.recalibrating`): the full shape turns a tone darker
and fills once more, from 80% to 100%. A hold is never shown as "Charging paused".
The current is read each second; the line shows the power's and the current's average since it last
changed and moves at most every 15 seconds (`ChargeLinePacer`), so SystemUI's
1.2-second switch animation is not always running. On the lock screen SystemUI
writes in its second line, two lines tall with the text centred; this line is
pulled down by that centring (`totalPaddingTop - paddingTop`) so it stands as
close as on the always-on display, where SystemUI uses its first line.

## Power

- Nothing is listened for while both features are off: one settings observer
  for the whole family (`observeSecureSettings`), no playback callback, no
  display listener, no battery receiver.
- Capture starts from a draw and stops on doze, pause, detach, or a second
  without a draw. On sleep and wake the ring eases between the live spectrum
  and the still outline. Capture stops at sleep. After the transition the
  outline redraws for state changes and the minute burn-in shifts.
- Charging runs frames only while an event plays (1.4 to 4.4 s). Between sips one
  delayed message waits, 7 to 14 s; on the always-on display the outline is drawn
  once a minute. A partial wake lock is held only for an event played there.
- Frames are drawn without allocation; gradients are made again only when the
  geometry they span moves by whole pixels.

## Burn-in

On the always-on display the visualizer uses a dim, fixed outline with two
crests. The horizontal layout stays close to the icon and the circular layout
keeps clear of the fingerprint. The drawing moves with SystemUI's own shifts,
being its child. On top, `AodBurnIn` turns it a few degrees and grows or
shrinks it a pixel or two each minute (rows slide sideways instead), by a
fixed walk that never repeats a step, so no thin line lights the same pixels
for long. The awake lock screen is either moving or gone within seconds.

## Measurements

On a Pixel 8 Pro, CP4A.261105.040.A1, 2 December 2026. "Before" is the
pre-optimization code of the lock icon view, its hooks and the charging
reader, rebuilt from this work's own recorded edits; "after" is the code as
shipped. Both builds carried the same temporary timing logs, since removed.

### Hook installation and first attach (MEASURED, 3 hot reloads each)

| | Before | After |
|---|---|---|
| Installing the lock icon patch (hooks) | 0.53 – 1.41 ms | 0.49 – 0.80 ms |
| Attaching the view to the icon (observers, listeners, settings) | 9.7 – 11.2 ms | 3.0 – 3.2 ms (one first run 13.8 ms) |
| First search for the icon, attach included | 12.2 – 13.8 ms | 5.1 – 5.4 ms (one first run 15.8 ms) |

The attach runs each time the lock screen attaches the icon, so it is the
cost that recurs; it fell to about a third.

### CPU on the awake lock screen (MEASURED, 6 s windows)

SystemUI's CPU, in ms of CPU per second, mean ± standard deviation. Music
and idle were interleaved across two before and two after installs so track
changes and heat fell on both.

| | Runs | Main thread before | Main thread after | Whole process before | Whole process after |
|---|---|---|---|---|---|
| Music, visualizer on | 9 each | 253 ± 22 | 244 ± 15 | 737 ± 55 | 704 ± 43 |
| Charging ring, no music | 3 each | 201 ± 9 | 200 ± 16 | 743 ± 33 | 782 ± 94 |
| Both off | 9 each | 206 ± 16 | 203 ± 13 | 663 ± 32 | 654 ± 36 |

The lock screen draws about 124 frames a second in every case (SystemUI's own
carrier line scrolls), so the idle main thread is already busy. The
visualizer adds about 40 ms/s to the main thread after (47 before); the steady
state differences are within one standard deviation, so the optimizations'
measurable gain is in attaching, not in the frame loop, which allocated
nothing before either.

### Music and charge together (MEASURED, 26 December 2026, v395 and v397)

| | Janky frames |
|---|---|
| Pixel 11 Pro, plugging in while music plays, 2 runs | 22 of 3,661 |
| Same, charging effects off | 16 of 3,550 |
| Always-on display with both, frames drawn in 10 s, Pixel 8 Pro and 11 Pro | 0 |

### Drawing on the GPU (MEASURED, 30 December 2026, v403 and v407)

The visualizer and the large player's seek bar wave are now drawn wholly on the GPU.
Pixel 8 Pro, music playing with the wave style, means of four 5 s runs each:

| | Before | After |
|---|---|---|
| CPU cycles, SystemUI | 6.18 G | 5.08 G (-18%) |
| CPU time, SystemUI | 5,039 ms | 4,166 ms (-17%) |
| Frames, median | 11-12 ms | 10-11 ms |

The method and what was left alone are in `HOOK_NOTES.md`.

### Not measured

Garbage collections and allocations per unlock step were not counted; they
went from a lambda and a list copy per step to none, by reading the code.
