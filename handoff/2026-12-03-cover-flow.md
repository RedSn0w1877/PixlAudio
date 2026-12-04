# Cover Flow (Android), 2026-12-03

Branch `cover-flow` (from `everything`). Owner item 5: "implement iPod style carousel / shuffling screen".
Every number is in code: the pure ones in `presentation/screens/coverflow/CoverFlowMath.kt` (geometry, feel,
spin, scrubber, sorting) and `CoverFlowPick.kt` (where the shuffle lands), tested by `CoverFlowMathTest` and
`CoverFlowPickTest`. iOS: copy these values exactly (swap Material pieces for Liquid Glass per docs/design.md).

## Files

- `screens/coverflow/CoverFlowMath.kt` pure: cover transform from offset, fling snap + decay, spin trajectory,
  scrubber index, sort key and scrub letter.
- `screens/coverflow/CoverFlowPick.kt` pure: the brain's two-lane landing pick and its weighted-random fallback.
- `screens/coverflow/CoverFlowController.kt` the one float of state (position, in covers) and every motion.
- `screens/coverflow/CoverFlowScreen.kt` the UI.
- `viewmodel/CoverFlowViewModel.kt` items (albums / playlists / artists), the back's track list, brain stats.
- Route `Screen.CoverFlow` = `cover_flow?rotated={rotated}`; no nav bar, no mini player (like Endless intro).
- Library header: a 48 dp neutral square button (surfaceContainerHigh, `Icons.Rounded.ViewCarousel`, "Open
  Cover Flow") just before Settings, on every tab except Playlists (there Import takes the room).
- Library: turning a phone (smallestScreenWidthDp < 600) to landscape on Library opens it (`rotated=true`), only on
  the turn itself (not when Library is already landscape), and not while the player sheet is open. Opened that
  way, turning back to portrait closes it. Back closes it (or flips a flipped cover back first).

## Layout (dp; 390 x 844 phone)

Portrait: status bar + 8; 48 dp row, 16 dp gutter: Back (48 dp circle, surfaceContainerHigh, 24 dp arrow), 12,
"Cover Flow" 28/34 bold (-0.3 sp), and on the right a 48 dp play/pause circle while a song is loaded. 12; chips
Albums / Playlists / Artists (`RedesignFilterChip`, 36 dp, 8 apart). The carousel fills the rest. Under it:
title in Google Sans Flex 26/32 sp, -0.3 sp, wght 700, flat (ROND 0), fit on ONE line from wdth 125 (short) down
to 60 (`FlexFitPolicy(min 60, max 125, multi 100, maxLines 1)`), centred; subtitle 16/22 onSurfaceVariant (album:
album artist or artist; artist and playlist: "N songs"); the brain's note 13/18 medium primary (18 dp min line).
8; scrubber (44 dp touch, 16 dp gutter); 12; Shuffle; navigation bar + 16.
Landscape: one 48 dp top row (Back, 12, title, 16, chips, play/pause), the carousel, title 22/28 (-0.2 sp), 4,
then one row: scrubber (weight 1), 16, compact Shuffle; navigation bar + 8. Display cutout padded sideways.

Cover size S: portrait min(0.66 x area width, 0.62 x area height); landscape min(0.30 W, 0.66 H). The centre
cover's middle sits at 46 % of the carousel area's height. Corners 0.07 S (`RoundedCornerShape`). Missing art:
surfaceContainerHigh with a 0.32 S icon (album / queue music / person) in onSurfaceVariant.

## The 3D (d = index - position; d > 0 is right of centre)

- turn(t) = t (2 - t) on t = min(|d|, 1) (ease-out: a cover turns quickly as it leaves the middle).
- rotationY = 65 deg x turn x sign(d). Side covers FACE THE CENTRE: their inner edge recedes (Compose rotationY > 0
  brings the right edge forward; iOS rotation3DEffect: check the sign on device, the look must match).
- x offset (x S): |d| <= 1: 0.70 x turn; beyond: 0.70 + 0.24 (|d| - 1); signed.
- scale: 1 - 0.16 x turn - 0.015 x max(|d| - 1, 0), at least 0.6.
- alpha: 1 up to |d| 3.5, linear to 0 at 4.5. Draw order: centre on top, then outwards (z = -|index - centre|).
- Camera distance 14 x density. Pivot: the cover's centre.
- Composed: centre +- 4 (9 covers); keyed by item; recomposed only when the centre index changes; every per-frame
  value is read in graphicsLayer / placement lambdas.
- Reflection: the cover mirrored under itself, 0.02 S gap, 0.30 S tall, gradient mask from 32 % alpha to 0
  (DstIn in an offscreen layer, recorded once per cover and when its art arrives). Off with Remove animations and
  on low-RAM phones (`ActivityManager.isLowRamDevice`).
- Art: Coil request at S px square (memory cache keyed by that size), crossfade off; one painter per cover shared
  by the cover, its reflection and its back.

## Feel

- Drag: S x 0.50 of finger travel = one cover. Past the ends the carousel follows at 35 %, at most 0.45 covers.
- Release: velocity (covers/s) = -finger px/s / (0.50 S). Below 1.2 covers/s: nearest cover. Else target =
  round(position + v x 0.32 s), but at least one cover the way it was thrown (counted from where it is), clamped.
- Glide: exponential decay retimed to land exactly on the target: tau' = (target - position) / v (max 1.2 s),
  p(t) = p0 + v tau' (1 - e^(-t/tau')). At 0.30 covers from the target it hands over (with its velocity) to the
  settle spring: damping 0.62, stiffness 420 (a small bounce). Target behind the motion or closer than 0.30: spring
  only.
