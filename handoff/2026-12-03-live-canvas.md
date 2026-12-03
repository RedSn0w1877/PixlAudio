# Live canvas (animated covers) + player cover card (Android), 2026-12-03

Branch `live-canvas` (cut from `everything`). Owner's words: "properly implement a live canvas pipeline, and
remove the colorful blur near the bottom, and bring the song cover down halfway". Written so iOS can copy it
exactly (iOS plays the HLS with AVPlayer; everything else is the same rules and numbers).

User-visible name: **"Animated covers"**. Never name where the videos come from in UI text.

## 1. Pipeline (`app/src/main/java/com/theveloper/pixelplay/data/canvas/`)

Pure Kotlin except the adapters, so it is unit-tested end to end against recorded replies.

| Piece | File | What it does |
|---|---|---|
| Models | `CanvasModels.kt` | `AnimatedCover(sourceId, videoUrl = HLS master, shape TALL 3:4 / SQUARE 1:1, previewFrameUrl, backgroundHex)`, `CanvasLookup` = Found / NotFound(NO_MATCH, NO_MOTION_ART) / Failed, `CanvasSource` interface, `CanvasHttp` seam |
| Source A | `CatalogCanvasSource.kt` | one request per ISRC (below), picks the album and the video |
| Token | `CatalogTokenProvider.kt` | configured developer token if any, else the public web player's anonymous token |
| Chain + cache | `CanvasResolver.kt` | cache first, then each source in order; TTLs in `CanvasCachePolicy` |
| Rendition | `HlsVariantPicker.kt` | parses the master playlist, picks one variant |
| Rules | `CanvasGate.kt` | the setting (`AnimatedCoversMode`) + network / battery / reduce-motion gating |
| Video cache | `CanvasVideoCache.kt` | Media3 `SimpleCache`, 150 MB LRU, `cacheDir/animated_covers`; prefetch with `HlsDownloader` |
| Android glue | `CanvasAndroidAdapters.kt`, `CanvasModule.kt` | OkHttp, Room store, token prefs, Hilt |

To add a source (e.g. a server worker with a kill switch, or a different catalog): implement `CanvasSource`
and append it to the list in `CanvasModule.provideResolver`. The first source that finds a cover wins.

### The request (verified live 2026-12-03, fixtures in `app/src/test/resources/canvas/`)

```
GET https://amp-api.music.apple.com/v1/catalog/us/songs?filter[isrc]=<ISRC>&include=albums&extend[albums]=editorialVideo
Authorization: Bearer <token>
Origin: https://music.apple.com          (required with the web token: 401 without it)
```

- One call does it: `extend[albums]=editorialVideo` on the included albums. No second album request.
- `data[]` = every catalog song with that ISRC: the artist's album, singles, label compilations ("Various
  Artists"). Unknown ISRC = `{"data":[], ...}` with HTTP 200 (fixture `songs_isrc_miss.json`).
- Motion art is at `data[].relationships.albums.data[].attributes.editorialVideo`, only on albums that have it.
  Keys seen live: `motionDetailTall`, `motionTallVideo3x4` (same tall video), `motionDetailSquare`,
  `motionSquareVideo1x1` (same square video). Each is `{ video: "<https://mvod.itunes.apple.com/…/P…_default.m3u8>",
  previewFrame: { url: ".../{w}x{h}bb.jpg", width, height, bgColor, textColor1..4, … } }`.
- Album choice: non-compilation albums first (`attributes.isCompilation`), then response order. Within the album:
  tall (`motionDetailTall`, `motionTallVideo3x4`), else square (`motionDetailSquare`, `motionSquareVideo1x1`), else
  any other key with a `video` string (artist keys skipped). Video URLs must be `https://` on `*.apple.com` /
  `*.mzstatic.com`, else ignored.
- Storefront is always `us`: no locale or country is sent. No cookies, no user data, no account.
- Status handling: 200 parse; 401/403 = token refused (drop it, get a fresh one, retry once); 404 = no match;
  anything else = Failed (not cached).

### Token

1. If `APPLE_MUSIC_DEVELOPER_TOKEN` is set (env var or `local.properties`, becomes `BuildConfig`), it is used
   first against the official host `https://api.music.apple.com` (no Origin). If that host answers with no motion
   art, the same ISRC is asked once more on the web host (the official API is documented to leave
   `editorialVideo` out). A 401/403 retires the configured token for the process.
