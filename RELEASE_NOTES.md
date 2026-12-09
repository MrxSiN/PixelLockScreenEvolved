# Pixel Lock Screen Evolved v0.1.0

**Fully compatible with Android 17 QPR1 (December 2026, `CP4A.261205.008.B2`),
tested on a Pixel 8 Pro.**

## Music visualizer and charging effects

- **Music visualizer** on the lock icon: Bars, Wave or Halo, round the
  fingerprint sensor or across the screen, moving with whatever plays, with a
  live preview, an optional minimal icon, and pulses, ripples and a shake for
  fingerprint and face unlock. A still, dimmed ring on the always-on display.
- **Charging effects**: a Material wavy ring filled to the battery's level,
  and one more line over SystemUI's own with power, current, battery
  temperature and USB connection, each its own switch.
- Both sit under **Visualizer** in the Lock screen list.

## Clocks

- **Your own clock font and type** in the clock sheet's new **Custom** tab:
  import a TTF or OTF and set weight, height, width, spacing and opacity.
- **Position** tab, and the iOS clock's place on the always-on display.

## Depth effect

- **Clock layer**: the clock in front of everything, behind the subject, or
  behind what the depth map finds near it too.
- **Move wallpaper layers**: the photo itself moves in layers with the tilt.
- The page pins SystemUI's own preview; **Edit subject** and **Detect again**
  are buttons.

## Always-on display and At a Glance

- Outline and Halftone looks, Only the subject, brightness, and a low-battery
  choice, with a live preview of your own always-on display.
- Hide At a Glance under the large clocks, on the lock screen and the
  always-on display apart.

## Smoother and lighter

- Settings pages glide: rows and sections shown or hidden by a setting fade
  and slide into place, clock sheet tabs fade in, and pages open and close
  with SystemUI's preview fading along.
- Live previews run at 60 frames a second (full rate while scrolling); the
  Music visualizer page takes about half the time per frame.
- The start-up check of SystemUI takes about a quarter of the time, and the
  compatibility report is written off the main thread.

See `CHANGELOG.md` for the full list.
