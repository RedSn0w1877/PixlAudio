# 2026-12-22: Friends, silent Spotify player and Tidal, after the review

Worktree `PixlAudio-android-friends`, branch `friends-polish-spatial-hrtf`. Everything is **uncommitted**. Nothing was installed or run on a phone.
Continues `2026-12-14-friends-reliability.md` and `2026-12-16-tidal-atmos-cache-isolation.md`; where they disagree, this one is right.

## What changed in this pass

Reviewers left 24 findings. All 24 were checked against the code, held up, and were fixed. Two were handled differently from their suggestion (marked *).

### Tidal and streaming

| Was | Now |
|---|---|
| The manifest of a song in segments was cached and later played as if it were audio | Manifests are never cached (`no-store`, no key); ones left on phones are removed when the cache opens |
| A refused segment never led to another source | `DualPlayerEngine.canRecoverSource` tells the proxy. Lapsed signatures are renewed at Tidal; fresh ones that are refused move the song to YouTube for 2 min. The song is prepared again in place, once a minute at most |
| First tap on an Atmos or large song could not be seeked | `LateDecidedMediaSource`: one file or segments is decided when the player needs the song. The queue keeps `spotify://<id>` |
| Segments were never cached (Media3 sets its own key, the signed address) | `SegmentedStreams` gives each a key that survives new signatures |
| Two files could be joined in the cache | `LosslessStreamCache.claim` notes which file a key holds; every later answer must have the same total length, else `SourceChangedException` and a clean restart. Covers YouTube streams too |
| Atmos re-recordings beat the original; look-alike titles matched | `RecordingTitle`: name-only matches need the same recording and a shared artist. Different ISRCs, and Atmos, need lengths within 3 s |
| A used-up sign-in code looked like a lost connection | Read as "That code can't be used any more" at once |
| Studio Pro to Pro skipped Tidal until restart | Only a file turned down under the current limit is remembered |
| Silent Tidal held every tapped song for up to 6 s | A tapped song waits 1 s after YouTube has answered; warm-ups wait longer. Pauses grow to 10 min and end on a new network |
| A backup source's outage was remembered as "not found" | It throws; only a clear "no" is remembered |
| Offline copies of segmented songs could not be seeked | The CD edition (one file) is downloaded instead; the joined segments only if there is none |

### Friends

- An ended sign-in is asked about after 5 min, 30 min, 2 h, then every 6 h, also with the screen open, and recovers by itself. Live updates stop meanwhile. A refused cookie is not sent again for 4 min.
- Friends show with either Spotify sign-in. Without the library's, one line replaces the race, inviting and sharing.
- Secure storage that won't open is retried (`PatientOpener`) and reads as "can't reach", not "not connected".
- A cut-short search for Spotify's new web secret is repeated after 45 s instead of 15 min.
- One status playlist with a server error no longer hides the friends after it (two in a row end the round).
- Sharing off, private session, or the service ending writes "stopped" at once. A newer "stopped" from Spotify for the same song ends Live.
- The listener's own id: one lookup at a time, 15 s up to 10 min apart.

### Silent Spotify player

- \* A song picked in Spotify, or play pressed there while PixlAudio is paused: the silent player is paused and removed at once, so Spotify is free; sharing returns with PixlAudio's next song. A plain **pause** from another Spotify app is still undone (up to 4 times in 10 min), because Hoa asked for no way to interrupt it. So "next" pressed on Spotify's own media card stops sharing for that one song.
- The player stays 25 s after a pause (was 2 min).
- Stalls are seen on the audio element's own clock (`MediaClock`, `clock` in `silence.js`); lost time is made good with one seek.
- The self-test needs a frame reporting a playing, silent element whose clock moved 2 s. A phone that passed the old test keeps its pass; run the test once more by hand.
- Spotify's card is only hidden for a song the engine started.
- Offline, or on a network that leads nowhere, no player is started.
- A song's failed lookup no longer delays the next.
- \* Notification access now also excludes alerts. A phone that already granted it must switch it off and on once.
- `PoTokenWebView` survives a dead renderer (before, Android closed the whole app).

## Protocol facts and how they are known

