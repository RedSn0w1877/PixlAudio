# 2026-12-09 Android: fewer playback errors, and a recorder that logs them right

Branch `playback-reliability` (worktree `PixlAudio-android-reliability`), from `main` @ 3c67b63 (PR #82 fetch-speed).
Brief: 17 % of the owner's real plays ended in a playback error; find the pattern, fix the causes, fix `pServedQ`.

## What the owner's export says (aggregates only; the file stays local, never committed)

`builds/owner-export-2026-12-09/play-events.jsonl`: 383 rows, 318 live plays (Nov 21 to Dec 9).

| | |
|---|---|
| live plays ending `error` | 53 of 318 (17 %) |
| flagged never audible | 79 (46 of them are the errors; 20 `pickedOther`, 7 `prev`, 6 `next`) |
| errors that never made a sound | 46 of 53; 7 failed mid-song (18 to 183 s in) |
| errors by start reason | tap 43, prev 5, next 3, restore 1, autoAdvance 1 |
| errors by route | **speaker 36 of 78 plays (46 %)**, Bluetooth 17 of 240 (7 %) |
| errors by source key | spread evenly: Spotify id 18, YouTube id 18, name key 17; offline flag never set |
| errors in runs | 7 single errors, 3 pairs, then runs of 4, 7, 13 and 16 in a row |
| what follows an error | a tap after more than 2 minutes, 36 of 53 times; only 1 automatic next play |
| errors by day | 11-21: 21, 11-25: 6, 11-27: 13, 11-28: 5 of 5, 12-05: 4, 12-07: 2; since 12-02: 6 of 71 plays |

The pattern: not random songs, but **windows where every play fails**. 11-21 from 01:44 UTC (20:44 local): a song
dies 114 s in, then 13 taps over 8 hours each fail without a sound. 11-27 18:14 UTC: a song dies 34 s in on
Bluetooth, then every tap on the speaker fails, through an app restart (11-28 `restore` fails too), until 11-30.
All sources fail alike in those windows, so it is the shared part of the chain (YouTube resolve or the local audio
server), not matching. Nearly all on the speaker route, i.e. at home rather than in the car: consistent with the home
network's IP being behind YouTube's bot check ("Sign in to confirm you're not a bot", LOGIN_REQUIRED for every
anonymous client) and with the process keeping one visitorData for its whole life. After a failure the player
stopped (one automatic skip in 53), so the listener tapped again later.

Recorder bugs found on the way (they make the numbers above approximate):
- **The error mark was spent by the wrong call.** `brainPendingErrorEnd` was one flag, consumed by the next end
  reason the service computed, and it computes one on every player event, also for the same song (the IDLE state
  right after the error). A failed play that stopped was then logged as `pickedOther`/`next` when the listener moved
  on (the 20 never-audible `pickedOther` rows are likely errors), and a song saved by the mid-song retry was logged
  as an error. Now `PlayErrorMarker`: the mark belongs to the failed media id, is spent only when that play ends, and is
  taken back when the song is heard again.
- **`pServedQ` was never written.** `StationPlanner.Pick.pQ` (scorer probability x 10,000) existed but no caller passed
  it on. It now rides like `servedX`: `BrainItemTag.pServedQ` / extra `brain.pq` / `PlaybackQueueItemSnapshot.brainPServedQ`,
  filled by autoplay and stations, Home rows (`StoredHomeItem.pq`), mixes (`StoredMixItem.pq`), the Home plan
  (`PlanItem.pq`) and the assistant (`AssistantPickData.pServedQ`).
- **A play cut off by a process death lost its ranking facts**: the open-play record kept `servedX` but not `modelVersion`,
  the control flag, the explore flag. It keeps them now (`ctrl`, `model`, `explore`, `pq`).
- `modelVersion` always 0: **correct**. 0 is the prior, 1 the learned weights, and `BrainEngine.rankingChoice` returns 1
  only once the gate has `useLearned` on, which it has not for this listener yet.
- `otherAids` always empty: **a real gap, not fixed here** (identity change, needs its own batch and the iOS port).
  Spotify rows store the artist list joined with ", " (`SpotifyRepository`, line ~1302) but the unified library splits
  only on ";" (`UserPreferencesRepository.DEFAULT_ARTIST_DELIMITERS`), so a featured track has ONE artist "A, B":
  `primaryAid` is the joined name and `otherAids` is empty. Fixing it changes `primaryArtistName` brain-wide (and the
  name key of YouTube-import rows, which would mint new rids), so it wants a deliberate migration, ideally keeping
  Spotify's artist array on the row.

## What changed

| Fix | Where |
|---|---|
| A streamed song that fails at its start is tried once more with a fresh stream (its cached URL and spare dropped; the audio server checked) before skipping, unless songs have just been failing one after another (then it skips at once, so a dead network doesn't double the wait). This also covers the first song of a tap failing before its queue was attached (no "next", so it used to stop) | `PlaybackErrorSkipPolicy.RETRY_FRESH` (`PlayerTransport.kt`), `MusicService.recoverFromPlaybackError` |
| The mid-song retry also drops the cached URL (a lapsed or network-bound URL resolves afresh) | same |
| Every client said LOGIN_REQUIRED: drop the process's visitorData, fetch a new one, run the clients once more (at most once a minute) | `ChainedYouTubeStreamResolver.resolveStream`, `isBotWall`, `InnerTubeClient.refreshAnonymousIdentity`, `PixelPlayPoTokenProvider.dropAnonymousVisitorData` |
| The audio server published a port nothing answered on: started again (every song failed with "connection refused" until the app restarted) | `CloudStreamProxy.restartIfUnresponsive`, called by the retry |
| An item baked with an earlier server's loopback address (restored queue, crossfade deck, watch) resolves again for the running server | `DualPlayerEngine.reresolveStaleLoopback` |
| A retry is silent (no toast), and a pick of the engine is only marked failed when its retry also failed | `MusicService.onPlayerError` |
| Error marks only the failed play; a recovered song is not an error | `PlayErrorMarker`, `ListeningStatsTracker.openPlaySongId` |
| `pServedQ`, and the killed-play ranking facts | see above |
| Recovery log: per path "saved x of y" plus the last 12 events, no titles or ids; shown in Test playback ("Songs the app saved") and in its copied text | `data/diagnostics/PlaybackRecoveryLog`, `PlaybackDiagnosticsReport.recoveries`, `SpotifyDashboardScreen` |
| The proxy's own URL refresh after a 4xx/5xx and the re-match of an unplayable video report to the same log | `CloudStreamProxy.fetch`, `SpotifyStreamProxy.resolveViaYouTube` |

Invariants kept: VISIONOS first, cookies only where `supportsCookies`, a fresh visitorData on every player call (now
also a NEW one after the bot check), `@YouTubeOkHttpClient` for everything YouTube. No Room change, no new
PlayerViewModel field.

## Live harness

`app/src/test/.../data/spotify/StreamReliabilityLiveCheck.kt` (off unless `PIXL_LIVE_FETCH=1`), same set-up as
`StreamFetchLiveCheck`: 30 songs through the real proxy, whole file plus a seek; a stale visitorData; lapsed URLs.

    PIXL_LIVE_FETCH=1 ./gradlew :app:testDebugUnitTest --tests "*StreamReliabilityLiveCheck"

Same PC, same harness, on main's resolver (before) and this branch (after), 2026-12-09:

| Pass | Before | After |
|---|---|---|
| Clean: 30 songs, whole file (Pro) | 2 of 30 fail (HTTP 503) | 2 of 30 fail (the same two) |
| Clean: seek to the middle | 28 of 28 ok, median 55 ms | 28 of 28 ok, median 68 ms |
| **Stale visitorData, 10 taps** | **10 of 10 fail** (the "every song fails until restart" state) | **0 of 10 fail**: the first tap pays one refresh (921 ms), the rest 229-354 ms |
| Lapsed / network-bound URL, 8 taps | 0 of 8 fail (the proxy's own refresh), median 260 ms | 0 of 8, median 285 ms |

What the clients answered with the refused identity: VISIONOS and TVHTML5 `LOGIN_REQUIRED, Sign in to confirm you're
not a bot`, IOS `OK` with no usable format, WEB_REMIX `UNPLAYABLE, The page needs to be reloaded`; after the new
visitorData VISIONOS answered itag 251 at once. (Checked by hand too: VISIONOS answers HTTP 200 + LOGIN_REQUIRED to no
visitorData, a malformed one, or a fresh one with half of it changed, and OK with 25 formats to the fresh one.)

The two clean failures are matching misses, not playback: "Clair de Lune" (Claude Debussy) and "Motion Sickness"
(Phoebe Bridgers) got no match, so the proxy answered 503 both times. Worth a look in `TrackMatcher` (classical
credits, and why Motion Sickness misses).

Not reproducible on a PC: the fresh retry at a song's start, the error mark, the audio-server restart and the stale
loopback address live in the service and the engine; they are covered by the unit tests below and by the recovery log
on the phone.

## Tests (fakes)

`PlaybackErrorSkipPolicyTest` (fresh retry, no retry while songs keep failing, local files), `PlayErrorMarkerTest`,
`PlaybackRecoveryLogTest`, `StreamResolverPlayabilityTest` (bot wall, identity refreshed once and the chain runs again,
a dead video doesn't cost an identity, the throttle), `BrainEventRecorderTest` (pServedQ, killed play keeps its facts).

## For the iOS port (PixlNet / PixlCore)

- Keep the anonymous visitorData per process, but replace it when every client answers LOGIN_REQUIRED, then run the
  clients once more; at most once a minute.
- Player error at the start of a streamed song: one retry with the cached URL dropped, unless songs have been failing
  within the last minute; then skip as before. Mid-song: retry in place with the URL dropped.
- The event log's error end must belong to the failed item, spent only when that play ends, taken back when the item is
  heard after a retry.
- Carry `pServedQ` (scorer p x 10,000) with each served pick into the event; keep model/control/explore/pq in the
  open-play record.
- A recovery log with the same paths in the Test playback sheet.

## Not verified / leads

- On the phone: whether the windows really are LOGIN_REQUIRED at home. The next export after this build plus the Test
  playback sheet ("Songs the app saved", and the chain test's attempts) will say which path ran and whether it saved
  the song. If it is the home IP, a new identity will not get past it: the routes that would are a signed-in client
  with a PoToken (WEB_REMIX via the WebView) or a source that isn't YouTube (the FLAC source now needs a session).
- `otherAids` (above).
- The two matching misses above.
