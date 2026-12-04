# Full-bleed player cover + why animated covers never moved (Android), 2026-12-04

Branch `player-fullbleed` (from `main`). Owner, on the main release build on his Pixel: (a) "no album
cover movement"; (b) "remove the blur ... replace the full screen thing and the bottom part ... just
seamlessly continue the song cover instead of faking it with blurred colors". No rounded card.
Written so iOS can copy it exactly (iOS: `AVPlayerLayer` with `.resizeAspectFill`, same numbers).

## 1. Layout: the cover fills the portrait player

`presentation/components/player/PlayerFullBleed.kt` (pure, `PlayerFullBleedTest`),
`PlayerFullBleedCover.kt` (the composables), `FullPlayerContent.kt › FullPlayerHeroPortraitContent`.

- **The cover fills the whole full-player area edge to edge**, the top bar and status bar included:
  aspect-fill, centred (`PlayerFullBleed.aspectFill`). On a 1080×2400 player a 3:4 video is drawn
  1800×2400 (360 px cut off each side); a square still is drawn 2400×2400, centred (660 px off each
  side). Still = Coil `ContentScale.Crop`; video = TextureView measured to the same fill.
- **Gone:** the rounded `PlayerCoverCard`, `PlayerCoverLayout` (gutters, bias, 32 dp corners), the
  portrait ambient background (all styles; landscape keeps the picked one), every blurred copy and
  colour band. Landscape is unchanged.
- **Scrims, legibility only, neutral black** (two fixed siblings, one cached vertical gradient each,
  one rect per draw; they don't move with the swipe):
  - top: from the top edge to 48 dp below the top bar, alpha `top` → 0 (smoothstep, 7 stops);
  - bottom: starts 140 dp above the title row's top (clear), reaches alpha `title` at the title row
    (smoothstep), then linear to alpha `end` at the bottom edge.
  - Dark theme `top 0.40 / title 0.56 / end 0.80`; light theme `0.32 / 0.50 / 0.74`.
- **Text on the scrim:** the album's tone-90 colour in both themes (dark: `onPrimaryContainer`, light:
  `primaryContainer`, which is the same palette tone), for title, artist, progress and time labels.
  Controls keep their album colours (`primary`/`onPrimary`, expressive play/pause colours).
- **Song block** (title, progress, controls, pills) measured first at the bottom, unchanged.
- **Gestures** cover the picture between the top bar and the title row, full width
  (`PlayerFullBleed.gestureBand`): swipe sideways to skip (the cover follows, rubber-banded a third
  of the finger up to a quarter width, fades to 0.4 at the limit, motion blur from 900 dp/s), tap =
  album, double tap = like + heart burst, long press = song options, same TalkBack actions.
  Neighbour prefetch and reduce-motion behaviour unchanged.
- **Video** as before (dedicated muted ExoPlayer, `REPEAT_MODE_ONE`, 2.5/10 s buffers, invisible until
  the first frame, 450 ms fade over the still, plays only while expanded and uncovered and the app is
  started, released 15 s after it stops), now aspect-filled over the whole player.
  Rendition target = the drawn short side (`PlayerFullBleed.videoShortSidePx`, 1800 px for tall on a
  1080×2400 phone): no H.264 rendition is that large, so the largest H.264 one is used (1078×1438 at
  ~4.0 Mbps on the recorded master), the same file as before.

## 2. "No album cover movement": what was wrong

Checked in the brief's order:

1. **R8.** The canvas code parses JSON with `parseToJsonElement` (no serializers, no reflection),
   Media3 HLS is referenced directly, Room/Hilt are generated. See the R8 section below for the
   release build check.
2. **ISRC (the real cause).** Animated covers start from the song's ISRC, and a song without one
   never got a lookup at all. Many songs have none: tracks imported from an album page
   (`GET /albums/{id}/tracks` returns simplified tracks without `external_ids`), YouTube Music picks
   (`isrc = null`), local files without the tag. Worse, `SongIsrcResolver` read
   `getSongBySpotifyId(id)` = `LIMIT 1` over every playlist row of the track, so a row without an ISRC
   could hide its Liked Songs twin that has one. Fixed:
   - `SongIsrcResolver` reads `getIsrcs([id])` (any row with an ISRC). Lyrics and the brain benefit.
   - New fallback `CatalogIsrcSearch`: `GET /v1/catalog/us/search?term=<main artist> <title>&types=songs&limit=10`
     (same host / token / Origin as the lookup). **Strict match**: titles equal after normalising
     (lower case, accents off, punctuation off, `&` = and; featured credits and remaster / explicit /
     single version tags dropped; live, remix, instrumental, acoustic... stay, so they never match the
     studio take), the song's main artist is one of the candidate's credited artists (whole names),
     lengths within **3 s** when both known; closest length wins.
   - `CanvasIsrcFinder`: library first, else the search (only when the network rule allows a lookup);
     answers remembered per process (512, hits and misses); a hit is written to `spotify_songs.isrc`
     where empty (`SpotifyDao.setIsrcWhereMissing`, no schema change).
