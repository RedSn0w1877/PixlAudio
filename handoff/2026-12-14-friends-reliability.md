# 2026-12-14 — Friends reliability pass: silent mirror spottiness + friend feed fixes

Continues `handoff/2026-12-14-friends-next.md` on worktree `C:\Users\Hoa\Downloads\Code Projects\PixlAudio-android-friends` (branch `friends-activity`, still uncommitted alongside the earlier UI redesign work).

## What Hoa reported

1. **Spotify sharing (silent mirror) is spotty** — works sometimes, fails a lot of the time.
2. **Friends still don't show up.**

## Root causes found and fixed

### 1. Silent Spotify mirror (`assets/spotify_mirror/*`, `data/spotify/mirror/*`, `SpotifyConnectModels.kt`, `MusicService.kt`)

- **Background `SilenceWatch` permanently bricked the mirror (`failedClosed = true`):** `SpotifyMirrorWebPlayer` runs a detached, windowless WebView; Chromium throttles `setInterval(report, 2000)` inside cross-origin iframes (the SDK iframe holding `<audio>`) in the background / screen-off. `index.html`'s `silenceNow()` only reported the main frame (0 elements), so `SilenceWatch` timed out after 6 s and disabled the mirror for the rest of the app process.
  - **Fix:** `index.html` now broadcasts `postMessage('__pxSilencePing', '*')` to all child frames on `silence()` and `poll()`, and `silence.js` listens and reports immediately (plus avoids evicting actively playing elements when trimming `seen`). `SpotifyMirror` actively pings every 2 s while playing, raises the confirmation window to 10 s, keeps `loud > 0` / missing guard as immediate permanent fail-closed, and recycles the WebView once on a frozen-renderer timeout before failing closed on a second consecutive unconfirmed session. `SpotifyMirrorWebPlayer` also calls `onResume()`/`resumeTimers()`, sets `RENDERER_PRIORITY_IMPORTANT`, and handles `onRenderProcessGone` instead of letting a dead renderer linger.
- **No device wake/transfer on `Play`, zombie idle devices, and missing watchdogs:** `SpotifyMirror.play()` called raw `client.play(...)` without transferring to an inactive SDK device or retrying `404 NO_ACTIVE_DEVICE`, and left the WebView alive while paused indefinitely (leaving a stale `deviceId` hours later) with no recovery for `not_ready` or unconfirmed plays.
  - **Fix:** Uses `client.start(device, isActive, ...)` (transfer with `play = false` + `NO_ACTIVE_DEVICE` retry) with a fresh position after `playbackState()`, tracks/cancels `playJob` on pause/skip, destroys the idle WebView 2 min after pause, and restarts the WebView on `NoActiveDevice` (404), `not_ready` / stuck startup (> 20 s), or unconfirmed play (> 15 s).
- **`Resume` + `Seek` race, false yield on slow start / relinked tracks, and `authentication_error` bricking:**
  - `SpotifyMirrorController` now refreshes `lastPlaySentAtMs` on `Resume` and via `onPlayDispatched(...)` (with `PLAY_GRACE_MS = 12_000L`, `RETRY_BACKOFF_MS = 10_000L`), coalesces `Resume + Seek` into a single `window.px.resume(pos)` JS call that checks `getCurrentState()` first (emitting `gone` if Spotify deactivated the device while paused so Kotlin cleanly re-sends `Play`), and tracks `linkedUri` / `adoptedRemoteUri` so market-relinked tracks don't pause themselves after grace expires.
  - `SpotifyMirror` now handles SDK `authentication_error` by force-refreshing the token and restarting the WebView (up to 2 tries) before marking reconnect needed, and always invokes `window.__pxToken` even on empty token so the SDK doesn't hang.
  - `runSelfTest()` preserves `drmOk` when testing an already-warm WebView and waits 5 s before destroying a passing test page so turning the switch on right after reuses it.
- **Restored queues / baked proxy URIs lost `spotifyId`:** `ConnectTrack.from(item)` now also extracts `spotify://` / `spotify:` / `/spotify/<id>` from `EXTERNAL_EXTRA_CONTENT_URI` and baked loopback URIs, and `MusicService.buildMediaItemFromSnapshot` writes `EXTERNAL_EXTRA_SPOTIFY_ID`.

