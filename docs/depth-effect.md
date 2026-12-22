# Depth effect

The subject of a photo wallpaper in front of the large clock. This page covers
how the subject is found, how it is drawn, and why the service that finds it is
safe to export. `HOOK_NOTES.md` has the model's measurements and the SystemUI
signatures.

## From photo to layer

SystemUI draws a still lock screen photo itself. Each time it draws one it has
not drawn before, the photo is taken as drawn, scaled straight to the size it
is segmented at (its long side at most 1024 px, stretched as the wallpaper
surface stretches it), and sent to the module's own app, which finds the
subject's mask with BiRefNet_lite on ONNX Runtime. Nothing leaves the device.

### Edges

The model answers at 1024 px square. Its confidence (a sigmoid of its logits)
is stretched bilinearly over the photo and then run through a guided filter
(`depth/GuidedFilter`, grey guide from the photo's luma, radius the photo's
long side / 128, ε 2·10⁻³) before the edge is eased into alpha (`MaskEdge`).
Stretching the answer alone smeared the outline over as many pixels as the
photo is larger than the model's input; the filter pulls it back onto the
photo's own edges. It runs in the module's app, not SystemUI, and added about
a second to a 13 s segmentation on a Pixel 8 Pro (MEASURED once: 13 059 ms for
a 1024×872 photo).

### Cache

A mask already found is read back from disk, from
`/data/user_de/0/com.android.systemui/files/pixel_lock_screen_evolved_depth_<model>_v2/`.
Each file starts with a magic number and its size and ends with a CRC32 of its
alpha; it is written to a temporary file and renamed into place, so a reader
never sees half a mask, and leftovers of a write cut short are removed at
start. A mask whose size is not the one the photo is segmented at now is not
used. Reading a mask marks it as just used, and the six most recently used are
kept. The photo's key samples it at 64 px a side (32 before, at which two
edits of one photo could share a mask). `_v2` sends masks found before the
edge refinement back to be found once more.

### Memory

The subject is kept as an `ALPHA_8` matte the size of the wallpaper surface:
the clock's erasing, the adaptive position and the always-on display's dots
read only its alpha. It used to be an `ARGB_8888` cut-out, four times the
size, and the photo was also held at the surface's size until its subject was
found, then packed as a PNG for a later reprocess. Now only the photo at
segmentation size (about 3.5 MB for 1024×872) is kept. For a 1344×2992 surface
that is about 4 MB for the matte where 16 MB went to the cut-out alone
(computed from bitmap sizes, NOT MEASURED with `dumpsys meminfo`).

### Stale masks

A new photo clears the last one's subject at once: before, the old subject was
erased from the time over the new photo for the seconds its subject took to
find. A matte that comes back after a newer photo or look was asked for is
dropped, the photo a request is for is read across threads through a volatile
field, and a reprocess for a photo since replaced does nothing.

### Which subjects

**Subjects in front** keeps all or only the main subject: the mask is looked at
on a 64-cell grid, touching ink cells are one subject, the one with the most
alpha is kept with a cell's margin and the others cleared
(`host/SubjectComponents`). It is applied to the mask kept, so changing it
needs no new segmentation.

### Depth map