| Fact | Source |
|---|---|
| Media3 1.11.1 keys DASH segments with their full address; `prepare()` after an error prepares sources anew | Read in the library's bytecode in this pass |
| Android's disabled notification types are keywords joined with a pipe | Android reference page, its example, this pass |
| Tidal answers a used-up code with HTTP 400 `invalid_request`, sub-status 1002 | A reviewer's live probe with a made-up code; not repeated |
| A dead web cookie gets a 302 back to `/api/token` with `_authfailed=1`; a wrong one-time code gets 400 | A reviewer's live probe; not repeated |
| The Spotify player's position between events is worked out from the time of day | A reviewer's reading of Spotify's script; not repeated |
| Tidal segment paths stay the same when signatures change | **Assumed.** If wrong, segments are only fetched again |

## Verification

- Full `:app:testDebugUnitTest`, fresh results read from the XML: **3,279 tests, 0 failures, 0 errors, 3 skipped** (404 classes). Skipped: `BrainEvalTest`, `CanvasLiveCheck` and `StreamFetchLiveCheck`, which need real data or the network.
- `:app:assembleRelease "-Ppixelplay.enableAbiSplits=true"`: successful, both APKs verified with apksigner. Certificate SHA-256 `0f54de63...08f5` on both.
- Superseded: the current APK is in the 2026-12-23 section.

