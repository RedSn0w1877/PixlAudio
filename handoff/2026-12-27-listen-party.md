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
  that differs per phone and is measured on the first start, then made up for. Differences under 90 ms are walked off with up to
  1.2 % of speed (speed and pitch together); larger ones are a new start, each one later than the last. A start that is slow is waited
  for and never begun again on the way.
- Sync details on the guest's screen (`SyncDetails`, the iPhone writes the same lines): difference, how well the host's clock is known,
  pings, music ready, starts, gaps and the last 40 things the rules did, with a button that copies them. **Ask for this text first when
  a party misbehaves.**
- `PartySongs`: one download per song (current and next) into `cacheDir/listen-party`, read by all guests while it grows, gone with
  the party.
- A reconnecting guest keeps its token, so what its player is loading goes on.

## The first real party (Dec 28)

A Pixel 10 Pro hosted, an iPhone 16 Pro joined, both on their speakers: "90 % of the time catching up, and when it works it stutters".
The simulations had passed because their player was too good. `RealRoom` has what a real one does: pings that wait for a sleeping radio
in one direction only, position reports that wander after a start, a seek that empties the buffer and takes seconds, a dropout at each
change of speed. The rules of that build (`4d6e98c`) and the new ones in the same room, three minutes, 6 seeds each:

| guest's player | rules before | rules now |
| --- | --- | --- |
| seek takes 3 to 6 s | never heard: 69 to 72 starts | heard 99 to 100 %, 2 starts |
| seek takes 1.9 to 4.5 s | 1 to 12 starts, 3 to 22 dropouts, heard 87 to 99 % | like the row above |
| ExoPlayer-like | 5 to 34 changes of speed, up to 8 starts | at most 2 changes of speed, 1 to 4 starts |

So: a start was given up after 2.5 s and begun again, which threw away what it had fetched; and speed was changed up to twice a second.
The causes are in the rules both apps share, but an iPhone guest was hit hardest, because AVPlayer needs seconds for a jump on a song it is
still fetching: on an iPhone simulator the first jump on a FLAC arriving at 900 kB/s took 7.2 s to sound, and each later one was 0.2 to
0.55 s of silence. It has a player of its own now (iOS handoff). Nobody measured the phones themselves.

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
- AAC in a constant way: a file that does not say how much of its beginning is encoder padding is cut by 2112 samples (48 ms) by AVFoundation
  and, as far as we know, not by ExoPlayer. An iPhone and an Android phone could be apart by that on such a song; the slider fixes it.
  FLAC and Opus are not affected.
- Finding each other: some routers and guest networks keep phones apart. The code does not need Bonjour, but it needs the same network.
- Long parties with the screen off, a phone call, a weak Wi-Fi.

## Known limits

- Guests hear the song itself, not the host's Sing or Spatial audio version, equalizer or volume.
- A VPN on a guest that captures the local network hides the host.
- Overlap with open pull requests: #85 (`playback-reliability`) and #89 (`friends-polish-spatial-hrtf`) were not merged when this
  branch was cut.
