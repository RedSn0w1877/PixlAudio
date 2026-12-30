# 2026-12-23: Spotify, Browse Spotify, Accounts and the Tidal card in the Home look

Asked for by Hoa ("redesign some things, make it look better"). Everything is uncommitted, on top of the Tidal stall fix (`2026-12-22-friends-tidal-rebuild.md`). The state before this pass is kept outside the repo in `Documents/PixlAudio-signing/restore-points/` (a patch of the tracked files against `895bad4` and an archive of the untracked ones). It contains no keys.

## Shared pieces: `components/redesign/RedesignScreenKit.kt`

| Piece | Values |
|---|---|
| `RedesignScreenHeader` | First list item, scrolls away. Status bar + 8 dp, 48 dp back button, 16 dp, two-tone title 38/40 weight 750 |
| `RedesignActionButton` | 48 dp min, 18 dp side padding, 20 dp icon, `RedesignType.Label`. Pair: 2 dp apart, 24 dp outside, 8 dp inside |
| `calmOn(content)` | The second half of a pair on a coloured card: the card's text colour at 14 %. Never `surface` there: it reads as a hole |
| `RedesignCover` | Artwork on `surfaceContainerHighest`, stand-in icon at 42 % |

`RedesignGroupedRow` got `subtitleMaxLines` (song rows use 1, 2 with large text) and says "button" to TalkBack when it can be tapped.

## Screens

- **Spotify page**: account card with import and matching in one place (no jump between states), Browse and Friends tiles, left-out playlists as one row that opens, developer tools above the playlists, Disconnect last. Disconnect now asks first: it deletes the whole import.
- **Browse Spotify**: search field that keeps its focus from Home to results, artists in shapes, numbered top songs, artist and album pages with their own hero, checks on songs that were added, stand-ins while loading, own cards for signed out, missing permission, nothing found.
- **Accounts**: one card for the one account there is. Log out asks first.
- **Tidal**: one tile that says how things stand in colour, title and one sentence; the code as letter tiles; storage as a bar. Everything under Advanced is as before.
- **Home, "Your mix" and Endless**: no shape under text at any text size; titles condense before they are cut.

## Bugs found and fixed on the way

- Browse: typing over a running search showed "Nothing found" for a search never made (`runCatching` swallowed the cancellation). Pages now have one job (`loadPage`), so a late answer can't land on the next page.
- Browse: the "reconnect" card came up for any empty answer; now only when `user-top-read` is really missing.
- Albums were read up to 50 songs; now whole (`SpotifyRepository.getAlbumTracks`).
- Tidal: the second tap of a double tap on Connect hit Cancel, which appears in the same place.

## Looking at it without a phone

`RedesignShots.kt` (test) draws any stateless screen in the real theme with painted covers. The `*RenderShotsTest` classes write to `app/build/outputs/roborazzi/redesign/`, dark, light, and 320 dp wide at font scale 1.5.

`AccountScreensWiringTest` presses the buttons of the real screens over stand-in view models (Sync, Find audio, tiles, Disconnect and Log out with their question, the Tidal double tap, storage limits, copying the code) and recreates Browse to see that "Nothing found" and the added checks survive.

## Build and checks

- Full `:app:testDebugUnitTest`: 3,396 tests, 0 failures, 3 skipped. `AccountScreensWiringTest` (9 more) was added after that run and passes. No app code changed after it.
- Release `PixelPlayer-master/builds-2026-12-23/PixlAudio-new-look-arm64.apk`, SHA-256 `49b000f9...7bba9`, certificate `0f54de63...08f5`, still versionCode 15. Contains the Tidal stall fix.
- Headless Android 17 emulator, debug build, nobody signed in: Accounts, the Spotify page, Browse, the Tidal card with a real code from Tidal (never approved), Advanced, storage limits, light, dark, text size 1.3 and landscape. No crash.

When reading a `uiautomator` dump: Compose lists a button's description and role as extra nodes at the same bounds that are never checkable or clickable. The state is on the third one, the `android.view.View` with `focusable="true"`.

- Installed on the Pixel 10 Pro on 2026-12-23 at 16:05 as an update (same hash on the phone, data kept). The process starts there and idles at 0 % CPU; no screen was opened by the agent. Before that, Android had closed older builds in the background: 12-22 09:09 (CPU while cached), 12-22 17:56 (binder traffic while cached), several times for memory. `dumpsys activity exit-info com.theveloper.pixelplay` shows whether this build still does.

**Not checked:** the signed-in Spotify, Browse and Accounts pages with a real account (only drawn and pressed in JVM tests), the keyboard under the search field, TalkBack itself, and on the Pixel: every screen, a Tidal song. The new Tidal and most of the new account texts exist in English only; the log out texts are translated.
