# Features

Every control is in Wallpaper & style. This page lists each feature and its
settings; the [README](../README.md) has the short version and
[screenshots](../README.md#screenshots) of each, and the other pages in
[docs](README.md) say how each works.

<details open>
<summary><b>🕘 Eight clock styles</b></summary>
<br>

Each is a full Wallpaper & style clock, with Google's own **Style**, **Color**
and **Size** tabs (and a **Position** tab for the clocks that can move), its own
thumbnail in the clock list, and its own small face for when notifications
share the screen.

| Style | Large face | Small face |
|---|---|---|
| **iOS** | The date over a time on one line, set in AXS66Clock at one text size so its width follows the figures. 12-hour time without AM/PM or a leading zero, and padded 24-hour time. | The same clock at its default size with the date above. |
| **Hyper** | After HyperOS's magazine lock screen: outlined, condensed figures, the hour (in the wallpaper's accent) over the minute, running down the whole screen, with the date beside them as a narrow column and the weekday turned on its side in an accent pill. The photo shows through the outlines, and its subject can stand in front of them. | One condensed line. |
| **Headline** | After HyperOS: the time, the weekday and the date as one condensed, heavy headline down the start of the screen, each line as wide as the block, the minute in the wallpaper's accent colour. | One condensed line. |
| **Poster** | After HyperOS: the weekday and the date as a bold title across the top, which the photo's subject stands in front of, and a small serif time set to the end below it, in the accent colour. | A serif time. |
| **One** | After One UI: tall, light, slightly narrow figures, hour over minute, centred under the date. | One line. |
| **Horizon** | After ColorOS and OxygenOS: one wide hairline line of time, the date and weather under it. | One line. |
| **Dot** | After Nothing OS: a five-by-seven dot matrix, hour over minute, with a spaced capital date. The dots shrink on the always-on display. | One dot-matrix line. |
| **Cinema** | Towering condensed figures side by side, stretched taller than the font, with a credit-line date: made to stand behind the depth effect's subject. | One line. |

The other styles are inspired by those systems' lock screens and drawn in the
Pixel's own Roboto Flex; no font or artwork of theirs is bundled.

Every large face writes its own date where its design puts it, so SystemUI's
date and weather row is left out beside it rather than shown twice.

</details>

<details open>
<summary><b>📐 Clock face width and size</b></summary>
<br>

The picker's own two sliders, in the tabs Google puts them in. Every style has
the size slider; the iOS clock has the width slider as well.

