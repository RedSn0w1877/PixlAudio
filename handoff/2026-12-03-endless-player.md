# Endless Listening plays in the normal player (2026-12-03)

Android, branch `endless-player` (from `everything`). Owner: delete the "weird basic" station screen with "Ask the host" and use the normal player.

- Deleted `presentation/screens/EndlessStationScreen.kt` and the `endless_station` route (`Screen.EndlessStation`, its `composable` in `AppNavigation`, its entries in MainActivity's hidden-nav and hidden-mini-player sets).
- `PlayerViewModel.openEndlessInPlayer()`: calls `startEndlessListening()` (picks a live station up and plays it, or starts a fresh one), then `expandPlayerSheet()` right away when the station already has a song, otherwise once `endless.active` and a current song are both there (15 s timeout; no seeds or casting leave the sheet alone, the start's toast says why).
- Callers: Home's Endless pill (intro seen), the intro's Start listening and Skip (mark seen, pop the intro, open the player). Long press on the pill and Settings > Endless Listening > How it works still open the intro, which now ends in the player. Ask Taizo's `start_station` tool never opened the station screen; unchanged. No deep link or notification pointed at it.
- Player's more-menu (`PlayerMenuListenRows`, song sheet opened for the playing song): new optional `onAskHostClick`, a fourth "Ask the host" row (Flower badge, sparkle) shown only while Endless is the queue's station (`rememberEndlessActive`). It closes the song sheet and opens the one host sheet (`EndlessStateHolder.openHostSheet()`), which has the chips and the mic. "Less like this" = the sheet's existing "Not for me" row (`BrainSongActions`, same `playerViewModel.notForMe`), so nothing was added for it.
- Host notes in the player (`SetNoteLine`, its Ask the host chip) and the queue header chip: unchanged.
- Dead code removed: `EndlessStateHolder.openHostSheet(chip, voice)`, `takePendingChip/Voice`, `stationTitle`; AskTaizoSheet's pending-chip effect and `startVoice` auto-mic. Added `EndlessStateHolder.isActiveNow()` (reads `StationStore.current`, not the WhileSubscribed flow).
- Strings: the "Endless Listening station" block of `strings_home_redesign.xml` removed (only `endless_on_air` kept, used by the host sheet's now-playing strip). `host_back_to_station` became `host_back_to_player` "Back to the player". New `host_player_menu_line`. No translations existed for any of them.
- Tests: no navigation or screenshot test referenced the station screen (`EndlessStationTest` tests the station logic in `data/brain`, kept).
- Not tested on a phone.
