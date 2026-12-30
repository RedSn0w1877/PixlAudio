# 2026-12-23, evening: songs that load for ever, the skip loop, the freeze, Tidal's sign-in, the friends' status

Everything below was found in the Pixel's own logs from the afternoon (build "new look", installed 16:05) and in the code. Nothing is committed.

## What the listener saw, and why

| Seen | Cause | Fixed in |
|---|---|---|
| A song "loads" for ever, no error | **Repeat one was on.** The player loads the next song's first seconds ahead (`setNextItemPreload`); with a repeat on that is the same song. Media3's `MaskingMediaSource` keeps only the last period asked for while a source is undecided, so the song itself waited for ever. All nine song starts in the log fit | `LateDecidedMediaSource`: says "a song of unknown length" at once and keeps every period waiting itself |
| A song fails after its first minute, then the next one | YouTube gives some anonymous identities (`visitorData`) only the first MiB of every song, then 403. The app kept one identity per process. A new one works at once | `AnonymousSessions`, `YouTubeStreamResolver`, `CloudStreamProxy` (goes on in the same file, or 409 and the player starts the song anew) |
| It skips and skips | The old rule skipped three songs and stopped on the fourth, wherever that was | `PlaybackErrorSkipPolicy`: one skip, then back to the first failed song, paused, with a message that can be acted on |
| Tidal never plays | The sign-in had ended at some point before 16:07 and nothing said so. Why it ended is still open (see below) | Log lines (`W/Tidal`), a notification, "until" on the tile, one trial renewal right after signing in |
| 11 s until a song starts | `tracks.monochrome.st` finds songs but answers audio with 401, and it was asked first | Taken off the list |
| A 6 s freeze, music included | An automatic instrumental job ran **in the app's process** (the phone was charging: the test cable charges it) and held about 500 MB. Leaving the app made it a foreground service without a screen, which Android 17 held to 550 MB | Automatic jobs give way when the app opens or a song should play, and wait ten minutes after a pause (Media3 keeps the service in the foreground that long); the separation keeps 31 MB instead of 215 to 570 MB; the app lets go of pictures and models when its last screen goes |
| Friends don't see the owner | The playlist "PixlAudio · Listening" was gone at Spotify (404). The app made a new one within a second, without a word; friends hold the old link | `StatusPublisher`: takes a deleted playlist back (same link) and makes it public again, gives up only after about ten minutes of "not there" (at once when this sign-in may not change it), keeps every status playlist current, says when the link has changed. **The link the old build forgot can't be found by any code: the owner has to send the new invite once** |
| (found on the way) Genre atlas never loaded | The build unpacks `.gz` assets and drops the ending | `AtlasProvider.PACKAGED_NAMES` |

## Things to know before touching this

- **Media3 asks for at most one period while a source is undecided** is an assumption in its code, not a promise. Anything that decides late must answer with a placeholder timeline and hold the periods itself.
- `SegmentedPlaybackTest` runs the real engine, proxy and player. Its player clock is up to four times as fast as the wall's: limits in player time (30 s stuck, 12 s stall) come early there, limits in wall time don't.
- A 503 from the app's own proxy at byte 0 is final for Media3, which keeps a song that failed while it was loaded ahead and throws the old error when its turn comes. `canRecoverSource` gives it one fresh try (an error within a second of the transition).
- In the middle of a song only the very same file may go on (`SameFile`: itag and length; `isReadingFileOf` for a copy on the phone). Everything else is a new start.
- `CloudStreamProxy.beganWith` is the note of which YouTube file the player has the beginning of. A start the proxy never sees (from the lossless cache) must drop it: `forgetBeginning`.
- How a song is read (one file, or a manifest with segments) stays decided while it is in the queue. When that is no longer true, the reader throws `SourceChangedException` at byte 0 and the song is prepared again: `resolvePlaybackTarget` for `spotify://` items, `comesInSegments` for addresses baked in by a restored queue or a crossfade.
- The app's quiet jobs (`AUTO_STUDIO_WORK_TAG`) share their names with the listener's own. Whatever shows jobs on screen goes through `worthTelling()`.
- Kept copies carry neither quality nor match. They play when nobody has the song, never by default.
- Background reads (`BackgroundReads`) stand back while the player waits and stay away for up to 5 minutes once songs can't be had. Downloads the listener asked for only wait their turn.
- Two questions about the network: `hasNetwork()` (is there one at all, asked before blaming a host) and `hasWorkingNetwork()` (does it lead somewhere, asked before a song that is on the phone looks for something better).
- Android sends no `UI_HIDDEN` to a process with a running foreground service. Memory is let go of in `PixelPlayApplication.releaseUiMemory()` (process `onStop`).
- `ai.onnxruntime.TelemetryInitializer` is removed in the manifest: it loaded a 33 MB library on the main thread at every process start and read the phone's id for usage reports. If a build ever ships the lyric model, check once that a session opens.
- The genre atlas loads for the first time, so the optional jobs of "Let Taizo help the engine" work for the first time as well (off by default, monthly budget, built-in key).

