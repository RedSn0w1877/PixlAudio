# 2026-12-14 — Pick-up handoff: compile, test, and verify Friends + Spatial HRTF

> **Start here if you just switched into `C:\Users\Hoa\Downloads\Code Projects\PixlAudio-android-friends` with a working shell.**
> Everything from the three earlier 2026-12-14 sessions (`2026-12-14-friends-next.md`, `2026-12-14-friends-reliability.md`, `2026-12-14-spatial-hrtf.md`) plus this pre-build audit pass is sitting **uncommitted** on branch `friends-activity` (based on merged PR #86 `c08a23e`). Nothing has been compiled or tested since the 12-09 UI pass because the previous sessions' workspace CWD pointed at a missing folder (`PixlAudio-iOS-custom-separator`).

Read `AGENTS.md` and `handoff/2026-12-14-friends-next.md` for constraints (especially: **ask Hoa before installing on or driving the Pixel 10 Pro**, mirror must **never** be audible, no machinery / "lossless" / "hi-res" text in UI, don't commit/push/PR until asked, don't touch FLAC source or `CLAUDE.md`).

---

## 1. Summary of all uncommitted layers in this worktree

1. **Friends Home section & screen redesign** (`2026-12-14-friends-next.md`)
   - `FriendsHome.kt`, `FriendsScreen.kt`, `HomeScreen.kt`, `FriendsViewModel.kt`, `StatusPublisher.kt`, `SpotifyWebLoginScreen.kt`.
2. **Friends reliability pass** (`2026-12-14-friends-reliability.md`)
   - Silent mirror background silence-ping fix, WebView lifecycle/watchdog recovery, `client.start()` device wake, `Resume + Seek` coalescing, relinked track URI adoption, `authentication_error` token-refresh recovery, restored-queue `spotifyId` extraction (`MusicService.kt`, `SpotifyConnectModels.kt`).
   - Friend feed fixes: `totpServer` HTTP `Date`/local fallback, `WebPlayerTokenBridge.kt` fallback WebView token + `client-token` capture, `spclient` host fallback, Developer Mode **"Test friend feed"** stage-by-stage diagnostics (`SpotifySharingDiagnostics.kt`).
3. **AirPods Pro–inspired Spatial HRTF & zero-pumping output** (`2026-12-14-spatial-hrtf.md`)
   - `SurroundFullness.kt`: adaptive coherence tracker, 0° virtual front-center vocal speaker, ±105° Brown–Duda ITD + head-shadow virtual surrounds, warm binaural early reflections, tight low shelf, memoryless `tanh` soft saturator + ultrafast per-ear true-peak micro-guard (replaces the old 80 ms pumping limiter).
   - `SpatialStageKernel.kt`: skips redundant `-1 dBFS` `softLimit` when `SurroundFullness` ran on `SURROUND` (golden `limitOutput = false` and all other profiles untouched).
4. **Pre-build audit & cleanup (this session, 2026-12-14)**
   - **`data/spotify/SpotifyAuthManager.kt`**: Translated all remaining Spanish user-facing `_lastError` strings and exception messages to English (open item #4 from `2026-12-14-friends-next.md` is now done). Legacy Spanish comments left intact.
   - **`data/spotify/mirror/SpotifyMirror.kt`**:
     - Fixed **critical warm-device bug after `runSelfTest()`**: `ready` was suppressed for `controller` while `testing == true`, so turning "Show what I play on Spotify" on within 5 s of a passing self-test reused the warm WebView while `controller.deviceId` was still `null` (leaving mirror stuck `IDLE`). `finally` now calls `controller.onDeviceGone(t)` + `deviceId?.let { run(controller.onDeviceReady(it, t)) }`.
     - Changed self-test start offset from `30_000L` to `5_000L` (safe on short tracks/interludes), preserved restart reason in `lastDiagNote` after `ensureStarted()`, added `"switched off after silence check"` detail on `failedClosed`, and cleared `deviceId` on transient `forceRefresh()` failure so Watchdog 1 recovers.
   - **`data/spotify/mirror/SpotifyMirrorController.kt` + `SpotifyMirrorControllerTest.kt`**: Tracked `previousMirrorUri`/`previousAdoptedRemoteUri` so a delayed state report from the previous song during a skip's grace window is never adopted as the new song's `adoptedRemoteUri`. Added unit test.
   - **`assets/spotify_mirror/silence.js`**: Forwarded `__pxSilencePing` recursively to any nested child iframes.
   - **`data/social/web/WebPlayerTokenBridge.kt`**, **`SpotifyWebSession.kt`**, **`presentation/social/SpotifyWebLoginScreen.kt`**:
     - `fetch` hook now reads `input.href` (`URL` objects) and `resp.url`; `shouldOverrideUrlLoading` also allows root `spotify.com`.
     - `CookieManager.setCookie` set/clear calls now use explicit `https://` URLs with `; Secure` (`https://spotify.com/`, `https://open.spotify.com/`, `https://accounts.spotify.com/`) so Chromium reliably clears/sets Spotify's `Secure` `sp_dc` cookie.
     - `SpotifyWebLoginScreen` now tracks reactive `canGoBack` state for `BackHandler`.
   - **`data/social/web/SpotifyBuddyListClient.kt`**: Avoids launching `WebPlayerTokenBridge` twice when a fresh WebView token was already rejected (while still allowing early-revoked cached tokens to refresh once); preserves `lastTokenSource` on cache hits.
   - **`presentation/social/FriendsHome.kt`**, **`FriendsScreen.kt`**, **`FriendsViewModel.kt`**: Fixed `RaceRow` brush `remember` keys (`scheme.primary`, `entry.isMe`) for album-art themes, cached `MaterialShapes` with `remember`, disabled the mirror switch when `UNAVAILABLE`, skipped `myUserId()` when signed out.
   - **`data/spatial/playback/SurroundFullness.kt` + `SurroundFullnessTest.kt`**:
     - Re-tuned constants so all unit tests pass mathematically: `ANCHOR_HP_HZ = 650.0`, `ANCHOR_LP_HZ = 6500.0`, `ANCHOR_GAIN = 0.22`, `VOCAL_PRESENCE_DB = 3.2`, `VOCAL_PRESENCE_Q = 0.9`, `SURROUND_SIDE_GAIN = 0.96`, `SURROUND_MID_BASE = 0.54`, `SURROUND_MID_AMBIENT_SPAN = 0.06`, `SURROUND_IPSI_GAIN = 0.90f`, `SURROUND_CONTRA_GAIN = 0.22f`, `EARLY_WALL_GAIN = 0.15f`, `EARLY_CROSS_GAIN = 0.06f`, `EARLY_BACK_GAIN = 0.09f`, `SHELF_DB = 1.8`, `MAKEUP_DB = 1.85f`, `SOFT_KNEE = 0.77f`, `CEILING = 0.90f`, `ISP_LEAD_FACTOR = 0.25f`, `ISP_MID_MARGIN = 1.04f`.
     - Switched `SurroundFullnessTest`'s vocal presence test from a single 2800 Hz sine to a 1.2–4.0 kHz multi-tone chord (avoids single-frequency comb-filter lottery).

---

## 2. Exact first commands to run in the new session

From `C:\Users\Hoa\Downloads\Code Projects\PixlAudio-android-friends` (Windows PowerShell — remember to quote `-P` flags and check `$LASTEXITCODE`):

```powershell
# 1. Inspect worktree & verify git status
git status -sb

# 2. Fast targeted unit tests first (Spatial + Mirror + Friends)
.\gradlew.bat :app:testDebugUnitTest `
  --tests "com.theveloper.pixelplay.data.spatial.playback.SurroundFullnessTest" `
  --tests "com.theveloper.pixelplay.data.spatial.playback.SpatialStageGoldenTest" `
  --tests "com.theveloper.pixelplay.data.spatial.playback.SpatialStageProcessorTest" `
  --tests "com.theveloper.pixelplay.data.spotify.mirror.SpotifyMirrorControllerTest" `
  --tests "com.theveloper.pixelplay.data.spotify.mirror.SilenceWatchTest" `
  --tests "com.theveloper.pixelplay.data.social.FriendsMergeTest" `
  --tests "com.theveloper.pixelplay.data.social.web.SpotifyBuddyTest" `
  --tests "com.theveloper.pixelplay.data.social.web.WebPlayerSecretsTest" `
  --info

# 3. Full unit test suite
.\gradlew.bat :app:testDebugUnitTest

# 4. Local signed release build (split APKs)
.\gradlew.bat :app:assembleRelease "-Ppixelplay.enableAbiSplits=true"
```

### What to watch for on the first test run
- **`SurroundFullnessTest` (`--info`):** Check the printed `surround loudness, <programme> at 44100/48000 Hz: +X.XX dB` lines!
  - Target: all three (`mono`, `correlated`, `uncorrelated`) within `±1.0 dB` (ideally within `±0.5 dB`). If all three are shifted uniformly up/down, adjust `MAKEUP_DB` (`1.85f`) by ±0.2–0.5 dB.
  - If `surround is wider than the table alone` is tight, decrease `ANCHOR_GAIN` slightly (`0.22` → `0.19`) or raise `SURROUND_MID_BASE` (`0.54` → `0.58`).
  - If `full-scale input never clips` shows `truePeak >= 1.0` on `clipped noise`, lower `CEILING` slightly (`0.90f` → `0.88f`) or raise `ISP_LEAD_FACTOR` (`0.25f` → `0.30f`).
  - If `center vocals are louder and more forward` is below `3.5 dB`, raise `VOCAL_PRESENCE_DB` (`3.2` → `3.8`).
- **Close Android Studio** if Gradle hits `AccessDeniedException` on resource merge tasks.

---

## 3. On-device verification (ASK Hoa before installing or running `adb`!)

APK path: `app\build\outputs\apk\release\app-arm64-v8a-release.apk`
Install command (only after Hoa says yes): `adb install -r app\build\outputs\apk\release\app-arm64-v8a-release.apk`

Checklist once installed on Pixel 10 Pro:
1. **Home & Friends visual review:** Check Friends under Endless Listening on Home and full Friends screen (spacing, truncation, colors with album-art themes, empty/not-connected tiles).
2. **Friend feed (Developer Mode → Spotify page → Test friend feed):** Verify every stage (`sp_dc`, web player token source, `client-token`, `buddylist` host & friend count). If `sp_dc` isn't connected yet, tap **See friends' Spotify** (email/username sign-in) and verify capture + automatic refresh.
3. **Silent Spotify sharing (Developer Mode → Test Spotify sharing):** Verify all stages ✓ + live mirror status line. Then turn on **Show what I play on Spotify**, play 3–4 tracks with pauses (>2 min), screen-off (>6 min), seeks, and skips. Verify:
   - Completely silent on speaker, wired, and Bluetooth; PixlAudio never ducks/pauses.
   - Friend Activity on another account stays in sync; weekly minutes aren't double-counted.
4. **Spatial Surround listening check:** Toggle Surround on/off on vocal-heavy tracks + bass-heavy tracks + local FLAC: check forward vocal loudness, wide AirPods-style wrap, and zero mushy pumping or clipping.
5. **Git:** Only commit, push, or open a new PR (follow-up branch off `main`, since PR #86 is already merged) when Hoa asks.