The service also runs Depth Anything V2 Small (int8, 27 MB, from
`onnx-community/depth-anything-v2-small`; the fp16 export needs an fp16
`BiasGelu` kernel ONNX Runtime's Android CPU backend does not have) on the same
photo, at 518 px on its long side in whole 14 px patches, and sends back how
near each pixel is, stretched between its 2nd and 98th percentiles. It is kept
beside the mask (`.depth`). With **In front of the clock: Depth map**
(`DepthLayers`), `host/DepthComposite.depthEdits` turns the depth into marks
of the same kind as a person's edits. A pixel the mask missed is added where it
is at most 10 steps out of 255 farther than the subject's median depth and is
reached from the subject through such pixels (4-neighbours), so a railing or a
hand held out stands in front, and a near patch elsewhere (the ground in a
corner) or a wall just behind the subject does not. A pixel of the mask is
removed only where the mask is unsure of it (alpha under 250) and it is 65
steps or more behind the median (sky between an arm and a body). Either change
is kept only where it is wider than a band of the guided filter's radius / 2
(4 px at 1024; a morphological opening), and only the edges the depth changed
are snapped to the photo with `snapEdits`, as brushed edits are.

The depth map is found at 518 px and its edges are soft, so along the outline
it reads the subject as partly the wall and the wall as partly the subject.
Taken as it came (2026-11-28, before these two rules), it cut a band out of the
test photo's hair, cap and shoulders, 4 624 px of a 1024 x 668 photo, where the
time then showed through, and took away a block of hair the mask was sure of
(alpha 255) that it could not tell from the wall (depth 89 against the wall's
69 and the subject's median 201). With the rules, that photo's subject is the
mask as found: nothing added or removed (computed offline from the phone's own
mask, depth map and wallpaper), and the lock screen shows the time behind a
clean outline (checked on the device). Before that (to 2026-11-27) a soft ramp
about a plane 25 steps behind the median added anything that near anywhere in
the photo, left the time half erased in blotches where a wall or the ground
stood near the plane, and ran the whole mask through the guided filter a second
time, softening its edges. The depth model is loaded and run only while the depth
map is chosen (`KEY_DEPTH` on the request); a mask kept without a depth map is
asked for once it is wanted, alone: the request says the mask is known
(`SubjectMaskContract.KEY_MASK_KNOWN`) and the service runs only the depth
model. MEASURED 2026-11-28: choosing the depth map for a photo whose mask was
kept without one took 1 402 ms (1024x668), where both models had taken about
23 s. A careful look with both models took 20 s on the test
phone (MEASURED once, warm); a plain look at a 460 x 1024 preview photo
11.9 s.

### Cost

MEASURED on the Pixel 8 Pro, `CP4A.261105.040.A1`, 2026-11-25:

- **Where the service runs.** SystemUI bound it as an ordinary background
  service, so whenever the phone was not in use it ran in the `background`
  cpuset, cores 0 to 3 only, and a careful look took 64.7 s and 90.3 s. It is
  bound `BIND_IMPORTANT` now, at SystemUI's own foreground level while a
  request is open: `top-app`, cores 0 to 8, and the same look took 20.1 s and
  24.5 s with the screen off.
- **The guided filter** sums its boxes in separable running sums: five images
  of floats instead of nine and a summed-area table of doubles, 17 MB instead
  of 39 MB of working arrays at 1024 x 872, and 18.2 ms instead of 31.8 ms on
  the desk JVM, the output the same to 1.2e-7. In SystemUI, laying the subject
  out by depth reads its guide a row at a time, as Rec. 601 luma, rather than
  the photo's colours whole and an sRGB power function per pixel.
- **Threads.** Both ONNX sessions run on half the cores
  (`SubjectSegmenter.sessionOptions`); ONNX Runtime took one per core, and at
  SystemUI's foreground level a look left the phone's UI stuttering. MEASURED
  2026-11-28: a careful look with the depth map took 23 468 ms (1024x668,
  the service at about 410% CPU); SystemUI's frames while the shade was
  opened and closed five times during it: 1.82% janky, 95th percentile 19 ms,
  against 5.86% and 27 ms with no look running.
- **Each frame of a reveal** the scrim's reveal is read as a primitive (NaN
  where it cannot be read), so neither the depth layer nor the always-on
  wallpaper boxes a float per frame, and a thinning numeral line interpolates
  into paths it keeps while its text holds rather than making new ones. One's
  doze step peaked at 0.2 ms after this, against 0.7 ms (MEASURED with atrace,
  2026-11-28).
- **Startup.** Every patch of a host shares one `ClockPluginApi`
  (`ClockPluginApi.of`); SystemUI's hooks installed in 19 to 23 ms over four
  cold starts, against 21 to 30 ms before.
- **Each frame** of the lock screen, the tilt follower walks its clocks by
  index and Google's clock reads whether it dozes from its display's cached
  state, not from `PowerManager` over Binder; nothing of it is asked while the
  effect is off. Wallpaper & style encodes a previewed photo off its main thread.

### Editing the subject

**Edit subject** on the Depth effect page asks SystemUI (`DepthEditRequest`)
to open `host/DepthMaskEditor`, a window of SystemUI's own over the picker,
since the photo and its mask never leave SystemUI. It opens only while the
phone is unlocked: an overlay opened over the keyguard waited hidden until the
next unlock.

The photo opens fitted to the part of it the lock screen shows, outlined and
with the rest darkened (computed from `LockWallpaperFeed.place` at rest). One
finger paints with the chosen tool: **Add** to the subject, **Erase** from it,
or **Restore** a part to what was found. Two fingers pinch to zoom (up to 16x
the whole photo, settling back inside its range with a rubber band) and drag;
a quick two-finger tap undoes; a stroke a second finger joins within 220 ms is
taken back, so starting a pinch never paints. Strokes are dabbed along their
path (`host/SubjectEdits`), so a fast finger leaves no gaps, and each stroke,
and **Reset**, is one step of undo and redo (50 kept). The brush size is a
slider measured on screen, shown as a ring; while painting, a loupe in a top
corner shows what is under the finger at twice the zoom. Three looks show the
subject: **Subject** (the rest greyed and darkened), **Overlay** (the subject
tinted) and **Photo**. The backdrop is the photo blurred; colours are the
system's own Material You palette and icons are drawn in code
(`host/EditorIcon`), as SystemUI cannot load the module's resources. Closing
with unsaved edits asks first.

Edits are kept beside the mask (`.edit`, one mark per pixel: untouched, added
or removed), laid over whatever the mask and depth map make, and forgotten
with the mask when the subject is found again. Checked on the device
(CP4A.261105.040.A1, 2026-11-27): pinch, pan, two-finger tap undo, loupe,
fit-back, discard, and a saved band erasing the time with **Depth first**.

The subject stands in front of the small face too, the one SystemUI shows
beside notifications, for this module's clocks and Google's alike: each face
gets its own layer, weighed for readability on its own. Only the large face
follows the tilt.

The editor's look (2026-11-27): glass bars over the photo, undo and redo
grouped, **Done** with a check; the brush's ring is drawn in its tool's colour
(Add the accent, Erase the error colour, Restore white); holding the compare
button shows the subject as found, before any edits; reset is an icon and says
that Undo brings the edits back. It comes in with the backdrop fading up, the
photo growing into place and the bars sliding in a beat apart, and leaves the
same way reversed, over a translucent window so Wallpaper & style shows through
as it goes (the window was opaque, so the old fade went to black and cut).

Brushed edits are snapped to the photo's own edges when the matte is laid out
(`DepthComposite.snapEdits`): within the guided filter's radius (the photo's
long side / 128) of a stroke's edge, the alpha eases toward itself run through
the guided filter on the photo's luma, so a stroke that runs a few pixels past
a shoulder is pulled back to it. Deep inside a stroke, and away from any, it is
left as painted. A stroke that overshoots by more than the radius keeps its
edge.