- `StatusPublisher` treats a playlist as "was gone" while `refusals > 0` (kept over a restart). That is set before a deleted one is taken back and when one is picked up from the library, and it means: make it public with the next write, and if this sign-in may not, let another one take over.

## 24 December: Tidal plays

The owner tested the build of the night. Everything but Tidal was fine; songs stayed on Opus, and the sign-in ended after four hours. Three causes, one behind the other, each proven in the phone's log or by asking Tidal's servers:

1. **A header blocked every request.** The app sent `x-tidal-token: <client id>` along with the login. Tidal's edge answers HTTP 403 with a web page ("Request blocked") to anything that names the client of the old "enter a code" sign-in there. The header is not needed and is gone. Never send it again.
2. **A code sign-in gets no songs.** `playbackinfopostpaywall` answers 401 (sub status 4005) for every track, whatever the plan. Others measured the same in October 2026.
3. **A code sign-in is not renewed** without that client's secret (401 `invalid_client`, "Client id … not found"). This app holds no secret of anybody's, and must not.

Now the listener signs in on Tidal's own page inside the app (`TidalWebLogin`, `TidalLoginScreen`; OAuth 2.0 with PKCE, redirect `https://tidal.com/android/login/auth` caught in the WebView). That login gets FLAC in DASH segments, which the player could already read. On the owner's phone on 24 December: signed in at 09:12:08, first renewal 0.1 s later (no secret sent), then five songs in the best quality, each ready in about half a second. The code sign-in is out of the app; one that is still saved counts as "sign in again" (`RetiredTidalLogin.wasMadeWithACode`).

Where to look when Tidal changes something: Music Assistant's `providers/tidal/auth_manager.py` at commit 17e4e60 (the same sign-in and renewal, without a secret), `docs/_reference/tidal-api.md` in CIoudGuy/tidalfast (what each kind of login gets, measured), `ApiError.kt` in tidal-music/tidal-sdk-android (the sub status codes). The app's own log names every refusal: `adb logcat -s Tidal`.

**Instrumental jobs** (`automaticStudioConstraints`): WorkManager started them inside a cached process as soon as a charger was plugged in; Android froze it 10 s later with about 780 MB held (the model alone needs some 700 MB while it runs). They now need an idle phone, so only the system's scheduler starts them and keeps the process alive, and a job reads its two switches itself. To be measured on a night on the charger: does one finish within its 8 minutes?

## 24 December, afternoon: songs kept on the phone, and the volume keys

**Saved Tidal songs.** This login gets every song in MP4 segments. A copy used to be those segments glued together: an `.m4a` that Media3 can't seek in, that is as long as its first segment to it, and that was streamed again because of its name. `FlacInMp4` writes the FLAC file inside instead (frame by frame, checked, with the length counted) and `AudioCacheManager` saves that; what it can't read stays as it came. `W/AudioCache` in the log says which. Copies of earlier builds are converted at the start; the old file goes one start later, since a restored queue may still point to it.

Two reviews of this found, and these changes fix: a saved queue never names a copy on the phone any more (`CloudStreamUris`, `resolveMediaItem`); a segment that breaks off is fetched again, not the whole song; the end of a song can be seeked to; mixes of hours are saved whole; a copy that moves while it plays is found again; "Download" fetches a song afresh when the app's own copy is no FLAC and there is a network, and takes the better source although YouTube started the song; after a change to Studio Pro larger editions are looked for at once.

Left as it is, on purpose:
- Songs downloaded before Tidal worked stay what they are, and jobs (instrumentals, cloud) still turn the app's own lossy copy into a download. A lossy download always plays, also on Wi-Fi with Tidal connected. Remove it and download again, or decide that the stream wins on Wi-Fi.
- Whole songs in `LosslessStreamCache` are not looked up again after the change to Studio Pro. Only sources that give one plain file fill it, which Tidal's page login doesn't.

**Sharing that stopped at every lock.** The owner's phone runs an app whose VPN goes down with the screen and comes back with it. Each time every socket of the phone closes. Read in the phone's log to the hundredth of a second, with a test build that wrote down what Spotify's player does. Three things went wrong in PixlAudio, and Spotify forgot the silent player ("Device not found"):

1. WebView could go on saying `navigator.onLine = false` afterwards, and Spotify's player waits for "online" before it connects, for good. `silence.js` now always says online, and asks again (every 0.4 s, up to 30 s) for whatever gets no answer; without that the player calls an outage of 4 s a failed sign-in, and skips the song when a piece of it is missing.
2. The gate said "no network" for 50 to 200 ms and paused the silent player. Such gaps no longer count (`withoutGaps`, 5 s); mobile data still counts at once.
3. A sign-in that nobody could be asked about counted as a failed one (`MirrorEngine`, `AuthRefresh.UNREACHABLE`); three of them ask the listener to sign in again.