- A touch during any motion catches it (stops it); lifting without a drag settles on the nearest cover.
- Tap a side cover: spring to it (0.62 / 420). Tap the centre cover (inside its square): flip.
- Haptics: `SegmentFrequentTick` each time the centre cover changes (at most one per 28 ms, a spin passes
  several per frame); `ContextClick` on flip open / close; `SegmentTick` on Shuffle press; `Confirm` when the shuffle
  lands (the first moment the landing spring reaches the target).
- Motion blur (existing `rememberMotionBlur`, sideways, on the whole carousel): speed = position velocity x 0.70 S;
  none below 2600 dp/s, top bucket from 8000 dp/s, at most bucket 3 (6 dp). In practice: shuffle spins and hard
  flings only. Never with Remove animations, never below Android 13.

## Flip (tap the centre cover)

- 0 -> 180 deg on a spring: damping 0.78, stiffness 260 (back: the same spring to 0). Two halves: the front turns
  0 -> 90, the back then comes round from -90 to 0 (so the back is never mirrored and its touch targets are plain).
- The card grows while it turns to min(1.22, (area W - 32) / S, (area H - 16) / S), linear in the angle.
- Neighbours and the title block fade to 18 % alpha (linear in the angle). The reflection hides on the flipped card.
- Back (laid out at S, then scaled with the card): surfaceContainerHigh, the cover's corners, 10 dp padding.
  Header row (tap = flip back, 4 dp padding, 14 dp corners): 36 dp art (10 dp corners), 8, title 14/20 medium,
  "N songs" 12/16, a 20 dp close icon. 6. Play (primary) | Shuffle (secondaryContainer): 36 dp pills, 6 apart,
  equal width, 18 dp icon + 4 + 14/20 label. 4. Tracks: rows min 36 dp, 10 dp corners, 6 dp side padding: number
  in a 24 dp column 13/18, title 14/20 medium, 6, duration 12/16. The playing song's number and title in primary.
  Tap a track: plays the list from it. Tap outside the card or Back: flip back. Drags are off while flipped.
- Remove animations: no 3D; the card cross-fades over 220 ms (alpha |1 - angle/90|), same swap at 90.

## Scrubber

4 dp track: active (left of the thumb) primary, inactive surfaceContainerHighest, each stopping 6 dp short of the
thumb; thumb 4 x 20 dp primary (4 x 28 while scrubbing), round. Touch anywhere: index = round(x / width x (n - 1)),
the carousel chases it with a spring (damping 1, stiffness 1400) that keeps its velocity from call to call (so a
fast scrub also blurs and ticks). While scrubbing a 56 dp primary circle sits 12 dp above the thumb's top showing
the centre cover's letter (26/30 bold onPrimary). Letter = first letter of the sort key, upper case; "#" for digits
and symbols. Sort key = trimmed, lower case, a leading "The " / "A " / "An " dropped; every list is sorted by it
(albums by title, artists by name, playlists by name). TalkBack: an adjustable (progress range 0..n-1, set
progress = settle there).