2. Otherwise the web token, scraped the way open-source tools do: GET `https://music.apple.com/us/browse`
   (redirects to `/us/new`), regex `/assets/index[^"'\s<>]*?\.js` for the bundle (`/assets/index~BNq2E3hH4J.js` on
   2026-12-03), GET it, regex JWTs `eyJ…\.eyJ…\.…`, decode payloads, keep `iss == "AMPWebPlay"` with
   `exp - 300 s > now` (the newest if several). The bundle holds three JWTs; only one is AMPWebPlay. On the live
   check it was `kid: WebPlayKid`, `iat 1796164378`, `exp 1802212378` (about 70 days).
3. Cached in memory and in prefs `animated_covers` (`catalog_web_token`, `catalog_web_token_exp`), refreshed
   300 s before `exp`, dropped at once on 401/403.

### Cache

- Answers: Room table `animated_cover_cache` (DB version 6 → 7, `MIGRATION_6_7`, schema `app/schemas/.../7.json`,
  device test `AnimatedCoverMigrationTest`; the CREATE statement is the constant
  `PixelPlayDatabase.ANIMATED_COVER_CREATE_SQL`, held against 7.json by the JVM test `AnimatedCoverSchemaTest`, which
  also checks no other table changed between 6 and 7). One row per ISRC: found / miss, video URL, shape, preview frame,
  background, `resolved_at`, `expires_at`, `cached_variant_url`.
- TTL: hits **30 days**, misses **7 days**. Failures are never stored; the ISRC rests **2 minutes** in memory.
  A row stamped more than a day in the future (clock moved back) counts as stale. Expired rows are pruned once per
  process. Concurrent lookups of one ISRC share one request.
- Video: `SimpleCache` 150 MB LRU for the HLS segments. `cached_variant_url` is set when the prefetch finished or
  the video looped once (all segments went through the cache); with it set, the cover plays with no network at all.
  (If LRU later evicted those segments, playback re-reads them through the cache from the network.)

### Rendition

`HlsVariantPicker`: among H.264 (`avc1`) variants, the cheapest whose shorter side is at least the card's width in
pixels (screen short side minus 2 × 24 dp); if none is that large, the largest. HEVC only if a playlist has no
H.264. The player gets that single variant playlist, not the master (fast start, no ABR switching, and it is the
same variant the prefetch cached). On the recorded tall master (28 variants, 12 H.264): a 1000 px card gets
1078×1438 at 4.0 Mbps, a 600 px card 664×886.

### Setting: Settings › Appearance › Now playing › "Animated covers"

`Always` / `Wi-Fi only` (default) / `Off`, pref `animated_covers_mode` (`always`, `wifi_only`, `off`).

| | Off | Wi-Fi only | Always |
|---|---|---|---|
| Look up the playing song | no | unmetered only | any network |
| Play a video not on disk | no | unmetered only | any network, not with Data Saver on a metered one |
| Play a video already on disk | no | yes, anywhere | yes, anywhere |
| Prefetch next song's lookup | no | unmetered only | any network, not with Data Saver on metered |
| Prefetch next song's video | no | unmetered only | unmetered only |

Battery saver and the system "remove animations" setting stop playback (and video prefetch for battery saver).

### State and prefetch: `presentation/viewmodel/AnimatedCoverStateHolder.kt`