On the phone, four cuts in a row were survived: back after about a second, Spotify itself says "go on", the song counts. In Node, with the SDK's own code, outages up to 19 s.

**Volume keys.** The owner reported that the Spotify app sometimes takes the volume keys while a song is shared. It never did so on 24 December, in any variant: Spotify 9.2.12 calls the silent player's playback its own (`PLAYBACK_TYPE_LOCAL`), so the keys change the phone's music volume. In case it says "remote" again: the player now signs up with the SDK's own `change_volume: false`, and Android 16 passes over a remote session of fixed volume (`MediaSessionRecord.canHandleVolumeKey`). The SDK signs up through `fetch`; the hook in `XMLHttpRequest` that was there before never ran, nor did "Test hidden sharing", which used the same one. In PixlAudio's own window the keys are its own anyway (`volumeControlStream`).

**"Hide Spotify's duplicate player"** waited for a remote session and so did nothing with this Spotify version. It now goes by the song alone, while the silent player holds the playback. To be seen on the phone: whether the card really leaves the lock screen, and whether a resting one stays in the opened quick settings.

To look at it again: `adb shell dumpsys media_session` (state and volume type of `com.spotify.music`), `adb logcat -s SpotifyMirror SpotifyConnect`.

## The build

The newest is `builds-2026-12-23/PixlAudio-sharing-fix-arm64.apk` (SHA-256 `0e94838e…86fbb7`) and `…-armv7-older-phones.apk` in `PixelPlayer-master`, made on 2026-12-24 at 15:41, signed with the permanent key, 0.7.6-beta4, versionCode 15: goes over the installed app with `adb install -r`. The code as built is in `Documents/PixlAudio-signing/restore-points/2026-12-24-sharing-fix-*`. The steps before it, in the same folder: `play-fix`, `tidal-songs`, `tidal-login`, `tidal-final` (Tidal), `volume-and-downloads` (saved songs; its sharing stops at the first lock).

First things to look at on the phone, with `adb logcat -s Tidal StatusPublisher DualPlayerEngine ExoPlayerImplInternal MemoryLimiter`:

1. Friends: send the new invite once (the old link is dead, see above).
2. (done on 24 December, see above) A song Tidal has.
3. Repeat one, then a new song: starts within a few seconds.
4. A whole YouTube song, past its first minute.
5. Close the app while it charges and a song is paused, open it ten minutes later: no freeze.

## Tests

- **Whole suite on 2026-12-24 at 15:47, on the code of `PixlAudio-sharing-fix`: 3,532 tests, 0 failed, 4 skipped.**
- Whole suite at 13:48, on the code of `PixlAudio-volume-and-downloads`: 3,529 tests, 0 failed, 4 skipped. The run before it had one failure, in a test that measured with a clock that runs ahead on a busy PC (`a song put back in the middle starts there`); it no longer does.
- Whole suite at 09:56, on the code of `PixlAudio-tidal-final`: 3,504 tests, 0 failed, 4 skipped.
- Whole suite on 2026-12-23 at 23:40: 3,511 tests, 0 failed, 4 skipped (they need the network or a real export). After it three small changes in `StatusPublisher` and `segmentedItemFor`; everything in `data.social`, `data.service`, `data.spotify`, `data.worker`, `presentation.social` and `presentation.viewmodel` ran again with them: 888 tests, 0 failed.
- Fresh reviewers went over the day's changes in five rounds until the last one found nothing. On the phone on 24 December: about twenty song starts, most ready within half a second, no error, no crash, no freeze.

- `:app:testDebugUnitTest` now runs with 1 GB (`app/build.gradle.kts`): the whole suite shares one process and no longer fitted into Gradle's 512 MB.
- `YouTubeCutOffLiveCheck` asks the real YouTube (`PIXL_LIVE_FETCH=1`). It skips itself on a VPN address, where YouTube wants a sign-in.

## Still open

- **Dolby Atmos from Tidal**: a song the search marks as Atmos is first asked for with `audioquality=DOLBY_ATMOS`, and this login answers 404 every time (about 0.1 s lost, then the FLAC plays). Others ask for the normal quality with `immersiveaudio=true`. Not tried: it would switch on a playback path that has never run with real Tidal songs.
- `playlist-modify-private` is asked for since today, from the next Spotify sign-in on: without it Spotify refuses changes to a private playlist, and by published reports a restored one comes back private. Nobody has to sign in again for it; whoever does gets a lost playlist back within one song.
- Whether saving a deleted playlist again (`PUT /me/library`) really brings it back is from Spotify's documentation, not tried. If not, everything ends as before today, only later and not silently.
- A render started by hand with the app closed and music on was not measured. `adb shell am memory-limiter status` and `RssAnon`/`VmSwap` in `/proc/<pid>/status` would tell.
- With the app in front it draws about 100 frames a second while a song loads and makes 6 to 28 MB of garbage a second (gfx and GC lines of the afternoon). An allocation recording of the full player is the next step there.
- `JsEvaluator` keeps a hidden youtube.com page for the rest of the process after its first use.
