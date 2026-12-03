# Library pill + motion blur (Android), 2026-12-03

Branch `library-motion` (from `everything`). Owner item 2 (tactile, springy Library tabs) and item 3
(motion blur, more animation). Every number below is in code; the pure ones are in
`presentation/components/redesign/PillMotion.kt` and `presentation/components/motion/MotionBlurMath.kt`
(tests: `PillMotionTest`, `MotionBlurMathTest`). iOS: copy these values exactly.

## The pill (`redesign/SegmentedPillTabs.kt`)

Used by the Library tabs (`LibraryTabPill` in `LibraryRedesign.kt`, replaces the chip row) and the Search
results filter (`SearchFilterGroup` in `SearchScreen.kt`, replaces the connected group).

Layout
- Track: 48 dp tall, fully round, surfaceContainerHigh. Tabs side by side starting 4 dp in from each end.
- Tab slot = label width (measured at the selected cut) + 16 dp each side (Search: 10 dp each side).
  All slots fit at an equal share -> equal widths. Otherwise, if they fit -> natural width + an equal
  share of the leftover. Otherwise natural widths and the track scrolls sideways; whenever the pill's tab
  changes the row scrolls so that tab sits at least 24 dp inside the edge (RTL-correct).
- Pill: primary, 40 dp (48 - 2 x 4), fully round (radius = half its current height), drawn under the
  labels. Same width as the slot it is on, interpolated linearly between slots.
- Library: the track takes the row (16 dp gutter), then 8 dp, then a 48 dp round Edit button
  (surfaceContainerHigh, 22 dp edit icon, onSurfaceVariant) that opens the existing reorder sheet.
  Compact navigation mode is unchanged (its own pill + dots).
- Labels: 14/20 sp Google Sans Flex. Rest = wght 500 / wdth 100, onSurfaceVariant. Under the pill =
  wght 720 / wdth 112, onPrimary. Blend by coverage = 1 - |pillPosition - tabIndex| (clamped 0..1):
  colour lerps every frame (draw only), weight+width in 5 cached Flex instances (re-measure only on a step).

Motion (positions are fractional tab indexes)
- The pill chases a target with a spring: stiffness 900, damping ratio 0.72 (~3.8 % overshoot, settled
  in ~0.2 s). Target = the pager's position (currentPage + offsetFraction) on Library, the finger while
  dragging on Search, else the selected tab. Pager and pill share one state: swiping pages moves the pill
  live; dragging the pill scrolls the pager under the finger (page content follows).
- Tap a tab / release a drag: the pager travels with spring stiffness 420, damping 0.78 (Library);
  Search changes the filter once, on release (no re-filtering mid-drag).
- Stretch from speed (speed = pill velocity in tabs/s x current slot width, in dp/s):
  x = min(speed / 2400, 1); stretch = (1 - (1 - x)^2) x 0.32. Width x (1 + stretch + 0.6 squash),
  height x (1 - 0.22 stretch - squash) (clamped 0.75..1.1). The pill leans forward: its centre moves
  30 % of the extra width in the direction of travel.
- Landing squash: when the pill first crosses (or reaches within 0.006 of) the tab it is landing on,
  kick a second spring (stiffness 700, damping 0.42, rest 0) with velocity min(speed x 0.0028, 4.2) /s;
  squash clamped to +-0.12.
- Drag: touch down within 8 dp of the pill grabs it (keeping the grab offset), else the touch is a tap /
  row scroll. Finger x -> fractional index piecewise linear between slot centres, clamped to the ends.
- Release: velocity (tabs/s) = finger px/s / average slot width (sign flipped in RTL). Faster than
  2.5 tabs/s = next tab that way, counted from where it is (2.0 or 2.9 forward -> 3; 2.0 back -> 1);
  else the nearest tab.
- Press: the pill scales to 0.94 (spring damping 0.6, stiffness 1400), release back with damping 0.45,
  stiffness 600. A pressed non-selected label scales to 0.94 (damping 0.5, stiffness 700).
