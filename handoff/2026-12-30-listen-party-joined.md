# 2026-12-30: Listen Party joined with the friends branch

Branch `friends-and-listen-party` = `friends-polish-spatial-hrtf` (7c808424) + `redsn0w/listen-party-yt5kbf` (59fb1c22).
Until this branch, no build had both the Friends and Tidal work and Listen Party.

## What was changed beyond the plain merge

- `DualPlayerEngine.kt`, `MainActivity.kt`: both sides kept. Audio offload is off while this phone hosts a party (`!partyHosting`).
- `CloudStreamProxy.kt`: new purpose `PROXY_PURPOSE_PARTY = "party"` for requests made by a party.
- `SpotifyStreamProxy.kt`: a party request never starts a new source, it only uses what is already there.
- `AndroidPartyParts.kt`: a Tidal song arrives in pieces; `songFromPieces()` turns them into one FLAC file through `FlacInMp4`, so guests get a normal file.
- `SongFromPiecesTest.kt`: test for that.
- `.gitattributes`: the files in `listenparty-golden/` keep LF line ends. With CRLF the golden test fails on Windows.
- `.gitignore`: `listenparty/build/`.

## Checked

- All unit tests of the app and `:listenparty`: 3,613 counted, 4 skipped, 0 failed.
- Release build for arm64 and armv7 on the PC: signed with the permanent key, aligned, signing password not inside.

## Not checked

- Not installed on a phone yet, and no party has been played with this build (Android to Android, or Android to iPhone).
- The new look (player, Home, artist pages) is not in here; it is still being drawn.