| Control | Where | What it does |
|---|---|---|
| **Clock face width** (iOS) | Clock → Style | The same seven cuts Google's flex clock steps through, read from its own presets: `wght` 200 at `wdth` 120 through to `wght` 800 at `wdth` 30, widest and lightest first. The numerals grow heavier as they narrow, so every stop keeps about the same ink on screen. |
| **Clock size** | Clock → Size | In place of the Large switch. Four steps for iOS, from the iOS default clock ("9:41" 0.45 of the screen's width, figures 0.18) to the tallest iOS 26 clock (0.70 wide, 0.68 tall), measured on Apple's own Lock Screen guide screenshots; six for the other styles. Moving the slider alone enables Apply. |

The iOS time is set at one text size, as on iOS, so "1:11" is narrower than
"12:59": the width cut sets how heavy the figures are, and the size
sets only how tall, so a taller size stretches the figures upward rather than
crowding the screen. Every pair of figures stands the same gap apart, and the
sliders glide the preview to each step.

</details>

<details open>
<summary><b>📍 Clock position</b></summary>
<br>

Clock → **Position**, the last tab. With **Adaptive position** on, the clock
stands where it hides least of the wallpaper's subject. Off, drag the clock in
the preview itself: it follows the finger, snaps to the top, the quarters and
the bottom, and keeps clear of the fingerprint sensor and the smartspace card.
A hint beside the preview says so. Apply stores the place as a share of the
screen, so it holds at every resolution.

For the iOS clock the tab also chooses **On always-on display** (Top, as iOS
keeps it, or Middle) and, in the middle, **At a Glance on always-on display**
(under the clock or at the top). Rotation was retired on 2026-12-09; a turn
stored before then is ignored.

</details>

### Clock font

SystemUI and Wallpaper & style load AXS66Clock from the module APK by
default. Its `HGHT` axis draws tall figures and positions the colon, and the
**Clock face width** slider controls the weight. Inter Display is the fallback.

**Your own font and type** live in the clock sheet's **Custom** tab, for every
module clock but Dot (a dot matrix has no font). They scroll within a band, so
the preview keeps its room, and they win over the other tabs' font choices:
the Weight row over the Style tab's width cut. Outline, Gradient and Alignment
are the iOS clock's alone; Poster sets only its time line and leaves its height
to the size slider.

| Row | What it does |
|---|---|
| **Font** | Tap for **Import a font file** (the system file picker; a TTF, OTF or collection up to 32 MB that draws 0-9 and the colon), **Use the clock's own font**, or **Reset weight, shape and look**. The row names the font in use. |
| **Weight** | The clock's own (the width slider's), or Thin 100 to Black 900 on the font's `wght` axis; a font without one keeps its weight. |
| **Height**, **Width** | 0.7 to 1.5 times as tall, 0.7 to 1.35 times as wide as drawn. |
| **Spacing** | Tighter or looser than the font sets the figures. |
| **Opacity** | 30% to solid, awake; the always-on display stays as it is. |
| **Outline** | None, Thin, Bold, or Hollow (only the line). |
| **Gradient** | None, Fade (toward the bottom), Accent (into your theme colour) or Spectrum (across your theme's colours). Plain on the always-on display. |
| **Alignment** | Start, Centre or End; at the screen's side it keeps the notifications' side margin. |

Every change shows at once in the preview and on the lock screen. The imported
font is copied into SystemUI and Wallpaper & style the next time each hears the
setting, also before the phone is first unlocked.

A font placed by hand in each host's files folder as
`pixel_lock_screen_evolved_clock_font` (restart both hosts) is still used and
left alone until a font is imported in the Custom tab. To go back to the bundled
font, move those files out and restart both hosts.

```sh
for d in /data/user_de/0/com.android.systemui /data/user/0/com.google.android.apps.wallpaper; do
  cp /data/local/tmp/pixel_lock_screen_evolved_clock_font $d/files/
  chown $(stat -c %u $d):$(stat -c %u $d) $d/files/pixel_lock_screen_evolved_clock_font
  chcon $(ls -dZ $d/files | cut -d" " -f1) $d/files/pixel_lock_screen_evolved_clock_font
done
```

<details open>
<summary><b>📐 Adaptive size</b></summary>
<br>

Clock → **Size** → **Adaptive size**, for every style of this module's. The
large clock grows down to the wallpaper's subject: the subject's top edge in
the clock's columns lands near the foot of the time, so the subject stands in
front of the bottom of the digits and the rest reads clear, as the depth effect
is made for. It works from the depth effect's own cut-out, so it needs the depth
effect on; without a subject, or with the subject too high to leave room, the
Clock size slider (dimmed while Adaptive size is on) decides. As on iOS, every
figure is stretched to the same height. The
picker's preview shows what the lock screen chose.

</details>

<details open>
<summary><b>🪄 Depth effect</b></summary>
<br>

The subject of a photo wallpaper in front of the large clock, as on iOS: the
time goes behind the subject, and nothing else on the lock screen does. Where
the subject would leave the time hard to read, the time comes forward: the
clock weighs how much ink is hidden, each digit, the hour and the minute
apart, how thin the clock's strokes are, its contrast against the wallpaper
under it and your high-contrast text and font size settings, and does not
flip back and forth at the edge of that line. The lock screen tab of Wallpaper & style shows the effect
too; the preview of a photo not yet set does not.

Wallpaper & style → Lock screen, at the bottom:

| Setting | Where | What it does |
|---|---|---|
| **Depth effect** | Its switch, or its page | Finds the subject of the lock screen photo on the device and draws it over the time, placed exactly where the window manager puts the wallpaper and following its scroll, zoom and dimming. |
| **Detect again** / **Try again** (Subject) | Depth effect page | Shows whether the subject was found, and looks again, more carefully (the photo and its mirror image, averaged), when the outline came out wrong or none was found. No app data needs clearing. |
| **Readability**: Balanced, Prefer readability or Prefer depth | Depth effect page | How soon the time comes forward: as above; sooner, for small or thin clocks; or never, the subject always in front. |
| **Subjects**: All subjects or Largest subject | Depth effect page | With several subjects in the photo, whether all stand in front or only the largest. Applied to the mask already found, without looking again. |
| **Foreground**: Subject only or Subject and depth | Depth effect page | The subject alone, or the subject refined by the photo's depth map (Depth Anything V2 Small, on the device): something as near as the subject and touching it, a railing or a hand held out, stands in front too, and sky the subject's outline took in by mistake goes back behind the clock. The subject's outline itself is kept where the subject model is sure of it. |
| **Edit subject** | Depth effect page | Paint over the photo to add to the subject or erase from it, or with **Pick** tap a whole subject to send it behind the clock or bring it back. Kept until the subject is found again. |
| **Clock layer**: In front, Behind the subject or Behind nearby objects | Depth effect page | Where the clock stands among the photo's layers. Behind nearby objects also puts what the depth map finds near the subject (the ground at its feet, a table before it) in front of the time; it needs **Foreground: Subject and depth**. The depth also sets how far the clock moves with the tilt. |
| **Tilt motion** | Depth effect page, Motion | The clock shifts against the photo as you tilt the phone, side to side. Off by default; the sensor runs only while the lock screen shows. A live preview on the page moves with your phone. |
| Preview | Depth effect and Motion pages | SystemUI's own lock screen preview with the subject in front of the clock, as on the lock screen; each choice shows in it at once. |
| **Move wallpaper layers** | Depth effect page, Motion | The photo itself moves in layers as you tilt the phone, side to side and toward you: the subject most, what is near it less, the background not at all, with the background filled in where a layer moves off. Needs Tilt motion. |
| **Move on home screen too** | Depth effect page, Motion | The wallpaper's layers also move with the tilt on the home screen: the lock screen's photo where both share it, or the home screen's own photo, whose layers are found the same way. No clock moves there. Off by default; needs Tilt motion and Move wallpaper layers. The sensor runs only while the home screen shows the wallpaper with the screen on. |
| **Motion strength** | Depth effect page, Motion | Subtle to Strongest: half to twice the standard 12 dp the clock moves. |
| **Reset to defaults** | End of each page | Puts every option of that page back to its default after asking. The feature's own switch stays as it is. |

The effect also works with Google's own clocks, and in Wallpaper & style's
preview of a photo before you set it.

The subject's outline is snapped to the photo's own edges (a guided filter over
the model's answer), so hair and shoulders hold their shape rather than a soft
halo.

The subject is found once per photo, by the module's own app, with
BiRefNet_lite on ONNX Runtime; nothing leaves the device. It takes about 12
seconds on a Pixel 8 Pro, on half the phone's cores so the phone stays smooth
meanwhile (with the depth map, about 23 seconds; choosing the depth map later
for a photo already looked at runs only the depth model, about 1.4 seconds),
and a **Preparing depth effect** notification shows
meanwhile — silent, with its icon in the status bar — then **Depth effect
ready** for a few seconds. A photo already seen shows its effect at once. Live
wallpapers are drawn by their own apps and have no depth effect.

</details>

<details open>
<summary><b>🌙 Always-on display</b></summary>
<br>

Wallpaper & style → Lock screen → **Always-on display**:

A preview of the whole always-on display, the same card as Wallpaper &
style's lock screen preview, stays pinned at the top of the page and eases into
every choice below as it is made. Over the wallpaper it shows SystemUI's own
lock screen preview, the one Wallpaper & style shows, put into doze: your clock
as the always-on display draws it, without the shortcuts. **Normal / Low battery** beside it shows what the battery
choice does. The picker cannot cut the subject out as SystemUI does, so with **Only
the subject** the preview keeps a soft oval in the middle, and says so.

| Setting | What it does |
|---|---|
| **Show lock screen wallpaper** | The switch at the top of the page. Keeps the lock screen photo on the always-on display, dimmed, as on iOS. It needs **Always show time and info** on, and uses more battery than a black always-on display. |
| **Appearance** | One of five, each a tile of your own wallpaper drawn by the always-on display's own shader at its real size: **Color**, the photo blurred and dimmed (on a Pixel 10 or later, Android's own; Brightness and Only the subject then do not apply); **Black & white**, dimmed in greys; **Dots**, sparse dots on black, about 4% of pixels lit, for the least power; **Outline**, the photo's edges as thin grey lines; **Halftone**, a fine print of dots on an angled grid in the photo's own colours, the dark parts left black. Dots are lit nearly as brightly as the clock beside them, since the always-on display holds greys unsteadily. On the way in and out dots grow from the photo and shrink back into it, and lines draw themselves out of it, from the middle of the screen. |
| **Only the subject** | Any appearance draws only what the depth effect found in front, on black; the whole photo where it found nothing. Until chosen, Dots draws only the subject and the others the whole photo, as before. |
| **Brightness** | Seven stops, 10% to 50% of the photo's light (Standard 25%, as before). Dots and halftone spend it on their size; outline on how many edges it draws. |
| **Dot size** | With Dots or Halftone: seven stops from 3 to 9 dp cells (Standard is 5 dp). |
| **Clock** | The clock's colour on the always-on display, apart from the lock screen's: as SystemUI draws it there, the lock screen colour, white, or a soft tint of your theme colour, chosen from swatches. This module's clocks only. |
| **iOS clock position** | Where the iOS clock stands on the always-on display: **Top** (the default), where it stands on the lock screen, as iOS keeps it, moved down by up to 6 dp each minute against burn-in; or **Middle**, lower down, where Android puts its own clocks. With Middle, **At a Glance beside it** puts the card under the clock, as on the lock screen, or at the top, as Pixel's own clocks show it. |
| **When battery is low** | With Battery Saver on, or at 20% or less unplugged: keep the look, use least power (sparse dots at half the brightness, the default), or hide the wallpaper. |

Going to sleep, the numerals thin along the font's weight axis rather than
fading, so few pixels stay lit; the iOS clock stays filled, as on iOS. The
depth effect's subject leaves the time and comes back to it with the photo
itself: going to sleep the time comes out in front as the photo dims, and
waking the subject stands in front again as the photo comes up, swept in the
shape of SystemUI's own reveal, so the time is never cut over the black. Everything shifts a little every minute, the photo on a
small circle and the dots through their grid, so no pixel stays lit, against
burn-in.

With notifications, the rows are spaced as SystemUI spaces its own: a small
module face is given the band the lock screen lays its own small clock out in,
so the date row and the notifications below it keep their distances.

</details>

<details open>
<summary><b>👆 Double tap to turn off screen</b></summary>
<br>

Double tap an empty space on the lock screen to turn the screen off: the
screen goes dark as a circle closing on your finger, the reverse of a tap on
the always-on display, then shows the always-on display as usual. It is Google's own
gesture, which SystemUI already carries unfinished: the module only switches
it on from the stock `double_tap_to_sleep` setting. Taps on notifications,
media, smartspace, shortcuts or the fingerprint area stay theirs, and the
gesture is off while TalkBack's touch exploration is on. The switch sits in
**Wallpaper & style → Lock screen**; on a build where SystemUI turns the
gesture on itself, the module stays out of its way.

</details>

<details open>
<summary><b>🎵 Music visualizer</b></summary>
<br>

Wallpaper & style → Lock screen → **Visualizer** → **Music visualizer**. How it is built, what it
costs and how it was measured: [lock icon effects](lock-icon-effects.md).

<table>
<tr>
<td align="center" valign="top" width="25%"><img src="screenshots/lock-visualizer-bars.jpg" width="180" alt="Bars"><br><sub>Bars</sub></td>
<td align="center" valign="top" width="25%"><img src="screenshots/lock-visualizer-bloom.jpg" width="180" alt="Bloom"><br><sub>Bloom</sub></td>
<td align="center" valign="top" width="25%"><img src="screenshots/lock-visualizer-spectrum.jpg" width="180" alt="Spectrum"><br><sub>Spectrum</sub></td>
<td align="center" valign="top" width="25%"><img src="screenshots/page-music-visualizer.png" width="180" alt="The page, with its live preview"><br><sub>The page and its preview</sub></td>
</tr>
</table>

While media plays, the visualizer grows out of the lock icon, which SystemUI
stands on the fingerprint sensor, and moves with the music. The icon is
SystemUI's own: its glyph still shows whether the phone is locked, TalkBack
still reads it, and the sensor under it works as always. When playback stops
it all sinks back into the stock icon. A live preview at the top of the page
plays the look you choose to a made-up beat; tap it to see an unlock, touch
and hold to see a failed one.

| | |
|---|---|
| **Layout** | Circular, around the icon, or Horizontal, across the screen either side of it in Material 3 Expressive's style: flat pill bars, or the wavy line of its progress indicator rippling outward from the sensor. Each row fades in from the sensor and narrows at the screen's edge, the bass nearest the sensor. |
| **Style** | In Material 3 Expressive's language, one flat tonal colour throughout. **Bars**: pill bars. **Wave**: Material's wavy line, a ring round the sensor or a line either side, rippling outward. **Bloom**: translucent scalloped shapes layered behind the icon, or soft hills either side of it, one each for the bass, the mids and the treble, swelling and turning against each other. **Spectrum**: an analyser's columns of small pills, with peaks that hold a moment and then fall. |
| **Arriving and leaving** | The music rises from the top of the sensor down both sides, or out from it along the rows; when playback stops it sinks back the same way. |
| **Color** | Your wallpaper's accent, white, or **Multicolor**: your wallpaper's colours one into the next. |
| **Minimal icon while playing** | The icon's circle fades and its glyph shrinks, still showing the lock state; the full icon comes back the moment a finger or a face is being checked. |
| **Size, Thickness, Spacing, Sensitivity, Smoothing** | Five stops each: how far it reaches, how thick bars and lines are, how far apart bars stand (and so how many there are), how strongly it reacts, and how quickly it falls back. Bloom has no Thickness and Wave no Spacing, as they have nothing to set. |
| **Unlocking** | A touch on the sensor or a face being looked for makes the ring breathe, success sends one ripple out, a failure or lockout shakes it in the error colour. While one plays the music ducks out of the way. With animations removed in Accessibility, nothing shakes and nothing eases. |
| **Always-on display** | Nothing is captured: a thin, still, dimmed outline shows that media is playing, also where SystemUI hides the lock icon. **On always-on display** on the Music visualizer page turns it off. |
| **Burn-in** | On the always-on display everything this module draws round the icon moves with SystemUI's own burn-in shifts of the icon, and besides turns a few degrees and grows or shrinks a pixel or two each minute (rows slide sideways instead), so no thin line lights the same pixels for long. On the awake lock screen it is always moving or gone within seconds. |

The music is read from the phone's output in SystemUI, which already holds
the permission for it; it never leaves SystemUI, and only while the lock
screen is drawn on an awake screen. No microphone is used and no privacy dot
shows; it works with **Microphone access** turned off. If the output cannot be read, or SystemUI changed what the module
needs, the stock icon stays.

</details>

<details open>
<summary><b>💿 Album art</b></summary>
<br>

Wallpaper & style → Lock screen → **Visualizer** → **Album art**.

<table>
<tr>
<td align="center" valign="top" width="25%"><img src="screenshots/lock-large-player.jpg" width="180" alt="Large player: with large controls"><br><sub>Large player</sub></td>
<td align="center" valign="top" width="25%"><img src="screenshots/lock-large-player-several.jpg" width="180" alt="Several players: the others as small records"><br><sub>Several players</sub></td>
<td align="center" valign="top" width="25%"><img src="screenshots/lock-small-player.jpg" width="180" alt="Swiped up: Android's small player"><br><sub>Swiped up</sub></td>
<td align="center" valign="top" width="25%"><img src="screenshots/page-album-art-2.png" width="180" alt="The page: styles and player options"><br><sub>The page</sub></td>
</tr>
</table>

While music plays, its album art takes over the lock screen. The page previews
each choice.

| | |
|---|---|
| **Style** | **Large player**: the lock screen's own media player grows into a large card filled with the art. **Full screen**: the art as a dimmed wallpaper behind everything. **Both**: the large player over the art. |
| **Large controls** | A full-width seek bar and large, springy buttons set well apart. Play is a scalloped shape that turns while music plays and becomes a wide pill when paused; like, shuffle and the rest stand beside the title. On by default; off, the large card has Android's own layout. |
| **Several players** | Each takes the whole width. The others stand beside the app icon as small records of their art: tap one to put it on, or swipe between them. |
| **Swipe up or down** | Up makes it Android's small player, with room under it to read notifications; down makes it large again. The card follows your finger and carries on at its speed. It stays small until you swipe it back. |
| **Tap notification icons to shrink the player** | A tap on the notification icons under the large player makes it small. Off by default; then, or with the player already small, the tap opens the notification shade as Android has it. |
| **Room** | The large player always ends above the fingerprint sensor. |
| **Sleep and wake** | The art waits for the lock screen as the screen wakes, and leaves the moment it starts to sleep. |
| **Animations off** | With animations removed in Accessibility, the player changes size at once. |

</details>

<details open>
<summary><b>🔔 Notification pulse</b></summary>
<br>

Wallpaper & style → Lock screen → **Notification pulse**.

<img src="screenshots/page-notification-pulse.png" width="180" alt="The page, its preview's edge glowing">

When a notification that would alert arrives on the lock screen or the always-on
display, the screen's edge glows in your wallpaper's Material colours, rising
from the bottom up both sides, then fades. It never plays over apps or the home
screen, nor for ongoing or silent notifications or those Do Not Disturb holds.
Tap the preview to play it again.

</details>

<details open>
<summary><b>🔌 Charging effects</b></summary>
<br>

Wallpaper & style → Lock screen → **Visualizer** → **Charging effects**.

<table>
<tr>
<td align="center" valign="top" width="25%"><img src="screenshots/lock-charging.jpg" width="180" alt="Charger"><br><sub>Charger</sub></td>
<td align="center" valign="top" width="25%"><img src="screenshots/lock-charging-usb.jpg" width="180" alt="USB"><br><sub>USB</sub></td>
<td align="center" valign="top" width="25%"><img src="screenshots/lock-charging-wireless.jpg" width="180" alt="Wireless"><br><sub>Wireless</sub></td>
<td align="center" valign="top" width="25%"><img src="screenshots/lock-charging-extreme.jpg" width="180" alt="Extreme charging (Pixel 11 Pro)"><br><sub>Extreme charging (Pixel 11 Pro)</sub></td>
</tr>
<tr>
<td align="center" valign="top" width="25%"><img src="screenshots/lock-visualizer-charging.jpg" width="180" alt="With music"><br><sub>With music</sub></td>
<td align="center" valign="top" width="25%"><img src="screenshots/aod-charging.jpg" width="180" alt="Always-on display"><br><sub>Always-on display</sub></td>
<td align="center" valign="top" width="25%"><img src="screenshots/page-charging-effects.png" width="180" alt="The page"><br><sub>The page</sub></td>
</tr>
</table>

The charge plays as events round the lock icon rather than a ring that always
stands there: energy flows in round it as you plug in, a shape blooms out from behind the
icon and fills like a liquid, then it goes back behind the icon. SystemUI's own charging line, with the
percentage, how fast and the time to full, stays as it is and is not repeated.

| | |
|---|---|
| **Cable, USB, wireless, Extreme** | Each has its own arrival, shape and colour, all Material 3 Expressive. A **charger's cable**: two wavy lines run up round the icon from the port's side, then a soft burst, in the primary colour. **USB** (a computer): blocks light up one by one round the icon, then a rounded square, in the secondary colour. **Wireless**: arcs close in, then a flower, in the tertiary colour. **Extreme charging** (Pixel 11 Pro): jagged bolts race round the icon, then a sharp star, filling in two colours; it also plays when you turn the mode on while plugged in. The energy sinks in behind the icon before the shape comes out, so the two never cross. Everything stays in the free room round the icon, so it never crosses text, chips or notifications. |
| **While charging** | Nothing stays on screen. A small sip of the same comes by every 7 to 14 seconds, sooner the more power flows in, and the charge shows once each time the screen wakes. |
| **Battery protection** | Follows Pixel's **Charging optimization**. With **Limit to 80%** (or while **Adaptive Charging** waits), 80% is the goal, so at 80% the shape is full, and reaching it plays the same finish as 100%. Once Adaptive Charging goes on, 100% is the goal again. When Pixel charges past the limit to recalibrate, the full shape turns a tone darker and fills once more, from 80% to 100%, and the details line says "Past 80% to recalibrate". A hold is never shown as "paused". |
| **Full and unplugging** | Reaching the goal, a bright edge closes round the shape, which springs to a circle and back. Unplugging drains the shape, and the lines, blocks or arcs leave the way they came. |
| **One line above SystemUI's** | Only what SystemUI's line does not say: the power and current flowing in, if chosen the peak since plugging in and the charger's limit (named as such, as it is not what flows), the battery's temperature, and the USB link's negotiated speed and mode, or that the phone is powering an accessory. It sits just above SystemUI's own charging line at the bottom, as close as on the always-on display, in its colour, type and shadow, changes with SystemUI's fade and timing turned over (the old text drops away, the new comes down from above), and goes with it onto the always-on display. The figures are the average since they last changed and move at most every 15 seconds; anything else it says changes at once. **Show charging details** off hides it; under it, **Power now**, **Peak power**, **Charger's limit**, **Current**, **Battery temperature** and **USB connection** each choose whether the line tells that figure (all on by default but the peak and the limit). |
| **Warnings** | The shape shakes in the error colour for heat, cold, charger voltage, a battery fault or liquid or debris in the port, and the line above SystemUI's says which, as SystemUI does not. An unreliable cable, a charger limiting power or paused charging are written in that line too. |
| **Always-on display** | A dim outline of the source's shape filled to the level, moved each minute for burn-in like the visualizer. Plugging in, filling up and unplugging play there too, dimmed. It shows even where SystemUI hides the lock icon. **On always-on display** turns it off. |
| **With music** | Both show. As an event is to begin the music opens up round the icon, the charge plays inside it, a little closer in than on its own, and the music closes in again after. Rows start further out instead. On the always-on display the music's outline stands round the charge's. |

Live USB transfer speed is not shown: Android has no source for it.

</details>

<details open>
<summary><b>👀 At a Glance with large clocks</b></summary>
<br>

Wallpaper & style → Lock screen → **At a Glance**.

Beside this module's large clocks, SystemUI's At a Glance card (and anything
Smartspacer puts in it) stacks under the clock. **Hide on lock screen** leaves
the large clock on its own, and the notifications move up under it; **Hide on
always-on display** does the same while the screen is off. Between the two the
card fades with the clock. Small clocks and Google's clocks keep the card.

</details>

<details open>
<summary><b>📶 Carrier name</b></summary>
<br>

Wallpaper & style → Lock screen → **Carrier name**.

<img src="screenshots/page-carrier-name.png" width="180" alt="The Carrier name dialog">

Type a name to show at the top left of the lock screen in place of the
carrier's, including in place of "No SIM - Emergency calls only". **Use
carrier's**, or saving an empty field, brings System UI's own text back. The
shade and Quick Settings keep the carrier's name. Changes apply at once.

</details>

<details open>
<summary><b>🩺 Compatibility, diagnostics and Safe Mode</b></summary>
<br>

Wallpaper & style → Lock screen → **Compatibility & diagnostics**.

Every host class, method and field the module needs is declared up front, one
list per feature. On startup each is looked for and the result published as a
snapshot; the page shows, per feature, whether it is running, and which
contract moved when it is not, then a report to copy into a bug report and,
while Safe Mode holds features off, a row to restore them.

| | |
|---|---|
| **Per-feature hooks** | A feature whose required contract is missing never installs its hooks. It switches itself off and logs why; clocks, the depth effect, the picker pages and smartspace placement each stand or fall alone. |
| **Verified builds** | The Android builds each feature has been run on, so a snapshot from an unverified build reads as untested rather than broken. |
| **Safe Mode** | Repeated crashes in a hooked process turn every hook off and post a notification, rather than leaving you with a lock screen or a picker you cannot use. Clearing it is one tap. |

</details>

## Recovery

- **Crash loop:** three crashes of System UI or Wallpaper & style within a
  minute turn on Safe Mode, which holds the module's features off in that
  process and posts a notification. Restore them from the notification or from
  **Compatibility & diagnostics** once the cause is fixed.
- **One feature misbehaving:** a feature whose hooks keep failing stops alone;
  the compatibility page shows it as faulted.
- **Anything else:** disable the module in your Xposed manager and restart
  System UI. The lock screen falls back to the default clock; nothing else was
  written but the clock choice the picker itself stores.
