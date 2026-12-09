# 2026-12-09 Android: songs fetch, start and download faster

Branch `fetch-speed` (worktree `PixlAudio-android-fetch-speed`), from `main` @ 621be64. Owner: "improve handling times
for songs, like how fast the song is able to get fetched and downloaded". Builds on the 2026-10-08 streaming batch
(`handoff/2026-10-08-android-streaming.md`: flush fix, next-2 prefetch, ExoPlayer preload, fan-out matching), which
was already in place, so this batch measured first and fixed what the numbers pointed at.

## How it was measured

`app/src/test/.../data/spotify/StreamFetchLiveCheck.kt`: a Robolectric test, off unless `PIXL_LIVE_FETCH=1`, that runs
the **real** `SpotifyStreamProxy` (its Ktor server, URL cache, Pro FLAC-first order), the real `TrackMatcher`,
`InnerTubeClient` (VISIONOS first), `SpotiFLACClient` and the app's own YouTube OkHttp client
(`YouTubeHttpClientFactory`), against the live services, from this PC (home connection), for ten famous songs. Only
the database, the settings and the Piped/NewPipe fallbacks are fakes. Anonymous: no cookie, no account; only public
song titles leave the machine (Deezer for the ISRC a Spotify row would carry, YouTube Music, Monochrome). A "tap" is
a GET on the proxy as ExoPlayer sends it; "64k" is when the first 64 KiB arrived (a few seconds of audio). Not
measured: ExoPlayer itself (decoder start), a phone radio. Run:

    PIXL_LIVE_FETCH=1 ./gradlew :app:testDebugUnitTest --tests "*StreamFetchLiveCheck"

Results land in `app/build/stream-fetch-live.txt`.

## Before and after (same harness, 10 songs, ms; median / p90)

| Step | Before (main) | After (this branch) |
|---|---|---|
| **Tap on an unmatched song, Pro (default): 64 KiB from the proxy** | **1908 / 3028** | **861 / 953** (first song of the run 2975: it trips the FLAC breaker) |
| Tap on a matched song, High (YouTube only): 64 KiB | 162 / 212 | 153 / 186 |
| visitorData, on the first tap of a process | 1137 (on the tap) | 1509 measured, now fetched at service start, off the tap |
| Match (fan-out searches) | 425 / 484 | 484 / 568 (network noise, code unchanged) |
| InnerTube player call, warm connection | 83 / 140 | 108 / 134 |
| InnerTube player call, cold connection (DNS + TLS) | 209 / 212 | 221 / 339; idle sockets now live 5 min, so the next song finds them warm |
| googlevideo time to first byte | 107 / 128 | 36 / 82 |
| FLAC lookup, found (9) / miss (1) | 557 / 781; miss 2311 | 808 / 1256; miss 3247 (Monochrome was slower in the second run) |
| FLAC audio request | 401 SESSION_REQUIRED every time | same (source side), now skipped after the first |
| **Whole-song YouTube download (~3 MB), 5 songs** | **1678 / 2363 (2.1 MB/s)** | **532 / 596 (5.6 MB/s)** |

Both runs from the same PC within two hours; single-step numbers move ±30 % between runs with the network, the tap and download rows are the ones the fixes target. Per-song lines: rerun the command above.

## What the numbers said

1. **The FLAC source is refusing its audio.** Since today Monochrome's `/track/<id>` answers
   `401 {"error":"SESSION_REQUIRED"}` to anonymous requests (search still works, so 9 of 10 songs were "found").
   On Pro (the default) every start did: FLAC lookup (~560 ms) → a refused request → refresh the same FLAC URL →
   refused again → only then match + resolve on YouTube. Every Pro tap was served by YouTube anyway, ~1.9 s median
   (p90 3.0 s) for what YouTube alone does in ~0.6 s.
2. **visitorData** (needed by every InnerTube call) cost **1.1 s** on the first tap of each process.
3. A cold connection to InnerTube cost ~125 ms more than a warm one (209 vs 83 ms per player call); the pool kept
   idle sockets 60 s, shorter than a song.