3. **Token on a device**: unchanged code path, verified live (below). Each failing step now has a
   reason (`CatalogTokenProvider.lastFailure`: `page HTTP 403`, `no script bundle in page`,
   `bundle HTTP 404`, `no web token in bundle`, or the exception class).
4. **Wi-Fi only default**: still the default. The reason is now shown and logged:
   `offline` / `Wi-Fi only, and this network is metered` / `Data Saver on a metered network`.
5. **Surface**: z-order was right (video above the still, alpha 0 until the first frame). A watchdog
   now reports "no first frame yet (buffering)" after 8 s, and player errors report Media3's error
   code name (+ HTTP status).
6. **URL choice**: unchanged (single H.264 variant playlist, not the master).

## 3. Developer mode › Maintenance › "Animated cover"

`status · stopped at <step> · <exact reason> · ISRC from library|search · source · shape · rendition ·
cache hit|looked up now · video on disk`. Steps: `1 ISRC`, `2 token`, `3 lookup`, `4 network rule`,
`5 rendition`, `6 device setting` (battery saver / remove animations), `7 video player`. Failures are
also written to the diagnostics log (tag `AnimatedCover`, step and reason only, never a title or ISRC).

## Tests

`PlayerFullBleedTest` (fill math, scrim stops, alphas, gesture band), `CatalogIsrcSearchTest`
(recorded reply `search_songs_blinding_lights.json`: studio vs live/remix/instrumental, artist and
length rules, tags, URL, token failure), `CanvasIsrcFinderTest`, `CatalogTokenProviderTest` (each
failure reason), `CanvasResolverTest` (the 2-minute rest keeps the reason). `CanvasLiveCheck` runs the
real classes against the live services, off unless `PIXL_LIVE_CANVAS=1`.

## Live check

`PIXL_LIVE_CANVAS=1 ./gradlew :app:testDebugUnitTest --tests "*CanvasLiveCheck"`, from this PC on
2026-12-04 (real `OkHttpCanvasHttp`, token scrape, resolver, picker; full-bleed target 1800 px):

| ISRC | how | result |
|---|---|---|
| USUG12601729 | fixture | tall, master 200, picked 1078×1438 @ 4.0 Mbps, first segment 206 |
| USRC12601916 | fixture | no motion art |
| USUG11904206 | Blinding Lights | tall, 1080×1440 @ 14.2 Mbps before the picker fix, first segment 206 |
| USUM72403305 | search "Espresso" → ISRC | no motion art |
| USUM72401994 | search "BIRDS OF A FEATHER" → ISRC | no motion art |
| USUG12205736 | search "Anti-Hero" → ISRC | tall, 1080×1440, first segment 206 |

The token scrape, search, lookup, playlists and segments all work with the shipped code. The run
showed one more problem: when nothing reaches the 1800 px target, "largest" picked a 1080×1440 at
14 Mbps over a 1078×1438 at 4 Mbps. `HlsVariantPicker` now treats short sides within 2 % as the same
size and takes the cheapest of those (test added).

## R8

`:app:minifyReleaseWithR8` passes. `build/outputs/mapping/release/usage.txt` lists no canvas class the
pipeline needs as removed: the only whole classes gone are ones R8 inlined or merged (`CanvasGate`,
`CanvasCachePolicy`, the Hilt module and factories, `WhenMappings`, interfaces with one
implementation); everything else lost only unused members (`copy`, `componentN`, `$stable`). The
pipeline has nothing R8 can break: JSON is read as a `JsonElement` tree (no serializers, no
reflection), Media3 HLS classes are referenced directly, Room and Hilt code is generated. So R8 was
not the cause, and no keep rule was added.

## iOS port checklist

Full-bleed cover (aspect-fill both still and video), the two scrims with the same alphas/stops,
tone-90 text, gesture band, no card, no ambient in portrait. ISRC: same row rule, same search URL and
strict match rules (normalisation, 3 s), per-process memory, store the hit. Developer row: same steps
and reasons. Never say "Apple" in iOS strings.
