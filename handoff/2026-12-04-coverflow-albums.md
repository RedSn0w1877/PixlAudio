# Cover Flow inside Albums + the iPod motion (Android), 2026-12-04

Branch `coverflow-albums` (from `main`). Owner, after installing the 2026-12-03 build: "the cover flow needs to be
integrated in the albums section and it doesn't look right: the covers are facing the side; when it comes it should
turn towards the middle, then move itself, hide itself, making a stack to the left".
Builds on handoff/2026-12-03-cover-flow.md: everything there still holds unless this note says otherwise.

## Where it lives now

- A view mode of **Library > Albums**: the tools row's connected group is now `List | Grid | Cover Flow`
  (44 x 40 each, `Icons.Rounded.ViewCarousel`, label "Cover Flow"). Remembered per user in DataStore
  (`is_albums_cover_flow`; it wins over `is_albums_list_view`, which is kept for when Cover Flow is off; choosing
  List or Grid turns it off). `PlayerUiState.isAlbumsCoverFlow`, `PlayerViewModel.setAlbumsCoverFlow()`.
- Drawn inline in the Albums pager page (`CoverFlowAlbumsPage`), under the Library header, the springy tab pill and
  the tools row. While it is on, the tools row has no sort button (Cover Flow is always A to Z, its scrubber's
  letters). The page reserves the nav bar + mini player (when a song is loaded) + 12 dp at the bottom.
- Albums only: no Albums / Playlists / Artists chips any more, no header button (removed from the Library header).
- Full screen (`Screen.CoverFlow`, `CoverFlowScreen`) only by turning a phone to landscape while on the Albums tab
  (any of its three views); turning back closes it. Same rules as before (phones only, only on the turn, not under
  the open player). The full screen top row is Back, "Cover Flow", play/pause (no chips).
- The album in the middle is remembered process-wide (`CoverFlowMemory`), so inline and full screen pick up where
  the other left off; the first open starts at the playing album, else the first.
- The carousel area clips to its bounds (the pager's neighbour pages never show the stacks). A drag on the carousel
  moves the covers, not the pager (the carousel consumes after touch slop); swipe on the title / scrubber rows or
  the tab pill to change tabs.

## Layout (dp)

Inline: carousel (weight 1, clipped); cover S = min(0.50 x area width, 0.60 x area height), its centre at 46 % of
the area's height. Title: Google Sans Flex 22/28, -0.2 sp, wght 700, one line, fit from wdth 125 down to 60.
Subtitle 14/20 onSurfaceVariant. Note 13/18 medium primary (18 dp min line). 4. One row, 16 dp gutter: scrubber
(weight 1), 12, Shuffle pill. Then the bottom reserve.
Full screen (landscape): status bar + 8; 48 dp top row; carousel with S = min(0.30 W, 0.66 H); the same title block
and bottom row; navigation bar + 8.
Shuffle pill (both): 48 dp tall, 24 dp corners, 18 dp side padding, primary; 22 dp icon, 8, "Shuffle" 16/22
semibold onPrimary; springy press as before.

## The 3D (d = index - position; d > 0 right of centre), all in CoverFlowMath

- turn(a) = smoothstep on a = min(|d|, 1): 3a^2 - 2a^3. A cover turns only within the last slot before the middle,
  easing in and out of both ends; every stack cover beyond one slot holds the full angle and depth.
- Angle: 66 deg x turn, the face pointing at the middle. **Sign** (checked on rendered pixels, CoverFlowFacingTest):
  Compose / RenderNode rotationY > 0 pushes the layer's RIGHT edge away. So a right-hand cover gets
  rotationY = -66 x turn (its inner left edge recedes, its outer right edge is nearer and taller) and a left-hand
  cover +66 x turn. The 2026-12-03 build had this backwards (the covers faced outwards: the owner's "facing the
  side"). iOS rotation3DEffect: match the look (inner edges recede, outer edges nearer), not the number.
- x (x S): |d| <= 1: 0.80 x |d| (linear: an even glide across the wide centre gap); beyond: 0.80 + 0.22 (|d| - 1).
  So the centre gap is 0.80 S and the stacks are 0.22 S apart (each stack cover partly hidden behind the one in
  front of it).
- Scale: 1 - 0.16 x turn (0.84 for every stack cover: one depth, like the iPod; no further shrink per cover).
- Z-order: -|d| (continuous): the centre on top, in each stack the covers nearer the centre in front; a cover
  passing the middle swaps over at the halfway point.
- Alpha: 1 up to |d| 4.5, linear to 0 at 5.5. Window: centre +- 5 (11 covers composed).
- Camera distance: 2.6 x S (Compose cameraDistance = 2.6 x S px / 72; RenderNode works in 72-per-inch units), so
  the perspective is the same at every density and cover size. iOS: perspective = 1 / (2.6 S).
- Pivot: the cover's centre (unchanged). Reflections unchanged (0.30 S, 0.02 S gap, 32 % to 0, offscreen layer).
- Reduce motion unchanged (flat, 0.92 S per cover, neighbours 0.80).

## Renders

`CoverFlowRenderShotsTest` draws the screen's own transform (`coverFlowTransform`) on the JVM (Robolectric native
graphics + Roborazzi) with numbered covers and a white bar on each cover's left edge, moving from cover 7 to cover 8
at offsets 0, 0.25, 0.5, 0.75, 1.0, inline portrait (411 x 320 dp) and full-screen landscape (891 x 300 dp):
`app/build/outputs/roborazzi/coverflow/{portrait,landscape}-{0.00,0.25,0.50,0.75,1.00}.png`.
`CoverFlowFacingTest` measures a stack cover's two edges and fails if the inner one is not the shorter.

## Not done / notes

- No sort on Cover Flow (always A to Z by `CoverFlowMath.sortKey`). The sort sheet's Grid / List toggle does not
  offer Cover Flow (the tools row does).
- The Library header's Shuffle still shuffles a random album straight away; the carousel's own Shuffle spins.
- Not checked on a phone here; the renders are the evidence.