- Motion blur on the pill: sideways, 0 below 1100 dp/s, buckets 1..3 up to 3600 dp/s (2/4/6 dp).
- Settled when |position - target| < 0.0015 and |velocity| < 0.02 tabs/s; the frame loop then sleeps.

Haptics (Compose `HapticFeedbackType`)
- SegmentTick on pressing the pill or a tab (not the selected one by its label).
- SegmentFrequentTick each time the nearest tab changes while engaged (a pill drag, or a tap's travel
  until it settles). Swiping the pages directly gives no ticks.
- Confirm at the landing moment (same moment as the squash).
- Long press on the pill does nothing new (reorder stays in the Edit flow).

Accessibility / reduce motion
- Each tab is `selectable(role = Tab)` with its label as text, inside a `selectableGroup`; TalkBack taps
  move the pager / filter without any drag.
- Remove animations (animator scale 0): no stretch, squash, press shrink or blur; the pill jumps to its
  target and fades in over 150 ms.

## Motion blur (`motion/MotionBlur.kt`)

Directional RenderEffect blur (`BlurEffect(r, 0)` sideways / `(0, r)` vertical), Android 13+ (API 33) only;
skipped on API 30-32 and with Remove animations. A sampler reads the position each frame only while it moves,
smooths velocity (EMA weight 0.45), maps it to a bucket and sets the layer effect only when the bucket changes
(effects prebuilt per bucket). Two frames without movement (< 0.5 px) -> 0 and the sampler sleeps.
Radius = bucket x 2 dp.

| Where | Axis | No blur below | Top bucket from | Max |
|---|---|---|---|---|
| Library pager (pages flung or dragged) | x | 900 dp/s | 5000 dp/s | 8 dp |
| Full player cover swipe (and its spring back) | x | 900 | 5000 | 8 dp |
| Mini player cover lean during swipe-to-skip | x | 900 | 5000 | 8 dp |
| Player sheet flung open / closed | y | 1800 | 7000 | 6 dp |
| The pill | x | 1100 | 3600 | 6 dp |

Never on vertical list scrolling. Search has no pager, so only its pill blurs.

Mini player cover lean (new): during the mini player's swipe-to-skip the cover moves with the finger,
lean = 28 dp x tanh(0.35 dx / 28 dp); on release/commit it springs back (damping 0.6, stiffness 500), so the
next song's cover arrives from the swipe side.

## More animation

- Library rows entering (`motion/FirstAppearanceStagger.kt`): the first 12 rows of Songs, Albums (list and
  grid) and Artists rise 20 dp and fade in, 32 ms apart, 280 ms each, cubic ease-out; once per tab (saved
  across page disposal and navigation), only when its page is on screen (a pre-composed neighbour starts as
  it slides in). Playlists (drag-reorder list), Liked and Folders are left alone.
- Springy press on header square buttons (`RedesignHeaderButton`, so Library, Search, Taizo headers) and the
  Edit button: scale 0.88, spring damping 0.45, stiffness 800.
- Not done: shared-element cover growth from the album grid. The NavHost has no SharedTransitionLayout, and
  adding one plus AnimatedVisibilityScope plumbing through the grid and AlbumDetail is not cheap; skipped.

## Measuring

`PerformanceMetrics`: timing `motion_long_frame` (one sample per frame of the pill loop or a blur sampler that
took > 1.5 refresh periods; count = dropped frames, max = worst) and counter `motion_frames` (frames run).
The timing shows up in the exported performance report. Risk to 120 Hz: the sheet blur renders the whole
player card offscreen while flung fast (only above 1800 dp/s, a few frames); the pager blur does the same
for the visible pages. Both drop to no effect at rest. Not measured on a phone here.

## Search note

The pill is used for Search too (same system). Dragging only commits on release, so results never flicker
mid-drag; five filters fit a 390 dp phone with 10 dp label padding, else the row scrolls.