4. A FLAC miss took 2.3 s (three searches) before YouTube was even asked.
5. Downloads fetched 512 KB pieces one after another: ~2.1 MB/s, a 3 MB song in ~1.7 s, one round trip per piece.
6. Already fine: VISIONOS resolve (~85 ms warm), googlevideo TTFB (~110 ms), matched-song tap (~160 ms to 64 KiB),
   the 1 s start buffer (ExoPlayer has 1 s of 160 kbps audio a few ms after the first byte, so no change there).

## What changed

| Fix | Where |
|---|---|
| A 401/403 on a FLAC audio URL moves the song to YouTube on the first refusal (its URLs aren't signed, so refreshing them can't help) and skips the FLAC source for every song for 30 min (`markAudioRefused`, no lookup at all meanwhile) | `SpotiFLACClient`, `SpotifyStreamProxy.onUpstreamFailure` / `refreshSameSourceFirst`, `CloudStreamProxy.refreshSameSourceFirst` |
| Pro/Studio Pro: the YouTube chain starts 800 ms into the FLAC lookup (at once if the lookup gives up sooner); the FLAC file still wins whenever it is found; a YouTube URL that was already there is kept 2 min as the instant fallback (head check turned the file down, FLAC URL failed) | new `data/stream/PreferredSourceRace` (pure, `PreferredSourceRaceTest`), `SpotifyStreamProxy.resolveStreamUrl` |
| visitorData fetched in the background 1 s after `MusicService` starts; a failed fetch isn't retried by every request for 30 s | `PixelPlayPoTokenProvider.warmUp`, `MusicService.onCreate` |
| YouTube client: idle sockets live 5 min (was 60 s), 10 of them, 12 requests per host (OkHttp's default 5 queued FLAC pieces behind lookups) | `data/youtube/YouTubeHttpClientFactory` (AppModule now calls it) |
| Whole-song downloads (offline + listening cache) fetch 1 MB pieces, four at a time; the player's own stream is unchanged | new `data/stream/UpstreamPiecePolicy` (`UpstreamPiecePolicyTest`), `CloudStreamProxy` |
| Downloads resume: one stable `<songId>.part` (+ `.info`: length, type) per song; a retry asks `Range: bytes=<have>-` and appends only the exact same file (same length, type and range), else starts over. Parts older than a day, or of a removed download, are dropped | `AudioDownloadTransfer` (`AudioDownloadResumeTest`), `AudioCacheManager` |
| The next-song warm-up resolves a URL again when it has under 2 min left | `StreamUrlCache.getOrResolve(refreshWithinMs)`, `CloudStreamProxy` (`StreamUrlCacheTest`) |
| New report metrics: `stream_flac_lookup`, `song_download`, `song_download_kb_per_s` | `PerformanceMetrics`, `docs/performance-report.md` |

Invariants kept: VISIONOS first, cookies only where `supportsCookies`, a fresh visitorData on every player call (the
warm-up only fills the same per-process cache earlier), `@YouTubeOkHttpClient` everywhere YouTube is spoken to. No
Room change, no PlayerViewModel field, no UI change.

## For the iOS port (PixlNet)

- Monochrome `/track/<id>` → `401 SESSION_REQUIRED` hits iOS identically. Port the breaker: first 401/403 on a FLAC
  audio URL → straight to YouTube for that song, FLAC lookups off for 30 min. Without it every Pro start pays ~1.3 s.
- Port `PreferredSourceRace` (YouTube starts 800 ms into the FLAC lookup, FLAC still wins; keep an already-resolved
  YouTube URL 2 min as the spare).
- Prefetch visitorData at launch; don't retry a failed fetch per request for 30 s.
- URLSession already keeps connections longer than 60 s; check `httpMaximumConnectionsPerHost` (default 6) on the
  session that fetches FLAC pieces.
- Downloads: 1 MB ranges four at a time, resume from a `.part` only when total length + type + range match.

## Not verified / leads

- On a phone (cellular especially): the download parallelism's effect on a metered network, and the visitorData
  warm-up's timing against a cold start.
- The FLAC source needs a session now. Getting one is a product decision (and must not mean bypassing a bot check);
  until then Pro and Studio Pro play YouTube's best, ~256 kbps.
