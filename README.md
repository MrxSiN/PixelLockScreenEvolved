<div align="center">

<img src="docs/icon.svg" width="120" alt="Pixel Lock Screen Evolved">

# Pixel Lock Screen Evolved

**The lock screen clocks and depth effect the Android 17 Pixel does not ship, picked where you already choose one.**

[![Release](https://img.shields.io/github/v/release/MrxSiN/PixelLockScreenEvolved?include_prereleases&color=5B3DF5&label=release&style=for-the-badge)](https://github.com/MrxSiN/PixelLockScreenEvolved/releases)
[![Downloads](https://img.shields.io/github/downloads/MrxSiN/PixelLockScreenEvolved/total?color=3DDC84&logo=android&logoColor=fff&style=for-the-badge)](https://github.com/MrxSiN/PixelLockScreenEvolved/releases)
[![Android](https://img.shields.io/badge/Android-17%20QPR1-3DDC84?logo=android&logoColor=fff&style=for-the-badge)](#install)
[![Sponsor](https://img.shields.io/badge/Sponsor-%E2%9D%A4-EA4AAA?logo=githubsponsors&logoColor=fff&style=for-the-badge)](https://github.com/sponsors/MrxSiN)

<img src="docs/screenshots/lock-ios.jpg" width="240" alt="The iOS clock behind the wallpaper's subject">
<img src="docs/screenshots/lock-hyper.jpg" width="240" alt="The Hyper clock behind the wallpaper's subject">
<img src="docs/screenshots/lock-large-player.jpg" width="240" alt="The large player with album art, and the music visualizer under it">

</div>

## Features

- **Eight clock styles** in Wallpaper & style → **Clock**, beside Google's own: iOS, Hyper, Headline, Poster, One, Horizon, Dot and Cinema, each with Google's Style, Color and Size tabs and its own small face.
- **Clock width, size and position:** the iOS width cuts, a size slider for every style, adaptive size, and a Position tab to drag the clock, keep it clear of the subject, and choose where the iOS clock and At a Glance stand on the always-on display.
- **Your own clock font and type:** import a TTF or OTF font for any of the module's clocks but Dot and set its weight, height, width, spacing and opacity (on iOS also its outline, gradient and alignment), all in the clock's Custom tab.
- **Depth effect:** the photo's subject stands in front of the time, found on the device. Optionally refined by a depth map, editable with a brush or by picking whole subjects, and the time comes forward when it would be hard to read. The clock can stand in front of everything, behind the subject or behind whatever is near it too. It works with Google's clocks too.
- **2.5D parallax:** as the phone tilts, the clock and the photo's own layers (the subject, what the depth map finds near it, and the background) move at their own depths, smoothly and as strongly as you choose. **Move on home screen too** moves the layers there as well. The sensor runs only while a screen that moves shows and the phone moves.
- **Always-on display:** keep the lock screen photo, in colour, greys, an outline, halftone or sparse dots, the whole photo or only the subject, at a brightness you choose and with a low-battery look, previewed live as the always-on display draws it.
- **At a Glance:** hide the card under the module's large clocks, on the lock screen and on the always-on display apart; hidden on the lock screen, the notifications move up under the clock.
- **Double tap** an empty space on the lock screen to turn the screen off.
- **Music visualizer** (under **Visualizer**): while media plays, the lock icon on the fingerprint sensor moves with the music, around it or across the screen, as bars, a wave, a bloom of soft shapes or a spectrum analyser, with a live preview, an optional minimal icon, a breathing scalloped ring while a finger or face is checked, on unlock the music easing out and fading, then growing back and a shake on failure.
- **Album art** (under **Visualizer**): while music plays on the lock screen, its album art takes it over in one of three ways: **Large player** (the lock screen's own media player grows into the large card filled with the art, as on the Glanceable Hub), **Full screen** (the art as a dimmed wallpaper behind everything) or **Both**. The large player has a full-width seek bar and large, springy buttons set well apart, the extra ones up beside the title, unless **Large controls** is turned off for Android's own layout, and always ends above the fingerprint sensor. With several players each takes the whole width, and the others stand beside the app icon as small records of their album art: tap one to put it on, or swipe. Swipe the large player up to make it Android's small one, with room under it to read notifications, and down to make it large again; with **Tap notification icons to shrink the player** on, a tap on the icons under it makes it small too. The art waits for the lock screen as the screen wakes and leaves the moment it starts to sleep. The Album art page previews the choice.
- **Notification pulse**: when a notification that would alert arrives on the lock screen or the always-on display, the screen's edge glows in your wallpaper's Material colours, rising from the bottom up both sides, then fading; never over apps or the home screen. Ongoing, silent and Do Not Disturb-held notifications do not light it. Its page previews it; tap the preview to play it again.
- **Charging effects** (under **Visualizer**): energy flows into the lock icon as you plug in, with its own movement, shape and colour for a charger, USB, wireless and Extreme charging, then rests out of sight; at an 80% limit, 80% is full; with only what SystemUI's charging line does not say (power now, its peak, the charger's limit, current, temperature, USB mode and speed, each its own switch, and port warnings) in one more line just above it, in its style, and a dim outline filled to the level on the always-on display. While music plays, the visualizer opens up round it so both show.
- **Carrier name:** show a name of your own at the top left of the lock screen in place of the carrier's, "No SIM" text included. The shade and Quick Settings keep the carrier's.
- **Smooth settings pages:** every page slides in and out with its preview, and rows a setting shows, hides or greys glide into place.
- **Compatibility & diagnostics:** every host member checked on the phone before anything installs, per-feature fallbacks, and Safe Mode after repeated crashes.

Every setting in detail: [features](docs/features.md).

## Screenshots

Taken on a Pixel 8 Pro running Android 17 QPR1. "Neon Rain" and its art are a made-up
demo track, and the charging is simulated, Extreme charging included. Open a section to see it.

<details>
<summary><b>🕘 Clock styles</b> · eight lock screen looks, each with the subject in front</summary>
<br>

<table>
<tr>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/lock-ios.jpg" width="200" alt="iOS: AXS66Clock on one line"><br><sub><b>iOS</b><br>AXS66Clock on one line</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/lock-hyper.jpg" width="200" alt="Hyper: outlined figures down the screen"><br><sub><b>Hyper</b><br>outlined figures down the screen</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/lock-headline.jpg" width="200" alt="Headline: time, weekday and date as one block"><br><sub><b>Headline</b><br>time, weekday and date as one block</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/lock-poster.jpg" width="200" alt="Poster: a bold date title, a serif time"><br><sub><b>Poster</b><br>a bold date title, a serif time</sub></td>
</tr>
<tr>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/lock-one.jpg" width="200" alt="One: tall, light, hour over minute"><br><sub><b>One</b><br>tall, light, hour over minute</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/lock-horizon.jpg" width="200" alt="Horizon: one wide hairline line"><br><sub><b>Horizon</b><br>one wide hairline line</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/lock-dot.jpg" width="200" alt="Dot: a five-by-seven dot matrix"><br><sub><b>Dot</b><br>a five-by-seven dot matrix</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/lock-cinema.jpg" width="200" alt="Cinema: towering condensed figures"><br><sub><b>Cinema</b><br>towering condensed figures</sub></td>
</tr>
</table>

</details>

<details>
<summary><b>📐 Size and width</b> · the iOS clock across its controls</summary>
<br>

<table>
<tr>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/ios-size-smallest.jpg" width="200" alt="Smallest size: Google's own clock height"><br><sub><b>Smallest size</b><br>Google's own clock height</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/ios-size-largest.jpg" width="200" alt="Largest size: the tallest iOS 26 clock"><br><sub><b>Largest size</b><br>the tallest iOS 26 clock</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/ios-width-narrowest.jpg" width="200" alt="Narrowest width: heavier figures as they narrow"><br><sub><b>Narrowest width</b><br>heavier figures as they narrow</sub></td>
</tr>
</table>

</details>

<details>
<summary><b>🎛️ Clock sheet</b> · Wallpaper & style's own tabs, and two of the module's</summary>
<br>

<table>
<tr>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/picker-clock.png" width="200" alt="Style: every style and the width slider"><br><sub><b>Style</b><br>every style and the width slider</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/picker-color.png" width="200" alt="Color: the theme or a colour of your own"><br><sub><b>Color</b><br>the theme or a colour of your own</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/picker-size.png" width="200" alt="Size: size steps and adaptive size"><br><sub><b>Size</b><br>size steps and adaptive size</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/picker-position.png" width="200" alt="Position: drag the clock, and its always-on place"><br><sub><b>Position</b><br>drag the clock, and its always-on place</sub></td>
</tr>
<tr>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/picker-custom.png" width="200" alt="Custom: your own font, weight, height, width, spacing"><br><sub><b>Custom</b><br>your own font, weight, height, width, spacing</sub></td>
</tr>
</table>

</details>

<details>
<summary><b>🪄 Depth effect</b> · its pages and the subject editor</summary>
<br>

<table>
<tr>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/page-depth-effect.png" width="200" alt="Depth effect: Edit subject and Detect again buttons"><br><sub><b>Depth effect</b><br>Edit subject and Detect again buttons</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/page-depth-effect-2.png" width="200" alt="Clock layer: in front, behind the subject, or behind what is near it"><br><sub><b>Clock layer</b><br>in front, behind the subject, or behind what is near it</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/page-depth-effect-3.png" width="200" alt="Subjects and readability: which subjects cover the clock, and when it comes forward"><br><sub><b>Subjects and readability</b><br>which subjects cover the clock, and when it comes forward</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/page-depth-motion.png" width="200" alt="Motion: tilt, moving wallpaper layers, home screen too"><br><sub><b>Motion</b><br>tilt, moving wallpaper layers, home screen too</sub></td>
</tr>
<tr>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/editor.jpg" width="200" alt="Edit subject: paint to add or erase"><br><sub><b>Edit subject</b><br>paint to add or erase</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/editor-overlay.jpg" width="200" alt="Overlay: the subject tinted over the photo"><br><sub><b>Overlay</b><br>the subject tinted over the photo</sub></td>
</tr>
</table>

</details>

<details>
<summary><b>💿 Album art</b> · the music's own picture on the lock screen</summary>
<br>

<table>
<tr>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/lock-large-player.jpg" width="200" alt="Large player: the art fills the card, with large controls"><br><sub><b>Large player</b><br>the art fills the card, with large controls</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/lock-large-player-several.jpg" width="200" alt="Several players: the others wait as small records; tap or swipe"><br><sub><b>Several players</b><br>the others wait as small records; tap or swipe</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/lock-small-player.jpg" width="200" alt="Swiped up: Android's small player, with room for notifications"><br><sub><b>Swiped up</b><br>Android's small player, with room for notifications</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/lock-album-art-both.jpg" width="200" alt="Both: the art behind everything too"><br><sub><b>Both</b><br>the art behind everything too</sub></td>
</tr>
</table>

</details>

<details>
<summary><b>🎵 Music visualizer</b> · round the fingerprint sensor, in Material's language</summary>
<br>

<table>
<tr>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/lock-visualizer-bars.jpg" width="200" alt="Bars: pill bars round the sensor"><br><sub><b>Bars</b><br>pill bars round the sensor</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/lock-visualizer-wave.jpg" width="200" alt="Wave: Material's wavy ring"><br><sub><b>Wave</b><br>Material's wavy ring</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/lock-visualizer-bloom.jpg" width="200" alt="Bloom: soft shapes for bass, mids and treble"><br><sub><b>Bloom</b><br>soft shapes for bass, mids and treble</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/lock-visualizer-spectrum.jpg" width="200" alt="Spectrum: an analyser whose peaks hold and fall"><br><sub><b>Spectrum</b><br>an analyser whose peaks hold and fall</sub></td>
</tr>
<tr>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/lock-visualizer-horizontal-bars.jpg" width="200" alt="Horizontal bars: either side, fading in from the sensor"><br><sub><b>Horizontal bars</b><br>either side, fading in from the sensor</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/lock-visualizer-horizontal-wave.jpg" width="200" alt="Horizontal wave: a ripple running outward"><br><sub><b>Horizontal wave</b><br>a ripple running outward</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/lock-visualizer-minimal.jpg" width="200" alt="Minimal icon: the circle fades, the lock shrinks"><br><sub><b>Minimal icon</b><br>the circle fades, the lock shrinks</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/aod-visualizer.jpg" width="200" alt="Always-on display: still, thin and dimmed"><br><sub><b>Always-on display</b><br>still, thin and dimmed</sub></td>
</tr>
</table>

</details>

<details>
<summary><b>🔌 Charging effects</b> · a shape of its own for each way to charge</summary>
<br>

<table>
<tr>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/lock-charging.jpg" width="200" alt="Charger: a soft burst filled to the level"><br><sub><b>Charger</b><br>a soft burst filled to the level</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/lock-charging-usb.jpg" width="200" alt="USB: a rounded square"><br><sub><b>USB</b><br>a rounded square</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/lock-charging-wireless.jpg" width="200" alt="Wireless: a flower"><br><sub><b>Wireless</b><br>a flower</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/lock-charging-extreme.jpg" width="200" alt="Extreme charging: a sharp star, for Pixel 11 Pro"><br><sub><b>Extreme charging</b><br>a sharp star, for Pixel 11 Pro</sub></td>
</tr>
<tr>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/lock-visualizer-charging.jpg" width="200" alt="With music: the visualizer opens up round the charge"><br><sub><b>With music</b><br>the visualizer opens up round the charge</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/aod-charging.jpg" width="200" alt="Always-on display: a dim outline filled to the level"><br><sub><b>Always-on display</b><br>a dim outline filled to the level</sub></td>
</tr>
</table>

</details>

<details>
<summary><b>🌙 Always-on display</b> · the photo kept when the screen is off</summary>
<br>

<table>
<tr>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/aod-default.jpg" width="200" alt="Off: SystemUI's own black display"><br><sub><b>Off</b><br>SystemUI's own black display</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/aod-color.jpg" width="200" alt="Color: your wallpaper, dimmed"><br><sub><b>Color</b><br>your wallpaper, dimmed</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/aod-black-and-white.jpg" width="200" alt="Black & white: in greys, dimmed"><br><sub><b>Black & white</b><br>in greys, dimmed</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/aod-dots.png" width="200" alt="Dots: only the subject, the fewest pixels lit"><br><sub><b>Dots</b><br>only the subject, the fewest pixels lit</sub></td>
</tr>
</table>

</details>

<details>
<summary><b>⚙️ Settings and diagnostics</b> · everything is in Wallpaper & style</summary>
<br>

<table>
<tr>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/picker-lock-screen.png" width="200" alt="Lock screen: the module's entries"><br><sub><b>Lock screen</b><br>the module's entries</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/page-always-on-display.png" width="200" alt="Always-on display: live preview and appearances"><br><sub><b>Always-on display</b><br>live preview and appearances</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/page-at-a-glance.png" width="200" alt="At a Glance: hide the card under large clocks, lock screen and always-on apart"><br><sub><b>At a Glance</b><br>hide the card under large clocks, lock screen and always-on apart</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/page-diagnostics.png" width="200" alt="Diagnostics: every feature checked on your build"><br><sub><b>Diagnostics</b><br>every feature checked on your build</sub></td>
</tr>
<tr>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/page-visualizer.png" width="200" alt="Visualizer: Music visualizer, Charging effects and Album art together"><br><sub><b>Visualizer</b><br>Music visualizer, Charging effects and Album art together</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/page-music-visualizer.png" width="200" alt="Music visualizer: live preview and the four styles"><br><sub><b>Music visualizer</b><br>live preview and the four styles</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/page-music-visualizer-2.png" width="200" alt="Shape and Response: grouped sliders; spacing only where the style draws apart lines"><br><sub><b>Shape and Response</b><br>grouped sliders; spacing only where the style draws apart lines</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/page-charging-effects.png" width="200" alt="Charging effects: each charging detail its own switch"><br><sub><b>Charging effects</b><br>each charging detail its own switch</sub></td>
</tr>
<tr>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/page-album-art.png" width="200" alt="Album art: live preview and three styles"><br><sub><b>Album art</b><br>live preview and three styles</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/page-album-art-2.png" width="200" alt="Player options: large controls, and what a tap on the icons does"><br><sub><b>Player options</b><br>large controls, and what a tap on the icons does</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/page-notification-pulse.png" width="200" alt="Notification pulse: tap the preview to play it"><br><sub><b>Notification pulse</b><br>tap the preview to play it</sub></td>
<td align="center" valign="top" width="25%"><img src="docs/screenshots/page-carrier-name.png" width="200" alt="Carrier name: a name of your own"><br><sub><b>Carrier name</b><br>a name of your own</sub></td>
</tr>
</table>

</details>

## Install

1. Get the APK from [Releases](https://github.com/MrxSiN/PixelLockScreenEvolved/releases).
2. Enable it in [Vector](https://github.com/JingMatrix/Vector) or any framework implementing libxposed API 102. Its scope (System UI and Wallpaper & style) is set for you.
3. Restart System UI and force-stop Wallpaper & style once.
4. Wallpaper & style → **Clock** → choose a clock → Apply. Optionally, Lock screen → **Depth effect**.

Needs a Pixel on Android 17 QPR1 (API 37), and root for the framework. The module has no icon or screen of its own: every control is in Wallpaper & style.

## Compatibility

| Build | Android | Status |
|---|---|---|
| `CP4A.261205.008.B2` | 17 QPR1, December 2026 | ✅ Verified; every contract checked in CI |
| `CP4A.261105.040.A1` | 17 QPR1, November 2026 | ✅ Verified; every contract checked in CI, three renamed members found with DexKit |
| `CP3A.261005.005` | 17 QPR1, October 2026 | ✅ Verified |
| `CP3A.260905.009` | 17 QPR1, September 2026 | ✅ Verified |
| `CP2A.260805.005` | 17, August 2026 | ✅ Verified |

Tested on a Pixel 8 Pro, and in part on a Pixel 11 Pro, with Vector 2.2. Monthly builds rename SystemUI's internal members. The module finds them again by what they are, and switches a feature off rather than guess when it can't; the rest keep working. History: [changelog](CHANGELOG.md).

## Known limits

- Live wallpapers are drawn by their own apps, so they have no depth effect.
- Finding a new photo's subject takes about 12 seconds, once (about 23 with the depth map).
- Checked on two phones: a Pixel 8 Pro for every feature, and a Pixel 11 Pro for the large player, music visualizer and charging effects.

## Troubleshooting

| Problem | Try |
|---|---|
| A clock or the depth effect is missing | Wallpaper & style → Lock screen → **Compatibility & diagnostics** shows which feature is off and why. |
| The subject's outline is wrong | Depth effect → **Detect again**, or **Edit subject** to paint it. |
| System UI keeps crashing | Safe Mode turns the module off after three crashes in a minute; restore it from its notification once the cause is fixed. |
| Anything else | Disable the module and restart System UI: the lock screen falls back to the default clock. |

More: [recovery](docs/features.md#recovery).

## How it works

Most lock screen modules draw a clock over SystemUI's and hide the real one. This one adds its clocks to SystemUI's own clock registry, so SystemUI lays them out, dims them for the always-on display, moves them for burn-in and previews them itself, and Wallpaper & style lists and stores them like any clock. Every host member a feature needs is declared as a contract, checked before anything installs, and checked in CI against each verified Pixel build. The depth effect's models run in the module's own app, on the device.

[Architecture](docs/architecture.md) · [depth effect](docs/depth-effect.md) · [all docs](docs/README.md) · [`HOOK_NOTES.md`](HOOK_NOTES.md)

## Support

If the module is useful to you, you can [sponsor its development](https://github.com/sponsors/MrxSiN).

## Credits and license

[libxposed](https://github.com/libxposed/api), [Vector](https://github.com/JingMatrix/Vector),
[DexKit](https://github.com/LuckyPray/DexKit), [ONNX Runtime](https://onnxruntime.ai),
[BiRefNet](https://github.com/ZhengPeng7/BiRefNet) (MIT),
[Depth Anything V2](https://github.com/DepthAnything/Depth-Anything-V2) (Apache 2.0),
[Inter](https://github.com/rsms/inter) (OFL 1.1) and AXS66Clock, distributed with permission.

GPL-3.0. See [LICENSE](LICENSE) and [NOTICE](NOTICE.md).
This project is not affiliated with Google or Apple.