### 2. Friend feed (`SpotifyWebLoginScreen.kt`, `WebPlayerTokenBridge.kt`, `SpotifyBuddyListClient.kt`, `FriendsRepository.kt`, `FriendsViewModel.kt`, `FriendsMerge.kt`)

- **`totpServer=unavailable` HTTP 400:** `SpotifyBuddyListClient.fetchToken()` sent literal `"unavailable"` whenever `open.spotify.com/api/server-time` failed (e.g. 404). Now falls back to the HTTP `Date` response header and then local epoch time.
- **Token parameters, `client-token`, and TOTP rotation fallback:**
  - `fetchToken()` now sends browser `Origin`/`Referer`/`app-platform: WebPlayer` headers and tries `reason=init&productType=web-player` (falling back to `transport`/`web_player`).
  - `discoverSecret()` no longer locks out retries for 24 h on failure (15 min failure backoff).
  - Added **`WebPlayerTokenBridge.kt`**: when direct TOTP requests are refused (or `spclient` rejects the token with 401/403), briefly loads `https://open.spotify.com/` in a hidden, non-audible desktop-UA WebView with the user's `sp_dc` cookie, observes Spotify's own `/api/token` + `clienttoken` response (or `<script id="session">`), caches the tokens, and destroys the WebView immediately.
  - `SpotifyBuddyListClient` now attaches `client-token` (from WebView or `clienttoken.spotify.com/v1/clienttoken`) and falls back from `guc-spclient.spotify.com` to `spclient.wg.spotify.com`.
- **Web login & refresh bugs:**
  - `SpotifyWebLoginScreen` now `remember`s `webView`/`finished`, clears an expired `sp_dc` before loading `accounts.spotify.com/login` (fixing the expired-cookie re-capture loop), captures `sp_dc` on `accounts.spotify.com/.../status` as well as `open.spotify.com`, and releases the WebView on dispose.
  - `FriendsViewModel.onVisible()` no longer blocks the first friend-feed fetch behind `GET /v1/me`, and immediately refreshes when `feedConnectedRevision` increments.
  - `FriendsMerge` tolerates up to 60 s of forward clock skew so newly started plays still show as `Live`.
- **Developer diagnostics (`SpotifySharingDiagnostics.kt`):** Added live mirror state line + **"Test friend feed"** stage-by-stage check (`sp_dc`, web player token source, `client-token`, `buddylist` host & friend count) in Developer Mode only.

## Verification status

- **NOT compiled or run in this session:** the agent's shell workspace was pointed at a missing folder (`PixlAudio-iOS-custom-separator`), so `gradlew`, `git`, and `adb` could not run. Every edited/new file was audited line by line for imports, types, coroutine cancellation, and compatibility with existing tests.
- Unit tests updated (`SpotifyMirrorControllerTest.kt`, `FriendsMergeTest.kt`), not executed yet.

## Exact next steps

1. Open/switch to `C:\Users\Hoa\Downloads\Code Projects\PixlAudio-android-friends` and run:
   ```powershell
   .\gradlew.bat :app:testDebugUnitTest
   .\gradlew.bat :app:assembleRelease "-Ppixelplay.enableAbiSplits=true"
   ```
2. Ask Hoa before installing `app\build\outputs\apk\release\app-arm64-v8a-release.apk` on the Pixel 10 Pro.
3. On-device check:
   - Spotify page (Developer Mode) → **Test friend feed** (verify every stage ✓ and friend count; if `0 friends returned`, verify Spotify's "Share my listening activity" and followed friends).
   - Spotify page (Developer Mode) → **Test Spotify sharing** (verify all stages ✓ and live mirror status line).
   - Play 3–4 tracks including pauses (> 2 min), screen-off (> 6 min), seeks, and skips: confirm Friend Activity stays in sync and the mirror remains completely silent.
4. Remaining items from `handoff/2026-12-14-friends-next.md` (Spanish errors in `SpotifyAuthManager.kt`, visual review of Home/Friends redesign, commit/push/PR when asked).
