# Friends (listening activity + Home section): pick-up note, 2026-12-14

> **Latest handoff (start here):** **`handoff/2026-12-14-build-and-verify.md`** consolidates all uncommitted work (UI redesign, Friends reliability, Spatial HRTF, and pre-build audit fixes) with exact Gradle/test/install steps.
> **Update 2026-12-14 (later):** Reliability fixes for both the silent mirror and friend feed (plus Developer Mode friend-feed diagnostics) were applied — see **`handoff/2026-12-14-friends-reliability.md`** for the full list of root causes, new/edited files, and next build/test steps (not compiled yet in that session).
> **Update 2026-12-14 (spatial HRTF):** Upgraded on-device Surround with an AirPods Pro–inspired HRTF virtual speaker array (louder/forward center vocals, ±105° Brown–Duda ITD + head-shadow virtual surrounds, binaural early wall reflections) and replaced the 80 ms pumping limiter with a zero-pumping soft-knee saturator + ultrafast true-peak guard — see **`handoff/2026-12-14-spatial-hrtf.md`** (also not compiled yet in that session).
> **Update 2026-12-14 (pre-build audit & cleanup):** Translated leftover Spanish sign-in/refresh errors in `SpotifyAuthManager.kt`; fixed warm-device controller handoff after `SpotifyMirror.runSelfTest()`, skip-grace stale URI adoption in `SpotifyMirrorController`, `Secure` cookie set/clear URLs and `fetch(URL)` hook in `WebPlayerTokenBridge` / `SpotifyWebLoginScreen` / `SpotifyWebSession`, UI polish in `FriendsHome` / `FriendsScreen`, and tuned `SurroundFullness` HRTF constants + true-peak ceiling (`0.90f`) for width/loudness/clipping tests (still not compiled: workspace CWD pointed at missing `PixlAudio-iOS-custom-separator`).

Continues `handoff/2026-12-09-friends-activity.md` (design, file map, checklist) and
`handoff/2026-12-09-plans/friends-activity.md` (original plan). Read `AGENTS.md` first.

## Where the code is

- Worktree: `C:\Users\Hoa\Downloads\Code Projects\PixlAudio-android-friends`, branch `friends-activity`.
  (`PixelPlayer-master` is a stale non-git snapshot; don't work there.)
- PR RedSn0w1877/PixlAudio#86 is **merged** into `main` (merge `c08a23e`). The worktree HEAD is that
  merge commit; `origin/main` had nothing newer on 12-14. Follow-ups need a new branch/PR.
- **Uncommitted work (nothing below is committed or pushed). Don't lose it.**

| File | Change |
|---|---|
| `assets/spotify_mirror/index.html` | `emitState()` + `window.px.poll()` (SDK reports nothing while a song plays on) |
| `data/spotify/mirror/SpotifyMirror.kt` | Poll position every 5 ticks; self-test uses SDK position **and** Spotify's server state, and prints the reason on failure |
| `data/social/StatusPublisher.kt` | `refreshMyMinutes()`: week minutes without writing anything |
| `presentation/social/FriendsViewModel.kt` | `onVisible(markOpened)`; Home passes `false` so it never turns status sharing on |
| `presentation/social/SpotifyWebLoginScreen.kt` | MATCH_PARENT `layoutParams` (the blank-page fix: page had a 0 px viewport) + Chrome-like UA |
| `presentation/social/FriendsHome.kt` (new) | Home section: friend cards, Live pill, connect/invite tiles, week race card |
| `presentation/social/FriendsScreen.kt` | Full redesign to match Home's language |
| `presentation/screens/HomeScreen.kt` | Friends section under Endless Listening (only when signed in to Spotify) |

Verified: the release build compiles and installs. **Unit tests have not been re-run since these
changes** (they passed, 3,004/0, on the merged branch before them).

## Where the user (Hoa) is

The latest build (built and installed 12-09, APKs in `app/build/outputs/apk/release/`) is on their
Pixel 10 Pro. They were asked to:
1. Open PixlAudio Home and look for **Friends** under Endless Listening, then say so (to screenshot
   and review the design). **The redesign has not been seen on a device yet**: check spacing,
   truncation, colors with album-art themes, the empty/not-connected tiles.
2. Tap **See friends' Spotify** and sign in (email/username; Google sign-in doesn't work in the
   WebView). **Not verified**: whether the page now shows, whether `sp_dc` is captured, and the
   TOTP token + buddylist calls (never run live).

The user asked for the redesign to be "on the home screen", with "genuine effort", "beautiful".

## Confirmed working on the phone

- Spotify reconnect with the new scopes, "Test Spotify sharing" passes, "Shared to Spotify" shows.
- While playing, only PixlAudio held audio focus (checked via `dumpsys audio`, during a phone call).

## Still open

1. Verify the two items above.
2. Listen check: no extra audio on speaker/headphones/Bluetooth; PixlAudio never ducks or pauses.
3. Friend Activity on another account shows their plays; minutes not double-counted after a
   recently-played sync.
4. ~~Translate leftover Spanish sign-in errors in `data/spotify/SpotifyAuthManager.kt`~~ — **Done** (translated to English; legacy Spanish comments kept per convention).
5. Run `:app:testDebugUnitTest`, commit, push, PR (only commit/push/merge when asked), update this note.
6. iOS has no Friends (not ported; an unsigned IPA from iOS `main` was delivered 12-09).
7. Out of scope by the user's choice: FLAC source (`handoff/2026-12-09-fetch-speed.md`). Don't touch.

## Constraints

- The mirror must **never** be audible, and the UI shows no machinery. No "lossless"/"hi-res" in UI text.
- Spotify dev mode: 5 users per Client ID, all Premium.
- Ask before installing on or driving the phone. Don't edit `CLAUDE.md`.

## Building (local, not GitHub: the user's request)

```powershell
.\gradlew.bat :app:assembleRelease "-Ppixelplay.enableAbiSplits=true"
```

- Quote the `-P` flag (PowerShell splits it otherwise).
- Signing key: `C:\Users\Hoa\Documents\PixlAudio-signing\` (copied into the worktree as
  `vz-pixelplay.jks` + `keystore.properties`). The OneDrive `vz-pixelplay.jks` is a **different, older**
  key: don't use it.
- Build keys: `C:\Users\Hoa\Documents\PixlAudio-signing\local-keys.properties`, already appended to
  this worktree's `local.properties`. All of these are gitignored: never commit or print them.
- The Claude key was pasted into a chat by the user; suggest rotating it if that matters to them.
  Its `sk-ant-usr-` prefix is unusual; if AI features fail in local builds but work in CI builds, that's why.
- adb: `C:\Users\Hoa Vo\AppData\Local\Microsoft\WinGet\Packages\Genymobile.scrcpy_*\scrcpy-win64-v4.0\adb.exe`
  (the phone is often unplugged; it's their main phone). In Git Bash set `MSYS_NO_PATHCONV=1` for `/sdcard` paths.
- Install: `adb install -r app\build\outputs\apk\release\app-arm64-v8a-release.apk`

## Debugging the WebViews

Add `WebView.setWebContentsDebuggingEnabled(true)` temporarily, then
`adb forward tcp:9333 localabstract:webview_devtools_remote_<pid>` and query `http://127.0.0.1:9333/json`
(Node's built-in WebSocket can drive CDP). Remove the line before committing (none is in the tree now).