**Detect again** asks first while a subject is found, since it throws
that subject and any edits away.

### Layers and depth planes

The photo is three layers, nearest first: the subject (the matte above), what
the depth map finds near it (`DepthComposite.nearLayer`: no more than 60 steps
out of 255 behind the subject's median depth, eased in over 16 steps either
side, less the subject; only with **Foreground: Subject and depth**), and
the rest. **Clock layer** (`DepthClockPlane`) stands the clock among them: in
front of everything (nothing is erased from its time), behind the subject (as
before), or behind the near layer too, which `DepthLayer` then erases from the
time as well. The **Pick** tool of the subject's editor takes a whole subject
(`SubjectComponents.subjectAt`) out from in front of the clock or puts it back,
as one edit to undo, kept with the brushed edits.

### Tilt motion and the moving photo

Its settings are on a page of their own, **Depth effect → Motion**
(`PickerDepthMotionPage`). It and the Depth effect page itself pin SystemUI's
own lock screen preview asked with `KeyguardAodPreview.DEPTH_KEY`: SystemUI
marks that preview (`DepthPreviews`), and `DepthLayer` erases the subject from
its clock and lets the clock follow the tilt as on the lock screen. The picker
draws the photo under the preview at the screen's own size, so the erased
time shows it through; the photo itself stands still there.

