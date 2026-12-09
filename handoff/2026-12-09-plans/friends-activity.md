# Friends listening activity, real Spotify plays, weekly minutes leaderboard (PixlAudio Android)

## Context
Hoa wants friends to see what they're listening to, a weekly minutes leaderboard among friends, and an in-app dashboard of friends' activity so nobody has to switch to Spotify. Everyone involved has Spotify Premium. Community/unofficial pipelines are fine (private app).

Today a Spotify song played on the phone never reaches Spotify: `SpotifyStreamProxy` serves YouTube/FLAC audio, so nothing appears in Friend Activity, Recently Played or Spotify's minutes. The existing Spotify Connect mode does produce real plays, but the audio then comes from another device and PixlAudio's EQ / crossfade / brain stop applying — Hoa needs those, so that is not an option. FLAC-source replacement is explicitly **out of scope** (Hoa will handle it later).

Outcome:
1. **Silent Spotify mirror** — while PixlAudio plays (its own audio, all effects intact), a muted Spotify player inside the app plays the same track so Spotify logs a genuine Premium play → shows in friends' real Spotify Friend Activity, Recently Played, Wrapped, Spotify minutes.
2. **Friends dashboard** in PixlAudio — friends' live Spotify activity (unofficial buddylist feed) merged with PixlAudio friends' status.
3. **Weekly minutes leaderboard** — PixlAudio minutes + Spotify-app minutes, de-duplicated, shared between PixlAudio friends.

## Where the work happens
- Repo RedSn0w1877/PixlAudio, `origin/main` (f8554e4). Not `PixelPlayer-master` (stale non-git snapshot).
- New worktree per convention: `C:\Users\Hoa\Downloads\Code Projects\PixlAudio-android-friends`, branch `friends-activity` from `origin/main`.
- Follow `AGENTS.md`: read `handoff/2026-10-04-START-HERE.md`; player state in a `*StateHolder`; never collect whole `playerUiState`; don't edit `CLAUDE.md`; don't merge to main; end with a dated handoff note. First commit: copy this plan to `handoff/2026-12-09-plans/friends-activity.md` so another agent can pick it up.
- UI copy rule: never use "lossless" / "hi-res" in user-visible text.

## Part A — Silent Spotify mirror (real plays, PixlAudio audio)
Mechanism: Spotify's official **Web Playback SDK** (Premium) in a hidden WebView owned by the service. It registers as a Spotify Connect device ("PixlAudio"); PixlAudio tells Spotify to play the same URI on that device with SDK volume 0.