## Shuffle

- Button: portrait 64 dp pill (32 dp corners), min 200 dp wide, 28 dp side padding, primary; 26 dp shuffle icon,
  10, "Shuffle" 18/24 semibold onPrimary; springy press (0.88, damping 0.45, stiffness 800). Landscape: 48 dp, 24 dp
  corners, 18 dp padding, 22 dp icon.
- Where: the brain (below), never the cover already in the middle.
- Spin: if the target is under 14 covers away, a wind-up first: ease-in-out (FastOutSlowIn) to a point 14 covers
  on the far side of the target (the side the carousel is on if it has room, else the other, else the far end of a
  short list), 240 ms + 8 ms per cover, at most 420 ms. Then the run: quartic ease-out p = from + D (1 - (1-u)^4),
  length 0.70 + 0.12 ln(1 + |D|) s clamped 0.80..1.60 s. At 0.50 covers before the target it hands over (with its
  velocity, 4 D (1-u)^3 / T) to the landing spring: damping 0.38, stiffness 260: the bounce. Confirm haptic and
  the note at first contact; then the item's songs play shuffled (queue named after it).
- Remove animations: a 320 ms FastOutSlowIn slide straight there, no wind-up, no bounce, no blur.
- A touch during the spin cancels it (nothing plays).

## Where the shuffle lands (the brain, `CoverFlowPick`)

Per item, from its tracks (`LibraryRids` -> brain rids; albums by albumId, artists by artistId, playlists by their
song ids): heard = sum of track decayed weights (`Affinity.weight`, TRACK); aff = weight-weighted mean track
affinity; last = newest track play; liked = liked tracks; artist aff = best `Affinity.aff` (ARTIST) of its tracks'
primary artists (negative when none was heard). Computed in the background when a list loads; the press waits up
to 1.2 s for it.
- No brain (legacy engine, or under 10 heard tracks, or nothing in the list heard): weighted random, weight =
  sqrt(song count), no note.
- Lanes: discovery with probability nu (the session's starting novelty share, `sessionNu`: the learned appetite,
  else 0.25), else familiar. Familiar = heard >= 1; discovery = the rest. An empty lane falls through.
- Familiar weight = aff^2 x (0.35 + 0.65 stale) x (1 + 0.10 min(liked, 5)), stale = 1 - e^(-days since last / 14).
  Note: stale >= 0.6 -> "One you love that hasn't come up in a while", else "One you keep coming back to".
- Discovery weight = (0.5 + artist aff, 0.5 if unheard) x (1 + 0.15 min(liked, 3)). Note: artist aff >= 0.6 ->
  "New to you, from an artist you play a lot", else "Something you haven't played yet".
- The note shows under the subtitle while that cover is in the middle.

## Accessibility

- Each composed cover is its own node (title + subtitle, traversal in index order), with a click action: the
  centre flips, a side cover moves there.
- The carousel has a horizontal scroll range and scrollBy: TalkBack's scroll forward / back moves exactly one
  cover; custom actions "Next cover" / "Previous cover"; state "3 of 120".
- Remove animations (animator scale 0): flat covers (no rotation, x = 0.92 S per cover, neighbours at 0.80), no
  reflections, no blur, tweens instead of springs (260 ms), flip = cross-fade, shuffle = slide.

## Performance

No recomposition per frame: position is one float read in graphicsLayer / placement / draw lambdas; the visible
window recomposes only when the centre index changes; the flip swap is derived (recomposes once at 90 deg).
The glide and the spin run their own frame loop (no allocation per frame) and feed `motion_long_frame` /
`motion_frames` in PerformanceMetrics. Blur effects are prebuilt per bucket. Not measured on a phone here.

## Not done / notes

- No shared-element transition from the Library grid into Cover Flow.
- Playlists tab of Library has no Cover Flow button (room); rotation still opens it there.
- The mini player is hidden in Cover Flow; a play/pause button sits in the top row instead.
- iOS: SF Pro has no Flex axes; use its width range for the wide-to-narrow fit.