With **Tilt motion** on, `host/MotionParallax` reads the game rotation vector
(no magnetometer), side to side and toward the face (`forwardTilt`), measured
from how the phone has been held over the last couple of seconds, so only
movement shows, and follows it on a critically damped spring a frame at a time,
so the layers glide between the sensor's readings and back to rest as the lock
screen goes. A change smaller than 1% of the full tilt is not followed: a still
phone reads a little noise, and each move redraws the wallpaper. Each layer
moves by its depth (`DepthPlanes`): the background 0, the near layer 0.6, the
clock 2, 1 or 0.3 by its plane, the subject 1.4, times **Motion strength**
(0.5 to 2 of 12 dp). The clock moves only sideways: its height is pinned every
frame by its position.

With **Move wallpaper layers** (`DepthParallaxWallpaper`), `host/ParallaxWallpaper`
draws SystemUI's own wallpaper surface again while the layers are away from
rest, on a thread of its own: the photo, the background filled in where the
layers stood (`HoleFill`, push-pull at 384 px on the long side, from what is
surely background), then the near layer and the subject, each the photo through
its matte, moved. Back at rest it draws the photo once as SystemUI did and
leaves the surface alone. The photo is kept as a hardware bitmap, at most 1.25x
the screen's long side, only while chosen. No host method is hooked for it.
The clock's cut-out moves with the subject (`ParallaxWallpaper.drawing`).

With **Move on home screen too** (`DepthHomeMotion`, `pixel_lock_screen_evolved_depth_home_motion`,
off by default) the same layers move on the home screen. No clock asks there, so
`ParallaxWallpaper` holds the motion (`MotionParallax.holdHome`) while
`homeMotionWanted`: the layers are ready, the lock screen's engine also draws
the home screen (`LockWallpaperFeed.sharedWithHome`, engine flags include
`FLAG_SYSTEM`: one photo for both), the engine is visible
(`WallpaperService.Engine.isVisible`, re-read on each `onVisibilityChanged`),
the screen is interactive and `KeyguardManager.isKeyguardLocked` is false;
re-read on screen on/off and user present. Animations turned off are noticed on
the next sensor reading (`MotionParallax.onSensorChanged`, a static read; frames
alone would miss a phone lying still). A keyguard that shows with
the screen on is not followed: it shows the same photo, whose layers move there
anyway. An earlier draft also re-read every 2 s while held; that poll made two
Binder calls on SystemUI's main thread and was dropped in review.

A home screen with a photo of its own (the lock screen's engine lacks
`FLAG_SYSTEM`; another `ImageWallpaper` engine draws the home screen with
`FLAG_SYSTEM` alone) gets layers of its own. The lock screen's
`LockWallpaperFeed` hands that engine's draws, scroll, zoom and visibility to a
second feed made `forHome` (`homeFeed`); it installs no hooks of its own. That
feed is read for the first time from its engine the first time the engine is
shown (`onVisibilityChanged`), as after a hot reload, when no draw has reached
the new code. `HomeWallpaperDepth` finds the photo's layers as the lock screen's
are found: the mask kept on disk for it, else the module's app, laid out by the
same settings (`depthSceneOf`, shared with `KeyguardDepthEffect`). No clock,
status, notification, editor or preview follows it. A second `ParallaxWallpaper`
made `forHome` draws and holds the motion for it; it leaves the lock screen
clock's cut-out (`ParallaxWallpaper.drawing`) alone. `MotionParallax.holdHome`
keeps who holds it, so one renderer letting go never releases the other's hold.
Each renderer draws only while its engine is visible, so neither redraws a
wallpaper hidden behind the other. Wanted only while the depth effect, Move
wallpaper layers, Tilt motion and Move on home screen too are all on; when the
home screen shares the lock screen's photo again, the second feed forgets its
engine and both let go of what they kept.
The layers are drawn on the engine's surface in its own pixels, so the
launcher's scroll and zoom move them with the photo; the shift is scaled by the
zoom as on the lock screen.

Device (EXECUTED 2026-12-19, Pixel 8 Pro `CP4A.261205.008.B2`, shared wallpaper `mWhich=3`), read
from SystemUI's Game Rotation Vector registrations in `dumpsys sensorservice`: the setting on, on
the home screen, registers the sensor; opening Settings releases it, going home holds it again;
`animator_duration_scale 0` releases it within 5 s with the phone lying still; screen off releases
it. The owner then confirmed the layers move under a real tilt on the home screen (EXECUTED by
hand, 2026-12-19).

