# Instrumental on top of the song (Sing), 2026-12-09

Branch `fix-instrumental-overlap`. Owner: "if you turn on instrumental mode it puts the instrumental version ON TOP of
the normal version".

## How Sing plays (unchanged design)

`InstrumentalCrossfadeController` runs the instrumental on a second ExoPlayer in step with the session player and
crossfades volumes: the song (main player) goes to 0, the instrumental to the song's level. Nothing is swapped in the
queue. The song is kept silent only through its `volume`, and every writer of that volume (ReplayGain, the Spatial
level lift, the engine's transitions and rebuilds, the host duck, the person's slider) goes through the session
player's `onVolumeChanged`, which asks Sing first.

## What let the song play under the instrumental

1. A write Sing took and swallowed without silencing the song again: while the preview clip hands over to the full
   instrumental (`swapClipToFull`, 300 ms) every main-volume write was treated as "a fade is running" and dropped, but
   that fade moves only the two instrumentals, so a ReplayGain/slider write then left the vocals on for good.
2. Writes Sing never heard: the engine writes the outgoing master (`cancelNext`, the overlap's error path) while the
   session listens to the incoming player. Only a player swap re-silenced it; the end of a hand-over and the rest of
   the song did not.
3. Sing switching during a next-song crossfade: the engine rewrites the outgoing player's volume every 32 ms from the
   level it read at the start, so a Sing fade on top of it ended "done" with the vocals still fading along.
4. The instrumental (a local file) kept running while a streamed song buffered (start, a seek, a stall) or was held by
   a transient focus loss: it ran seconds ahead, so every fade between them was two versions heard out of step, until
   the 4 s resync jumped it back.

## The fix (`data/service/player/InstrumentalCrossfadeController.kt`)

- One rule, `keepMainSilent`: while the instrumental is heard and no vocals fade is running, any level on the main
  player becomes the instrumental's level and the main player goes back to 0. Checked on every volume event (the swap
  included), at the end of every hand-over, on a player swap, on play-state changes, and on each resync tick (the
  backstop for writes the session listener missed).
- `fadeDrivesMain` tells the vocals fades (which write the main player every step) apart from the clip-to-full swap.
- No switch starts during a next-song overlap, and one in progress stops (vocals back) when an overlap starts. Sing
  turned off during an overlap fades only the instrumental out (`fadeOutDuringOverlap`).
- `followMain`: the instrumental plays only while the song is playing (`onMainIsPlayingChanged`, called from
  `MusicService`'s `onIsPlayingChanged`), and starts again from the song's position. Same rule Spatial audio's
  `SpatialRenditionSwap` already had.
- Test seams like `SpatialRenditionSwap`'s: `newPlayer`, `instrumentalFileFor`, `ioDispatcher`, `clock`.

## Tests

`app/src/test/.../data/service/player/InstrumentalCrossfadeControllerTest.kt` drives the controller with fake players
that deliver volume events like ExoPlayer, and counts what is heard. The regression cases (clip swap write, switch
during a crossfade, unheard write at the hand-over end / resync, buffering stream) fail on the old controller.

## Not done / for the next agent

- Not reproduced on a device; the four holes above come from reading the code and the fakes. If the owner still hears
  both, check the device for a Spatial audio render playing on `SpatialRenditionSwap`'s player at the same time (logcat
  tags `InstrumentalCrossfade`, `SpatialPlayback`).
