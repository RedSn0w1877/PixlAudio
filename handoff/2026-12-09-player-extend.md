# Player cover, extended: sharp square on top, the picture continues blurred below (Android), 2026-12-09

Branch `player-extend` (from `main`). Owner, with two reference screenshots of a phone player (a sea
cover and a white-suit cover): "when I say remove the gradient at the bottom I meant like the overly
colorful blur, not completely remove the blur ... it should look like this where it continues at the
bottom and it looks like it's extending the image sorta but blurred, and make the album smaller."

Replaces the 2026-12-04 full-bleed layout (`handoff/2026-12-04-player-fullbleed.md` §1), where the
cover was aspect-filled to the player's height (a square cover drawn 2400×2400 on a 1080×2400 phone,
which is what read as "too big"). Everything else in that handoff (ISRC, diagnostics, R8) stands.

## Layout (portrait full player; landscape unchanged)

Files: `presentation/components/player/PlayerFullBleed.kt` (pure numbers, `PlayerFullBleedTest`),
`PlayerCoverContinuation.kt` (the bake and the draw), `PlayerFullBleedCover.kt` (the composables),
`FullPlayerContent.kt › FullPlayerHeroPortraitContent` (unchanged placement of the song block).

1. **Sharp cover**: full width, natural square, at y = 0 (under the status bar and the header
   buttons). 1080×1080 on a 1080-wide phone. Coil, `ContentScale.Crop`, same request size as before.
2. **Continuation**: two blurred copies of the same cover, each stretched over the W×W square so they
   line up with it texel for texel, **mirrored vertically** past its bottom edge (so the picture's
   bottom carries on downward as its own soft reflection), drawn over the whole player above the
   sharp cover, each through a vertical alpha mask (smoothstep, 5 stops):
   - **soft** copy, Gaussian σ = **1.8 %** of the width (≈ 19 px at 1080): clear at **0.62 W**,
     opaque at **0.94 W**;
   - **deep** copy, σ = **7.0 %** of the width (≈ 76 px): clear at **0.90 W**, opaque at **1.34 W**,
     opaque from there to the bottom edge.
   Fractions are of the top picture's height (W for the square). Real colours: **no saturation boost,
   no tint, no colour band** (the old hero's `saturate(1.2)` is not used here).
3. **Scrims** (neutral black, fixed, one cached gradient each, unchanged shapes, milder alphas):
   top = from the top edge to 48 dp below the top bar, alpha `top` → 0; bottom = clear 140 dp above
   the title row, `title` at the title row (smoothstep), linear to `end` at the bottom edge.
   - Dark theme `top 0.30 / title 0.36 / end 0.56` (was 0.40 / 0.56 / 0.80);
   - Light theme `0.26 / 0.32 / 0.50` (was 0.32 / 0.50 / 0.74).
4. **Text and controls**: unchanged (album tone-90 text, album-coloured controls), lyrics / queue /
   other buttons as on main.
5. **Gestures**: unchanged (`PlayerFullBleed.gestureBand`: between the top bar and the title row, full
   width; swipe to skip with the rubber band, fade and motion blur; tap, double tap, long press,
   TalkBack actions). The whole picture (square + continuation) moves with the swipe.

## Animated covers

- The video plays **full width at its natural aspect at the top** (tall 3:4 = W × 4W/3 = 1080×1440;
  square = W×W), no crop. TextureView in an `aspectRatio(shape.aspect)` box.
- It has its **own continuation** over the whole player, with the video ramps (fractions of the
  video's height H): soft **0.84 H → 0.98 H**, deep **0.95 H → 1.30 H**. Only the last ~sixth of the
  video melts, because the blurred copy is still while the video moves.
- The blurred copies come from **one frame of the video**: 600 ms after the first frame,
  `TextureView.getBitmap(128, 128)` once per song (squashed to a square, stretched back over W×H
  when drawn), blurred off the main thread and cached. Until that is ready the cover's copies are
  used (stretched to the video's area); the change cross-fades in 320 ms.
- The video layer (picture + its continuation) fades in over the still layer in 450 ms after the
  first frame, as before. Once it is fully opaque the still layer is skipped (alpha 0 layer: no
  hidden overdraw).
- Rendition target is now the drawn short side = the screen width (1080 px on a 1080-wide phone)
  instead of 1800. `HlsVariantPicker` now allows the 2 % same-size tolerance on "sharp enough" too,
  and takes the cheapest of the smallest sharp-enough sizes, so the 1078×1438 @ 4 Mbps rendition still
  wins over the 1080×1440 @ 14 Mbps one (test added).

## Performance

- Blur computed **once per cover** (and once per video), on `Dispatchers.Default`: the cover decoded
  centre-cropped at **128×128**, two box-blur approximations of a Gaussian (`SpriteBlur.bakeSprite`,
  mirrored edges, opaque), kept in an LRU of 8. The next and previous songs' copies are baked with
  the neighbour prefetch, so a skip has them ready.
- No RenderEffect (it would re-run on every frame the player redraws). A frame draws the sharp cover,
  two bitmap-shader rects (four during the 320 ms cross-fade on a skip) and the two scrim rects.
  Shaders are built in `drawWithCache` once per size and blur; nothing allocates per frame.
- Reduce motion: unchanged (the video does not play; the still layer is what shows).

## Renders

`PlayerExtendRenderShotsTest` (Robolectric native graphics + Roborazzi) renders the real composables
and the real bake on a 411×914 dp xxhdpi stage with a stand-in song block, three painted covers that
look like real ones (sea at sunset with a fin, figure in a white suit on black with a neon streak, a
graphic sun over bands), a light-theme variant, and a tall 3:4 "video" frame. PNGs:
`app/build/outputs/roborazzi/player-extend/*.png` (CI uploads them with the other render shots).

## iOS port checklist

Same numbers: full-width square at the top (no aspect-fill), soft σ 1.8 % W and deep σ 7.0 % W copies
aligned to the square and mirrored below it, ramps 0.62→0.94 / 0.90→1.34 (video: 0.84→0.98 / 0.95→1.30
of its height), smoothstep masks, no saturation, scrims `0.30/0.36/0.56` dark and `0.26/0.32/0.50`
light, video full width at its natural aspect with a continuation baked from one frame, rendition
target = screen width with the 2 % tolerance. Bake once (e.g. vImage / CIGaussianBlur on a 128 px
copy, cached), draw as two layers with gradient masks; don't run a live blur per frame. Swap the
Material bits for Liquid Glass as usual; layout and numbers identical.