`@Singleton`, app-scoped, injected into `PlayerViewModel` as `animatedCover` (initialised next to the Endless
voice). On every song change: ISRC (`SongIsrcResolver`: Spotify `external_ids.isrc` or the file's ISRC tag) →
cached answer or a lookup (if the gate allows) → variant → `playable` for the UI. Then, while that song plays, the
next song in the queue is looked up and, on an unmetered network with battery saver off, its whole variant is
downloaded. A skip cancels it. A failing prefetch is logged only; it never changes the current song's status. Songs without an ISRC get no lookup (no title/artist search fallback yet).

## 2. Player (portrait)

- **The full-bleed hero and its colourful blurred band are gone.** The cover is a square card with 32 dp corners
  (`PlayerCoverCard.kt`), no blur anywhere. The blended (blurred) cover ambient background is no longer drawn in
  portrait; the other ambient styles (flowing gradient, low-poly, waveform) still draw when picked, landscape is
  unchanged. Title and controls sit on the plain player background (album `primaryContainer`).
- **Position, `PlayerCoverLayout.kt`:** the song block (title, progress, controls, pills) is measured first at the
  bottom, unchanged. The card goes in the free space between the top bar and the title: width = screen − 2 × 24 dp,
  shrunk if the space is shorter, at least 16 dp above and below, and placed by **`PlayerCoverLayout.VERTICAL_BIAS
  = 0.5`** (0 = right under the top bar, 0.5 = centred, 1 = right above the title). That one constant is the "how
  far down" knob.
- Gestures moved onto the card: swipe sideways to skip (the card follows, rubber-banded), tap = album, double tap =
  like (heart burst), long press = song options, same TalkBack actions.
- **Video:** a dedicated `ExoPlayer` (never the music player), volume 0, audio and text tracks disabled, no audio
  focus, `REPEAT_MODE_ONE`, small buffers (2.5/10 s), HLS through the segment cache, drawn on a `TextureView`
  centre-cropped into the square (a tall 3:4 video loses the top and bottom eighths) and clipped by the card.
  It is invisible until `onRenderedFirstFrame`, then fades in over 450 ms over the still cover; a new song snaps it
  back to the still. It plays only while the player is expanded, not covered by lyrics / the sync editor, the app is
  started (backgrounded or screen off = paused), the setting is not Off, and no battery saver / remove animations.
  When it stops playing it is released after 15 s; leaving the composition releases it at once. Any error: the
  video disappears and the still stays, silently (a 4xx from the video host also drops the cached answer).
- Per frame: nothing is allocated (shape is one shared instance; position, alpha and drag are read in layers).

## 3. Developer mode

Settings › Developer › Maintenance › **"Animated cover"** (under the stage 5 measure row): status (found / found,
playing / none / error / waiting for Wi-Fi / no ISRC / looking / off) · source id (`catalog`) · shape · rendition
(e.g. `1078x1438`, or `cached`) · cache hit or looked up now · video on disk · detail (e.g. "no motion art",
"song not in catalog", "HTTP 503").

## Tests (JVM)

`data/canvas/CatalogCanvasSourceTest` (found, no motion art, ISRC miss, token refresh after 401, expired stored
token, reused token, refused twice, server error, configured token fallbacks, host allow-list, square-only album),
`CatalogTokenProviderTest`, `CanvasResolverTest` (30 d / 7 d TTL, failure backoff, chain order, invalid ISRC,
forget, clock skew, prune), `CanvasGateTest`, `HlsVariantPickerTest`, `presentation/.../PlayerCoverLayoutTest`.
Fixtures: `songs_isrc_found.json` (the cure, USUG12601729, real reply), `songs_isrc_no_motion.json` (Housewife,
USRC12601916), `songs_isrc_miss.json`, `hls_tall_master.m3u8` (real), `web_player_page.html` (trimmed real tags),
`web_player_bundle.js` (stand-in: same shape, fake signatures).

## Live check, 2026-12-03 (run twice, same result)

The 20 songs of the US top-songs chart (Christmas-heavy that day): **13 of 20 had motion art, all 13 with tall and
square**. None: Jingle Bell Rock, Janice STFU, Rockin' Around the Christmas Tree, Been By Now, BbY WOW, Freestyle,
Housewife. Expect far lower coverage in a typical library (back catalogue, indie releases).

## Notes / not done

- Risk, already in `builds/animated-artwork-research.md` §7: using the web player's token is against Apple's media
  terms; the owner chose it. Kept: no Apple naming in UI, no developer account used by default, videos played from
  Apple's CDN only (cached on device, never re-hosted). A server-side kill switch is not built.
- No title/artist search fallback for songs without an ISRC.
- The card is always square (tall videos are centre-cropped); a 3:4 card would not fit the upper half.
- Lock-screen animated artwork (iOS 26 `MPMediaItemAnimatedArtwork`) is not part of this.
- Not run on a phone: Hoa tests the build.

## iOS port checklist

Same request, headers, token scrape, album/video choice, TTLs (30 d / 7 d / 2 min), setting and gating table,
variant rule (iOS can hand the single variant to `AVPlayer`, `AVPlayerLooper` for the loop, muted,
`preventsDisplaySleepDuringVideoPlayback = false`), card geometry (24 dp sides, 16 dp min gaps, bias 0.5, 32 pt
corners), 450 ms fade on first frame, pause rules, 15 s release, Developer row text. Swap the card's Material
surface for Liquid Glass per docs/design.md; never say "Apple" in iOS strings.