New tests cover the matcher, segments, the cache, the proxy, the late-decided source (with Media3's own manifest reader), Tidal's pauses and answers, the friend feed, status playlists and the silent player's engine.

Compiled but **without a test of their own**: the wiring in `DualPlayerEngine` and `MusicService`, the Android side of `SpotifyWebSession`, the `PoTokenWebView` handler, the changed Friends and Home layouts, and the clock in `silence.js` (syntax checked only). No live request to Tidal or Spotify was made in this pass.

## Only a phone can tell

- Whether the silent player plays at all on the Pixel 10 Pro, stays silent, and never ducks PixlAudio.
- Whether Spotify's media card really goes away with alerts excluded.
- Real Tidal playback, including seeking and Atmos through segments.
- Whether the "stopped" status leaves before Android freezes the app after a swipe.
- Friends with a real sign-in: no real account was used here.

## Checklist (about 15 minutes; ask Hoa before installing)

1. Friends, sign in to Spotify's friend feed. Friends appear within seconds? If not: Developer Mode, Spotify page, **Test friend feed**, and note the first failed line.
2. **Test Spotify sharing**. Every line must pass, with nothing audible on speaker, wired and Bluetooth.
3. Turn on "Show what I play on Spotify", play three songs with the screen off, pause, seek, skip. Another account sees each song; the phone shows one media player.
4. If Spotify's card still shows: switch "Hide Spotify's duplicate player" off and on in Android's settings, try again.
5. Pause PixlAudio, press play in the Spotify app. A second press at most must play in Spotify.
6. Play in PixlAudio and pick a song in Spotify: PixlAudio keeps playing, and its next song is shared again.
7. Connect Tidal. Tap an Atmos or large song never played before; seek at once. Restart the app and play it again.
8. Stay paused for over an hour, then press play: the song must carry on.
9. Studio Pro, play a large song, switch to Pro, play it again.
10. Airplane mode with "Also on mobile data" on: downloaded songs play, nothing else happens.

## 2026-12-23: run on an emulator (no phone, no account)

A headless Android 17 emulator (`pixl_test`, x86_64, WebView 149). The release APK can't start there (its ARM ONNX library crashes under translation), so this used a debug build with every ABI: `:app:assembleDebug "-Ppixelplay.enableAbiSplits=false"`.

**Seen working**
- The app starts; Home's Friends section and the full Friends screen draw four made-up friends (saved feed files and a placeholder cookie put in with `run-as`).
- The feed asks Spotify for real: the placeholder cookie was answered with "Sign-in expired". In airplane mode saved friends stay, with one "Can't reach Spotify right now" card.
- Spotify's sign-in page draws, and "Continue with Google" opens Google's page. Nobody signed in.
- Connect Tidal gets a code, opens Tidal's page and waits. The code was never approved.

**`SilentPlayerDeviceTest`** (androidTest, new): a full-volume tone inside the real hidden player page keeps playing (the element's own clock moves), stays muted after the page tries to unmute it, never takes audio focus and shows no media player, also with the screen off. An ordinary page in the same test does take the focus, so the check can fail. This is a tone, not a Spotify song: Widevine playback still needs the phone.

**Fixed after seeing it**
- Friend cards: the bottom corners cut the first letter of the last line.
- "Sign in again" tile: the decoration covered the title, and the text was cut.
- Both web sign-in pages: the floating nav lay over them, and the keyboard covered Google's "Next" (`imePadding`). YouTube's page also lay under its title bar (not looked at on a device).
- Tidal: Android cuts off a background app's network, so after approving in the browser the app could say "No connection" for up to 15 s. It now looks at once on return (`TidalConnector.onReturned`), and one missed look is no longer shown.
- Checked in desktop Chrome, with and without `silence.js`: the guard does not change what Spotify's script sends. A refused or empty token is asked for three times, then reported as `authentication_error` after about 6 s.

**Builds and tests of this pass:** full `:app:testDebugUnitTest` 3,281 tests, 0 failures, 0 errors, 3 skipped. Release `app-arm64-v8a-release.apk` SHA-256 `aec73638...7d71`, certificate `0f54de63...08f5`, copied to `PixelPlayer-master/builds-2026-12-23/`. Since then only comments and `SilentPlayerDeviceTest` changed.

## 2026-12-23, later: first run on the phone

Installed on the Pixel 10 Pro. **Hoa's friends show up on Home.** Connect Tidal finishes with a real account, so the last exchange works. But a Tidal song stayed on "loading" with no error. The phone was unplugged, so there is no log: **the exact trigger is not proven.** A VPN was on.

**What the code did.** Segments are read by the player straight from Tidal's audio host, over the platform's `HttpURLConnection` with 30 s timeouts, and Media3 retries three times in silence: about two minutes of nothing. A timeout was not accepted by `canRecoverSource`, so YouTube was never tried and the same address came back on the next tap. A single file through the proxy had the same hole.

**Changed**
- `StreamHttpSources.kt` (new): segments go over OkHttp (`SpotifyStreamProxy.audioHostClient`: 6 s connect, 8 s read, tries a host's other addresses after 250 ms). Only the app's own proxy keeps 30 s. `StreamLoadErrorPolicy` ends the retries early for silence only, never for a dropout.
- `DualPlayerEngine.watchForStall`: 12 s of buffering on a lossless source moves the song to YouTube from the same spot. `canRecoverSource` accepts timeouts, and 409/416 from the proxy. Media3's own stuck detection is 90 s instead of 10 min. Failed loads are written to the diagnostics log (host and kind, never an address).
- After a silent host Tidal rests for 5 min, growing to 60; a new network, a new login or a song that plays ends that.
- Whether there is a network is asked of `ConnectivityManager`. `ConnectivityStateHolder.isOnline` is only kept up to date by the app's UI: don't use it in the player or the proxy.
- `PreferredSourceRace` no longer waits for the loser; `PlaybackErrorSkipPolicy` counts failures over 10 min instead of 60 s (four slow ones never added up).
- "Your mix" card: the pink shape no longer lies under the text.

**Tests.** `SegmentedPlaybackTest` runs the real engine, proxy and Media3 against a scripted Tidal host (works, refuses, silent, stops after the headers, drops out, paused), with FLAC segments made with ffmpeg in `src/test/resources/dash`. The decoder is a stand-in, so this says nothing about how a real one takes 24-bit or Atmos segments.

**If it still hangs on the phone:** Settings, About, Diagnostics, lines tagged `Stream`, `Http` and `Tidal`.

**Builds and tests:** full `:app:testDebugUnitTest` 3,299 tests, 0 failures, 3 skipped. `builds-2026-12-23/PixlAudio-tidal-fix-arm64.apk`, SHA-256 `db60260e...4fca`, same certificate, still versionCode 15. Not installed on the phone yet; the "Your mix" change was not looked at on a screen.