- `data/spotify/mirror/SpotifyMirror.kt` (`@Singleton`): creates a windowless `WebView` (app context, main thread) when enabled; JS + DOM storage on, `mediaPlaybackRequiresUserGesture=false`, `WebChromeClient.onPermissionRequest` grants `RESOURCE_PROTECTED_MEDIA_ID` only for the SDK origin. Loads `assets/spotify_mirror/index.html` which pulls `https://sdk.scdn.co/spotify-player.js`, builds `Spotify.Player({name:"PixlAudio", volume:0, getOAuthToken})`. `@JavascriptInterface` bridge: token requests → `SpotifyAuthManager.ensureValidToken()`; `ready(deviceId)`, `notReady`, `stateChanged(json)`, `error(kind,msg)` → Kotlin.
- `SpotifyMirrorController` (state machine, unit-tested, no Android deps): inputs = PixlAudio track/isPlaying/position + mirror device state; outputs = commands. Track change → resolve URI (`ConnectTrack.directUri`, else reuse `SpotifyConnectResolver` incl. its lookup cache) → `PUT /me/player/play?device_id=<mirror> {uris:[uri], position_ms}` via `SpotifyPlayerApiService` (add `device_id` query if absent; reuse `SpotifyConnectClient`'s 401/429 handling). Pause/resume/seek → SDK JS calls (`pause()/resume()/seek()`), no Web API. Every 30 s compare positions; drift > 4 s → seek. Song with no Spotify match → pause mirror. Debounce rapid skips (only start after 3 s on a track).
- Never mirror while a real Spotify Connect session is attached (`SpotifyConnectStateHolder.isAttached`) or while casting — those already produce real plays / or would conflict.
- Hook points in `MusicService`: the existing player listener paths (`onMediaItemTransition`, `onIsPlayingChanged`, seeks) and `syncLocalListeningStatsFromPlayer` (~`:746-795`) feed a `SpotifyMirrorStateHolder` (`presentation/viewmodel/`), which drives the controller. Tear down WebView in service `onDestroy`/unload.
- Takeover: if the user starts Spotify elsewhere, the SDK reports the device inactive → controller stops mirroring until the next PixlAudio track change (no fighting).
- Scopes: add `streaming user-read-email` (SDK requirement) and `playlist-modify-public` (Part B) to `SpotifyAuthManager.SCOPES`; add a `MIRROR_SCOPES` set and use the existing `missingScopes()` → "Reconnect Spotify" flow.
- Setting: "Show what I play on Spotify" (default off) in a small new prefs store; sub-toggle "Also on mobile data" (default off — the mirror roughly doubles data use).
- Diagnostics: "Test Spotify sharing" button (pattern of the dashboard's Test playback) reporting each stage: SDK loaded → EME/Widevine OK → device ready → play accepted → position advancing at volume 0. **This is the spike gate**: Android WebView + Widevine on the Pixel 10 Pro is unconfirmed. Do this first, before Parts B–D; if it can't play, report to Hoa and keep the toggle hidden (Parts B–D still deliver friends + leaderboard).
### Hard requirement: the mirror is never audible, under any circumstance
Defense in depth, all of it in place before the first `play` is ever sent:
1. SDK created with `volume: 0`; re-asserted (`setVolume(0)`) on every `player_state_changed`.
2. Injected before the SDK script: patch `HTMLMediaElement.prototype.play` and the `volume`/`muted` setters so every media element is forced `muted = true, volume = 0` (a page can't unmute); patch `AudioContext`/`webkitAudioContext` so `destination` is fed through a zero-gain node; `MutationObserver` re-mutes any new element.
3. Silence self-check: the bridge reports each media element's `muted`/`volume` on every state change; anything not muted+zero → the Kotlin side pauses the mirror instantly and disables it for the session (fail closed, silently).
4. Audio focus: the spike must prove WebView playback never requests audio focus (ExoPlayer keeps playing, no duck). If it does, the mirror does not ship.
5. Only the controller may start playback on the mirror device. If anything else starts it (someone picks "PixlAudio" in a Spotify Connect list, a stale resume, PixlAudio paused/stopped/killed) → pause immediately. WebView is destroyed with the service, so no orphan playback.
6. Filter the mirror's device id out of PixlAudio's own Spotify Connect device list (`SpotifyConnectStateHolder` / `SpotifyConnectSection`) so it can never be chosen as an output.
The spike gate passes only if 1–5 hold on the Pixel 10 Pro (checked with the phone's audio routed to headphones and to the speaker).

### Feels like magic: no machinery in the UI
- One toggle: "Show what I play on Spotify" with a one-line explanation; when active, a quiet "Shared to Spotify" check on the Friends screen. No device names, SDK, token, TOTP, cookie or retry wording anywhere in the normal UI.
- No toasts from the mirror or the feeds. Transient failures retry with backoff silently; the mirror just skips a song it can't match. Only states the user can act on surface, as one calm card ("Reconnect Spotify to share your listening").
- Friend feed sign-in reads as "See your friends' Spotify activity" → Spotify's own login page → closes itself on success. Secret refresh happens automatically; the manual override and "Test Spotify sharing" live in the Spotify dashboard's existing diagnostics area, not on the Friends screen.
- Stale data shows as last-known with "a few min ago", never an error banner. Leaderboard and live rows animate in (existing motion conventions).

## Part B — Sharing my status with PixlAudio friends (no server)
Spotify gives no way to read a friend's minutes, so each PixlAudio user publishes their own via a public "status playlist" (only official endpoints that survive the Feb-2026 dev-mode changes: `POST /me/playlists`, `PUT /playlists/{id}`, `GET /playlists/{id}`).
- `data/social/StatusCodec.kt` (pure, tested): description ≤300 chars = readable prefix + machine block, e.g. `🎧 <title> — <artist> · 734 min this week ⟦pxa1;w=2026W50;m=734;t=<spotifyId>;s=<epochSec>;p=1⟧`. Strip `|⟦⟧;` from text, truncate title/artist, HTML-unescape on read (Spotify escapes descriptions).
- `data/social/WeekKey.kt`: ISO week, Monday 00:00 local — same bounds as `PlaybackStatsRepository.resolveBounds`.
- `data/social/StatusPublisher.kt` (`@Singleton`): creates "PixlAudio · Listening" (public) once, stores its id; publishes on track change (after 10 s of play), on pause (after 60 s), every 5 min while playing (minutes refresh). Coalesced, one in-flight request, through `SpotifyApiExecutor`. Fed by the same MusicService hook as Part A. Toggle "Share with PixlAudio friends" (default on once Friends is opened).
- Exclude the status playlist id in `SpotifyRepository.syncUserPlaylists` so it is never imported/mirrored as a library playlist.

## Part C — Reading friends
- **Spotify friend feed (unofficial):** `data/social/web/SpotifyWebSession.kt` stores `sp_dc` in EncryptedSharedPreferences (same inline pattern as `YouTubeAuthManager`). Login screen `presentation/social/SpotifyWebLoginScreen.kt` cloned from `YouTubeLoginScreen` (WebView → `accounts.spotify.com/login?continue=https://open.spotify.com/`, `doUpdateVisitedHistory` on `open.spotify.com`, read `CookieManager` until `sp_dc=` present).
- `WebPlayerTotp.kt` (pure, tested against RFC 6238 SHA-1 vectors): key = secret chars XOR `((i % 33) + 9)`, decimal digits joined, UTF-8 bytes; HMAC-SHA1, 30 s, 6 digits. Bundled secret v61 (`,7/*F("rLJ2oxaKL^f+E1xvP@N`), with an optional refresh from a community-maintained secrets list and a manual override field (secret rotates).
- `SpotifyBuddyListClient.kt`: `GET open.spotify.com/api/server-time` → `GET open.spotify.com/api/token?reason=transport&productType=web_player&totp=..&totpServer=..&totpVer=61` (Cookie `sp_dc`, desktop Chrome UA) → `GET guc-spclient.spotify.com/presence-view/v1/buddylist` (Bearer). Cache token until `accessTokenExpirationTimestampMs`. New `@SpotifyWebOkHttpClient` qualifier (plain client — the default one overwrites User-Agent).
- **PixlAudio friends:** `data/social/FriendsStore.kt` (Gson JSON in SharedPreferences, no Room change): list of status-playlist ids. Add by pasting/sharing the playlist link (`open.spotify.com/playlist/<id>`, URI or id). `GET /playlists/{id}?fields=id,description,owner(id,display_name),images` → decode.
- `FriendsRepository.kt` merges by Spotify user id (buddylist `user.uri` ↔ playlist `owner.id`): live track, "x min ago", on-PixlAudio badge, week minutes. Polls buddylist every 30 s and statuses every 60 s **only while the Friends screen is visible**; last values cached for the leaderboard.

## Part D — Weekly minutes leaderboard
- My minutes = `PlaybackStatsRepository.loadSummary(StatsTimeRange.WEEK).totalDurationMs` + this week's `HistorySource.SPOTIFY_API` plays from `ListeningHistoryRepository` (already imported from `/me/player/recently-played`) **minus** any that match a local play of the same spotifyId within its duration + 5 min (so mirrored plays aren't counted twice). Pure `WeeklyMinutes.kt`, unit-tested. Check the recently-played sync cadence covers a week (50-item cap); if not, run it from the status publisher's 5-min tick when stale.
- Leaderboard = me + PixlAudio friends whose status `w` == current week (else 0). Spotify-only friends listed separately without minutes ("not on PixlAudio").

## Part E — Friends screen
- Route `Screen.SpotifyFriends` (`"spotify_friends"`) in `Screen.kt` + `AppNavigation.kt` (same `composable` + `ScreenWrapper` shape as SpotifyBrowse). Entry: button under "Browse" in `SpotifyDashboardScreen` (`onFriendsClick`), plus a card in the Stats screen.
- `FriendsViewModel` (+ `FriendsUiState`, added to `app/compose_stability.conf`, `PersistentList`s). Sections: **This week** (ranked bars, my row highlighted, week resets Monday), **Listening now** (live dot if < 2 min old; tap a track → play it in PixlAudio via the browse import path; long-press → open in Spotify), **You** (share toggles, mirror toggle + test, "Invite a friend" ACTION_SEND with the status link, "Add friend", "Connect friend feed" / reconnect states). Empty and error states for: not signed in, missing scopes, feed cookie expired, TOTP rejected (offer secret refresh).
- Hard-coded English strings like the other Spotify screens; Spanish/English comment mix per file.

## Constraints to tell Hoa
- Spotify dev-mode cap: 5 authorized users per Client ID (incl. owner). Each friend is added in the Spotify dashboard, or uses their own Client ID via the existing override.
- New scopes → everyone reconnects Spotify once.
- buddylist/TOTP is unofficial and breaks when Spotify rotates the secret; override field + community refresh mitigate.
- Mirror data use ~doubles; off on mobile data by default.

## Verification
- Unit tests (`./gradlew :app:testDebugUnitTest`): `WebPlayerTotpTest` (RFC vectors + secret transform), `StatusCodecTest` (round-trip, 300-char cap, HTML-escaped input, garbage), `WeekKeyTest` (Sunday/Monday edges, DST), `WeeklyMinutesTest` (dedupe), `SpotifyMirrorControllerTest` (track change, skip debounce, drift seek, Connect-attached suppression, takeover), buddylist JSON parse test with a recorded fixture, `FriendsRepository` merge test.
- `./gradlew :app:assembleDebug` clean.
- Live check (opt-in, like `PIXL_LIVE_FETCH`): token + buddylist call with a real `sp_dc` from env.
- `SpotifyMirrorControllerTest` also covers: external start → pause, non-muted report → fail closed, PixlAudio stop/pause → mirror pause.
- On-device (ask Hoa before installing on the Pixel 10 Pro): run "Test Spotify sharing"; play a song in PixlAudio with EQ on → Spotify app on another device shows it playing, Friend Activity on a friend's account shows it within ~1 min; zero mirror audio on speaker, wired/BT headphones and while PixlAudio is paused; PixlAudio keeps audio focus; picking "PixlAudio" from another Spotify client stays silent and is paused; skip/seek/pause stay in sync; Friends screen shows a friend's live track and leaderboard minutes; minutes not double-counted after a recently-played sync.
- Handoff note `handoff/2026-12-09-friends-activity.md` (what changed, what CI proved, Hoa's on-device checklist, spike result, iOS divergence = not ported yet).
