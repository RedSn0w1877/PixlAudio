# live-canvas + library-motion on `everything`, 2026-12-03

`everything` = main (library-motion already in) + live-canvas (animated covers, `PlayerCoverCard`). The merge kept
the cover card and dropped the full-bleed hero, which had carried library-motion's swipe blur. What changed after it:

- **Swipe motion blur moved onto the cover card** (`player/PlayerCoverCard.kt`). Same as the old hero row in
  `2026-12-03-library-motion.md`: sideways, 0 below 900 dp/s, top bucket from 5000 dp/s, 8 dp max, Android 13+ only,
  zero at rest, off with Remove animations (`rememberMotionBlur` defaults, fed the raw drag offset so the spring back
  blurs too). It is the card's own `graphicsLayer.renderEffect`, so the still and the animated cover blur together as
  one picture. The video is a `TextureView`, which Compose draws into the card layer's display list, so the
  RenderEffect covers it with no per-frame work on the video. (A `SurfaceView` would not take it; if the video ever
  moves to one, blur only the still and skip the blur while video shows.) The blur is clipped by the card's 32 dp
  rounded shape.
- **Dead hero leftovers removed:** the `heroBlur` / `heroBackground` parameters through `FullPlayerSongMetadataSection`
  → `PlayerSongInfo` (never passed since live-canvas) and the unreachable Flex hero-title branch; the title is
  `AutoScrollingTextOnDemand`, as it already was at runtime. `PlayerHeroMath` now holds only `dragOffset` (the card's
  rubber band); the hero layout, scrim, fade and blur constants and their tests went. `HeroBlur`,
  `rememberHeroBlurCrossfade`, `heroBlurBrush`, `HeroBlurMath` stay: the page heroes (artist, collapsing page hero)
  use them.
- Checked, unchanged by the merge: the sheet fling blur (`UnifiedPlayerSheetV2`), the mini player cover lean
  (`UnifiedPlayerSheetShared`), cover swipe-to-skip (now on the card), the Endless "Ask the host" more-menu row
  (`PlayerMenuListenRows`, `UnifiedPlayerOverlaysLayer`, `MainActivity`).
- Not run on a phone.