Alignment (EXECUTED 2026-12-19, a probe build that pins the lean at 0.9 while the home screen holds
the motion, so the shifted layers can be photographed; home screen blurred by Pixel Launcher
Evolved): home, All apps and Overview screenshots with the motion off and on differ only where the
subject's layer moved (difference images); in Overview the shifted layer follows the zoom and in
All apps it shows faintly behind the scrim (no pixel differs by more than 8 levels); no doubled or
torn edges. 16 of 16 swipes opened All apps with the motion on and off alike. NOT RUN: page swipes
(the phone has one home page).

#### What the motion costs a swipe

Each frame of the layers redraws the whole wallpaper surface, and SurfaceFlinger blurs again
whatever stands over it. So:

- the layers stand still while the screen is touched, or the wallpaper zooms or scrolls, and for 1 s after
  (`MotionParallax.hold`). The touches come from the engine itself (`WallpaperService.Engine.onTouchEvent`,
  asked for with `setTouchEventsEnabled` as the engine is shown);
- otherwise they move every other frame of a 120 Hz screen (`FRAME_MS`);
- a layer is cut out with one shader pass over its opaque bounds (`Cutout`), not three
  full-surface `saveLayer`s;
- before a hot reload the old code's motion is ended (`ParallaxWallpaper.retire`). Vector keeps old
  code loaded, and three copies were found reading the sensor and drawing at once. A copy from
  before this change cannot be ended so: restart SystemUI once after updating from it.

MEASURED 2026-12-22, Pixel 8 Pro `CP4A.261205.008.B2`, 120 Hz, probe builds with a synthetic tilt:

| | Before | After |
|---|---|---|
| Home swipes, janky launcher frames, tilting (still) | 64 (4) | 10 (8) |
| Lock screen swipes, janky frames, large clock (motion still: 49) | 285 | 35 |
| Lock screen, SystemUI frames janky / 95th percentile | 10.97 % / 53 ms | 1.24 % / 22 ms |
| Wallpaper frames a second, no touch | 124-125 | 62 |

The home swipes before and after did not follow the same path (the first run also opened the
feed); within the after run, tilting and still are like for like. NOT RUN: Pixel 11 Pro.

Separate home and lock wallpapers, before the home photo had layers of its own (EXECUTED
2026-12-19, the owner set a home-only wallpaper; the wallpaper service then listed a system
wallpaper `mWhich=1` and a lock wallpaper `mWhich=2`): with the home motion on, SystemUI registered
no Game Rotation Vector listener across the home screen and All apps, and the home screen stayed
flat. The owner asked for its layers to move too.

With layers of its own (EXECUTED 2026-12-19, same phone and wallpapers, hot reloaded): going home
from Settings read the home photo ("Finding the subject of the home screen photo"), the module's app
found its subject and depth in 10.8 s on a 768x1024 copy, then "Depth layers ready for the home screen
photo", and SystemUI registered the sensor. Sensor registration, step by step: Settings open, off;
home, on; screen off, off; lock screen, off; unlocked to home, on; setting off, off; setting on, on.
The home screen draws its photo whole. NOT RUN: the layers moving under a hand-held tilt with
separate photos, and the lock screen's own motion after this change (both need someone holding the
phone); SystemUI memory with both scenes held, NOT MEASURED.

Per-event cost, 2026-12-19: the wallpaper hooks that run on every scroll and zoom frame
(`offsetsChanged`, `zoomChanged`, and the draw and visibility hooks) find the feed an engine belongs
to with one reflective read of its flags (`LockWallpaperApi.flags`, through `Invoke` with a shared
empty argument array); a home screen photo of its own had cost up to three reads per event. The
tilt frame reuses its screen and surface sizes while they stand instead of making two objects per
frame. Checked in the release DEX (`scripts/dex-audit.py`): one `Method.invoke` and no allocation in
`followerOf`; `onFrame` allocates only when a size changes. Device (EXECUTED 2026-12-19, hot reloaded
into SystemUI as versionCode 316): sensor on at home, off one second after the Google feed covers
it, on again at home, off with the screen off. Timing NOT MEASURED (no probe build).

