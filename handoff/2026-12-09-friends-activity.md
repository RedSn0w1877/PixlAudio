# 2026-12-09 — Friends: real Spotify plays, friend activity, weekly minutes (Android)

Branch `friends-activity` (worktree `PixlAudio-android-friends`), cut from `origin/main` f8554e4.
Plan: `handoff/2026-12-09-plans/friends-activity.md`. Not merged, not installed on a phone.

## What Hoa sees

Spotify page → **Friends** (new button under Browse):

- **This week**: a leaderboard of listening minutes (you + PixlAudio friends), Monday to Sunday.
  Your minutes = what PixlAudio played + what Spotify recorded (the Spotify app anywhere, and the
  silent player below), each moment counted once.
- **Listening now**: what Spotify friends play right now (Spotify's own friend feed) merged with
  PixlAudio friends' statuses. Live dot, "12 min ago". Tap: plays the song if it's in the
  library, otherwise opens Browse searching for it. Long-press: Open in Spotify / Remove friend.
- **You**:
  - **Show what I play on Spotify** (off by default): a muted Spotify player inside PixlAudio
    plays the same song, so Spotify logs a genuine Premium play: friends see it in Spotify's
    Friend Activity, it lands in Recently Played / Wrapped / Spotify minutes. You keep hearing
    PixlAudio (EQ, crossfade, brain untouched). The first time it's switched on, the phone runs a
    silent self-test; it only stays on if the test passes.
  - **Also on mobile data** (off): the silent player streams too (~2x data).
  - **Share with PixlAudio friends** (on): your current song + minutes this week.
  - **Invite** (share sheet with your link) / **Add friend** (paste a friend's link).
  - "See your friends' Spotify activity" → Spotify's own sign-in page in the app.
- Developer mode, Spotify page: "Spotify sharing (developer)" card: Test Spotify sharing (stage by
  stage) and a manual override for the friend feed's web-player secret.

Everyone reconnects Spotify once (new scopes: `streaming user-read-email playlist-modify-public`).

## How it works (files)

| Piece | Where |
|---|---|
| Silent player rules (pure, tested) | `data/spotify/mirror/SpotifyMirrorController.kt`, `SilenceWatch.kt` |
| Silent player runtime (WebView, Web API, self-test) | `data/spotify/mirror/SpotifyMirror.kt`, `SpotifyMirrorWebPlayer.kt` |
| Page + silence guard | `assets/spotify_mirror/index.html`, `assets/spotify_mirror/silence.js` |
| Gates + fan-out from MusicService | `presentation/viewmodel/ListeningShareStateHolder.kt` (hooked in `syncLocalListeningStatsFromPlayer`, seeks, `onDestroy`) |
| Status playlist (no server) | `data/social/StatusCodec.kt` (format, `WeekKey`), `StatusPublisher.kt` |
| Weekly minutes | `data/social/WeeklyMinutes.kt` (pure), `MyWeekRepository.kt` (recently-played log, 8 days, JSON file) |
| Friend feed (unofficial) | `data/social/web/` — `SpotifyWebSession` (sp_dc, encrypted), `WebPlayerTotp`, `WebPlayerSecrets`, `SpotifyBuddyListClient` |
| Friends list + merge | `data/social/FriendsStore.kt`, `FriendsMerge.kt`, `FriendsRepository.kt` |
| UI | `presentation/social/` — `FriendsScreen`, `FriendsViewModel`, `SpotifyWebLoginScreen`, `SpotifySharingDiagnostics` |
| Small edits | `SpotifyConnectController` (`resolveForMirror`, hidden mirror device), `SpotifyAuthManager` (scopes), `SpotifyRepository` (status calls, `myUserId`, status playlist never imported), `SpotifyApiService`/`SpotifyModels`, `PlaybackStatsRepository.eventsSince`, `Screen`/`AppNavigation`, `di/` (`@SpotifyWebOkHttpClient`), `compose_stability.conf` |

### Never audible (hard requirement)
1. SDK created at volume 0, re-set on every state change and command.
2. `silence.js` is injected at document start into **every frame** (`WebViewCompat.addDocumentStartJavaScript`) —
   the SDK plays inside its own cross-origin iframe. It locks `volume`/`muted`/`defaultMuted`, mutes on
   `play()`/`load()`/`new Audio()`/DOM insert, and routes Web Audio through a gain node pinned at 0.
3. Every frame reports media elements every 2 s; any loud element, or the mirror playing for 6 s with no
   frame confirming a playing+silent element, pauses it and switches it off for the process (fail closed).
4. Only the controller may start it: any other start (someone picks "PixlAudio" in a Spotify app) is paused.
5. Never steals Spotify from another device that is playing; yields on takeover/external pause until the next song.
6. The mirror device is filtered out of PixlAudio's own Spotify Connect list.
7. No mirror during Connect, Cast, a private session, on mobile data (unless allowed), or signed out.
Without document-start scripts / web message listeners in the WebView, the feature is unavailable.

### Status playlist
Public playlist "PixlAudio · Listening"; its description is the status, ≤300 chars:
`🎧 Song — Artist · 734 min this week ⟦pxa1 w=2026W50 m=734 s=… p=1 t=<trackId>⟧`.
Written on a new song after 10 s, a pause after 60 s, and every 5 min while playing; one request in flight.
Only endpoints that survived the Feb-2026 dev-mode changes (`POST /me/playlists`, `PUT/GET /playlists/{id}`).

### Friend feed
`open.spotify.com/api/token` with `sp_dc` + TOTP (`totpVer` 61, bundled secret from spotify-buddy-v2) →
`guc-spclient.spotify.com/presence-view/v1/buddylist`. When the token is refused, the app reads the newest
`{secret, version}` from the web player's own JS bundle (at most once a day). Manual override in developer mode.
Polls only while Friends is visible (feed 30 s, statuses 60 s).

## What was run (locally, 2026-12-09; CI not run, nothing pushed)
- `./gradlew :app:assembleDebug :app:testDebugUnitTest` — BUILD SUCCESSFUL. Full suite: 3,004 tests, 0 failures,
  0 errors (4 skipped, pre-existing). Split APKs built (arm64-v8a, armeabi-v7a).
- New tests, 53, all passing: `SpotifyMirrorControllerTest` (14), `SilenceWatchTest` (5), `StatusCodecTest` (10, incl. ISO
  weeks/DST), `WeeklyMinutesTest` (6), `FriendsMergeTest` (6, incl. invite links), `WebPlayerTotpTest` (4, RFC 6238
  vectors), `WebPlayerSecretsTest` (4), `SpotifyBuddyTest` (2), `FriendsFormatTest` (2).
- NOT run: anything on a device; no live call to Spotify (token, buddylist, Web Playback SDK).
- Status sharing starts OFF and switches on the first time Friends is opened, so no playlist appears on anyone's
  profile unasked.

## Hoa's on-device checklist (not done — ask before installing)
1. Reconnect Spotify once from the Spotify page.
2. Developer mode → Spotify page → **Test Spotify sharing**. All stages ✓? Listen closely: nothing from the phone
   but PixlAudio, on speaker, wired and Bluetooth.
3. Friends → turn on **Show what I play on Spotify**; play a song with EQ on. On another device's Spotify:
   Friend Activity on a friend's account shows it within ~1 min; your Recently Played gets it after 30 s.
4. Pause / skip / seek in PixlAudio: the silent player follows (check the Spotify Connect list on a PC: "PixlAudio").
5. From a PC Spotify, pick "PixlAudio" and press play: it must stay silent and pause itself.
6. Play something in the Spotify app on a PC, then play in PixlAudio: the PC must keep playing (the mirror yields).
7. "See your friends' Spotify activity" → sign in (email/username; Google sign-in is blocked inside WebViews).
8. Invite → send the link to a friend; they Add friend; both see each other's minutes.

## Limits / divergences
- Spotify dev mode: 5 authorized users per Client ID, all Premium. Friends are added in the Spotify dashboard or
  use their own Client ID (existing override).
- Unverified on a real phone: whether the Web Playback SDK plays in Android WebView with Widevine on the Pixel 10 Pro,
  and whether WebView playback ever takes audio focus from ExoPlayer. The self-test gates the first; the second
  needs the checklist (if it ducks or pauses PixlAudio, the feature must not ship).
- The friend feed is unofficial and breaks when Spotify changes it; failures only make "updated" older.
- iOS: not ported.
- FLAC source: untouched (Hoa's call, later).
