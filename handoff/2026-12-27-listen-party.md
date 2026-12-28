# Listen Party on Android

Branch `redsn0w/listen-party-yt5kbf`, here and in the iOS repo, from `main`. The contract is `docs/listen-party-spec.md` (the same
file in both; change both or neither).

## What it does

One phone hosts and plays as always. Up to three more on the same Wi-Fi hear the same song at the same moment. Ways in: the player's
menu, Listen Party; Settings, Listen Party (works with nothing playing). A guest picks the party from the list and the host says Let
in, or scans the host's code and is in at once. Only the host needs a source for the music.

## How it hangs together

- `:listenparty`: the rules and the java.net sockets. Host: one TCP port for control lines and the songs. Guest: pings, clock, state.
- `ListenPartyController`: a 10 Hz loop on the main thread. Host: reads the deck, `AnchorTracker` decides when a line is worth
  sending. Guest: `SyncController` says load, start, pause or speed; `ExoPartySound` does it.
- A start is timed: seek to where the party will be 300 ms from now, `play()` at that moment. How late the sound comes out after
  that differs per phone and is measured on the first start, then made up for. Differences under 60 ms are walked off with up to
  1.5 % of speed (speed and pitch together); larger ones are a new start.
- `PartySongs`: one download per song (current and next) into `cacheDir/listen-party`, read by all guests while it grows, gone with
  the party.
- A reconnecting guest keeps its token, so what its player is loading goes on.

## Tested without phones

- `:listenparty:test`: the goldens shared with iOS; simulated phones with unknown start delays and drifting clocks; a real party
  over loopback, a cut connection included.
- `ListenPartyControllerTest`: whole controllers against each other over real sockets in real time (join mid-song, pause, seek,
  skip, four phones, a fifth turned away, removed, denied, held, own music, the end). `PartySongsTest`: broken downloads.
- `ListenPartyScreenTest`: the screen in each state and its buttons.

## Needs phones

- How tight it is in a room. The players' own idea of their position is all the software has; a phone's speaker path beyond that is
  what the timing slider is for.
- Bluetooth speakers and headphones (late by 100 to 300 ms, and not all say so).
- Android and iPhone mixed: AAC and Opus delay handling differs per decoder; a constant offset is possible and the slider fixes it.
- Finding each other: some routers and guest networks keep phones apart. The code does not need Bonjour, but it needs the same network.
- Long parties with the screen off, a phone call, a weak Wi-Fi.

## Known limits

- Guests hear the song itself, not the host's Sing or Spatial audio version, equalizer or volume.
- A VPN on a guest that captures the local network hides the host.
- Overlap with open pull requests: #85 (`playback-reliability`) and #89 (`friends-polish-spatial-hrtf`) were not merged when this
  branch was cut.