MEASURED on the Pixel 8 Pro, `CP4A.261205.008.B2`, 2026-12-08: with a
throwaway build faking a continuous tilt, the drawing thread used 0.52 s of CPU
over 5 s at the display's rate; with the real build on a still phone, 0 s over
5 s, and SystemUI's main thread 120 and 108 ticks per 5 s with Tilt motion on
against 117 and 90 off (within the usual ±10% drift). Checked on screen
recordings of that fake tilt: the subject moves against the background, the
time's cut-out follows it, and the filled background shows only as a soft
sliver at the subject's moving edge. The motion under a real hand was NOT RUN
(the phone lay on a desk).

Before 2026-12-08 the shift was the clock's alone, sideways, stepped at the
sensor's rate.

The lean is read from where "up"
points in the phone's frame (`sideTilt`); `getOrientation`'s roll, used
before, locks up as the phone stands upright, as it is held to read the lock
screen, so small leans swung the clock to its ends and could wrap. The shift is
added to the face's translation rather than replacing it, since the iOS face
also moves itself to centre a time wider than its room. The sensor listens
only while a clock asks before a frame and stops 1.5 s after the last ask; it
is off with animations off. Checked on the device: the sensor is active while
the lock screen shows and stops once it is gone (`dumpsys sensorservice`); the
shift itself was NOT RUN by hand.

### Google's clocks and previews

The subject stands in front of Google's own large clocks too, and in
Wallpaper & style's preview of a photo not yet set; `HOOK_NOTES.md` has how
each is reached and why the preview's photo goes through SystemUI.

## In front of the time, or behind it

A face names what the subject may stand in front of (`ClockFace.depthView`):
the time, unless its design gives that place to something else, as Poster
gives it to its title.

The matte becomes a layer beside the large clock face, placed as
`WallpaperController` places the wallpaper (crop, scroll and zoom), erased from
the time alone and drawn as one layer with the face, so whatever fades, dims
or darkens the photo does the same to the subject.

Whether it stands in front is `host/TimeOcclusion`. The time is drawn
alpha-only at 128 px and read in parts: lines are runs of inked rows, digits
runs of inked columns within a line (gaps of up to 1.2% of the long side
bridged, so a dot matrix's dots join into digits), a part with under 30% of
the median digit's ink is a separator such as the colon, and a part wider
than 1.7 digits is split evenly. Stacked lines are the hour over the minute;
on one line, the hour is what comes before the colon.

| Bar | Balanced | Readability first |
|---|---|---|
| Most of the ink hidden | 40% | 25% |
| Least of any digit visible | 55% | 70% |
| Least of the hour, or the minute, visible | 60% | 75% |

Each bar is raised by up to 0.1 for thin strokes (ink under 30% of the digits'
boxes) and up to 0.1 for contrast under 3:1 between the clock's colour and the
mean luminance of the photo under the time. High-contrast text or a font scale
of 1.3 or more takes Readability first's bars. The bar is 0.05 lower for
keeping the subject in front than for bringing it there, so the answer holds
at the edge. **Depth first** always stands the subject in front. The previous
rule was one bar, 50% of the ink.

When the answer changes, the subject eases in front of the time or away from
it over about 0.6 s on a critically damped spring (it was a third of a
second, which read as a blink). As the clock changes size the subject is not
faded with the face's date: the time is carried across whole and slides
behind the subject as behind something really in front of it. Fading it in
showed the time through a half-erased subject, then sank it behind.
Between the lock screen and the always-on display the subject is cut from the
time only where the photo is seen through SystemUI's reveal scrim
(`host/ScrimReveal.kt`): it sweeps in with the photo on a wake and away with it
going to sleep, in the scrim's own shape, and the time is never cut over the
black. The cut runs ahead of the photo's light (twice its alpha), so the time
is seen over the subject only while the photo there is under half up: in step
with it, white digits lingered at half strength over the dark subject. Checked
frame by frame on screen recordings (2026-11-28), for the wake key and the
power button: waking, the time is whole while the photo is dark and goes behind
the subject within three frames of the photo showing; going to sleep, the
subject stays in front while the photo dims and the time comes back over about
four frames as it goes dark. `HOOK_NOTES.md` has how the scrim is read. Before, the
cut was timed by the doze: it showed as holes in the time over the black, and
going to sleep, where the doze jumps to 1 at once, the time came in front in a
frame. Where the scrim cannot be read (the always-on wallpaper patch off), the
doze still times it (`AodClockMotion`): the subject and the time
trade places over the first 30% of the move, whichever way it goes:
going to sleep the time comes out in front before the photo
has dimmed, and waking the subject is back in front before the photo has come
up, so the time slides into its place behind it. One order both ways left one
of them wrong: with the trade at the start of the doze, waking slid the time in
over the subject and sank it behind after; at its end, going to sleep showed
the time cut by a subject already fading to black. Checked on the device
(2026-11-28): waking, by screen recording, the subject is cut from the time
while the screen is still dark; going to sleep, by screencap in a loop (the
recorder stops as the display dozes), the time is whole over the subject in
the first dimmed frame. A move that turns back midway (woken while going to
sleep) changes order at once, a jump of the subject in or out.

## The segmentation service

`depth/SubjectMaskService` runs in the module's app, where the model and its
runtime live. SystemUI binds to it with a `Messenger` and sends
`SubjectMaskContract.SEGMENT` messages carrying the photo; the service answers
`MASK` or `FAILED` with the request's number.

One segmentation takes about 12 seconds and 2.3 GB on a Pixel 8 Pro, twice that
when asked to look carefully. Runs never overlap: one ONNX session at a time.
Requests are coalesced by `NewestOnlyWorker`: the run under way always
finishes, and of the requests that arrive meanwhile only the newest waits; each
one it replaces is answered `FAILED` with the reason `superseded`. SystemUI's
client (`host/SubjectMaskClient`) only listens for its latest request number, so
it never acts on a stale answer. Changing the wallpaper several times in a row,
or asking for a reprocess repeatedly, so costs at most two runs, not one per
change. On the test phone three reprocess requests a second apart ran twice.

## Exported-service threat model

SystemUI runs as its own uid, so it can reach the service only if the service
is exported, and any installed app can then try to reach it too. What an
attacker could want:

- **Burn CPU, memory and battery** by asking for segmentations, each seconds
  of CPU and gigabytes of memory.
- **Crash the module's app** with a malformed message, such as a `Bundle` that
  cannot be unparcelled.
- **Learn something** from the answers, although a mask describes only the
  photo the caller sent.

What stands in the way, in order:

1. **Binding needs `android.permission.STATUS_BAR_SERVICE`**
   (`AndroidManifest.xml`). It is a `signature|recents` platform permission:
   held by SystemUI on every Pixel build, granted otherwise only to
   platform-signed code, the system's recents app and the adb shell, and never
   to a downloaded app. Checked on `CP3A.260905.009` with
   `dumpsys package permission android.permission.STATUS_BAR_SERVICE` and
   `dumpsys package com.android.systemui`. The module is signed with its own
   key, so a signature permission of its own could not include SystemUI.
2. **Package visibility.** Android hides the module's package from apps that do
   not declare a query for it, so most apps cannot even resolve the service.
3. **Each message is checked** (`depth/SubjectMaskCallers`) before any of its
   data is read: the uid Binder reports for it (`Message.sendingUid`, which the
   caller cannot set) must be the uid `com.android.systemui` is installed
   under. Any other message is logged and dropped without an answer, so it
   neither costs a segmentation nor tells the sender anything.
4. **Work is bounded** by the single worker and `NewestOnlyWorker`, so even an
   allowed caller cannot queue more than one run behind the one under way.

What is not defended against: a caller that already runs as SystemUI, or as
root, the adb shell or the platform, already controls the lock screen and the
wallpaper the service would read.

SystemUI's receiver for previewed photos (`DepthPreviewBroadcast`) is exported
too. A sender must hold `SET_WALLPAPER_COMPONENT`, which no downloaded app is
granted, and must be the one Android names as Wallpaper & style
(`BroadcastReceiver.getSentFromPackage`); anything else is logged and dropped.
The worst an allowed sender can do is have one photo segmented, which the
picker does anyway as it previews one.

`SubjectMaskCallersTest` and `NewestOnlyWorkerTest` cover the caller check and
the coalescing.
