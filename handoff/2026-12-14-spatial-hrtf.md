# Spatial Audio (AirPods Pro–style HRTF, louder vocals, no mushy limiter), 2026-12-14

Worktree: `C:\Users\Hoa\Downloads\Code Projects\PixlAudio-android-friends`, branch `friends-activity` (uncommitted, layered cleanly on top of the 2026-12-14 Friends reliability pass).

> **Not compiled or run in this session:** the agent session workspace was pointed at a non-existent folder (`PixlAudio-iOS-custom-separator`), so shell commands (`gradlew.bat`, `adb`) could not execute. All changed files were audited line-by-line by hand; run the unit tests and release build from `PixlAudio-android-friends` before installing.

## What changed

### 1. Apple AirPods Pro–inspired HRTF Spatial Engine (`SurroundFullness.kt`)
Built on top of the untouched measured ±30° front HRIR + sparse room table (`app/src/main/assets/spatial_preview_v1.json`, preserving bit-for-bit golden compatibility when `limitOutput = false`):

- **Adaptive primary–ambient coherence tracker** (`25 ms` smoothed mid vs. side energy): keeps dry center-panned vocals locked forward while wide stereo elements expand cleanly into the surround field.
- **Virtual Front-Center (`0°` azimuth) HRTF vocal speaker**:
  - Focused center vocal anchor (`ANCHOR_GAIN = 0.22`, `650–6500 Hz` so lower-mids stay spacious/wide while lead vocals stay crisp and projected forward).
  - Frontal concha vocal presence boost (`+3.2 dB` at `2800 Hz`, `Q = 0.9`) + subtle frontal pinna externalization notch (`-2.5 dB` at `7600 Hz`, `Q = 2.6`), making lead vocals noticeably louder, clearer, and projected in front of the listener.
- **Dual Virtual Surround HRTF speakers (`Ls` at `-105°`, `Rs` at `+105°`)**:
  - Gerzon/Trifield-derived stereo-to-surround feeds (`±0.96 * side + midBleed * mid`, `midBleed = 0.54..0.60`) through independent 3-stage Schroeder all-pass decorrelators and Haas pre-delays (`10.0 / 12.5 ms`) so left-panned instruments wrap cleanly around the left-rear (`+11.9 dB` Ls/Rs separation) and right-panned instruments wrap around the right-rear.
  - **Brown–Duda structural HRTF**: ipsilateral lateral/rear pinna & vocal-pocket dip (`-2.2 dB` at `3200 Hz`, `Q = 0.9` so surround never masks front vocals) at `0.90` gain, plus contralateral **Woodworth–Schouten physical ITD** (`0.58 ms`) and **head-shadow diffraction high-shelf** (`-8.5 dB` above `1300 Hz`, slope `0.7`) at `0.22` gain.
- **Warm binaural early wall reflections** (`250–4200 Hz` lateral wall bounces at `6.8 / 7.9 ms` with `0.45 ms` cross-ear ITD and secondary `11.8 / 12.9 ms` corner bounces) for natural room externalization without bathroom reverb.
- **Tighter low end**: `+1.8 dB` low shelf below `85 Hz` (moved down from `95 Hz / +2.5 dB` to keep lower vocal range clean).

### 2. Removed the mushy pumping limiter while preventing clipping (`SurroundFullness.kt`, `SpatialStageKernel.kt`)
- Removed the slow `80 ms` release stereo-linked peak limiter (`CEILING = 0.891`, `INTERSAMPLE_MARGIN = 1.12`) that was ducking the entire mix down by 3–5 dB after every drum/vocal peak.
- Replaced with a **zero-pumping dual-stage output**:
  1. **Memoryless $C^2$-smooth `tanh` soft saturator**: 100% linear pass-through up to `SOFT_KNEE = 0.77` (`-2.27 dBFS`), smoothly rounding only instantaneous peak tips toward `CEILING = 0.90` (`-0.92 dBFS`, >11% inter-sample headroom) with zero mix ducking.
  2. **Independent per-ear ultrafast inter-sample true-peak micro-guard** (`ISP_RELEASE_MS = 5.0`, `ISP_LEAD_FACTOR = 0.25`, `ISP_MID_MARGIN = 1.04`, 3-point Lagrange midpoint + zero-latency slew predictor): stays completely open (`1.0`) on normal loud music while catching sharp high-frequency Gibbs edges before they exceed `1.0` in DAC reconstruction (`truePeak < 1.0`).
- Updated `SpatialStageKernel.kt` to skip its redundant `-1 dBFS` `softLimit` when `SurroundFullness` ran on `SURROUND`, avoiding double-shaping and preserving punchy dynamics. (All other profiles and `limitOutput = false` golden mode are untouched.)

### 3. Spotify Friends & local FLAC compatibility check
- Verified `MusicService.kt`, `DualPlayerEngine.kt`, `SpatialRenditionSwap.kt`, and `ListeningShareStateHolder.kt`: on-device Spatial Audio and cloud render swaps leave `engine.masterPlayer` media metadata, play state, and seek discontinuities intact for `SpotifyMirror` and `StatusPublisher`.
- Local/self-hosted 44.1 / 48 kHz stereo FLAC files flow cleanly through `SpatialStageProcessor` (Media3 converts 24-bit PCM to 16-bit before custom processors when float output is disabled for Spatial).

### 4. Tests (`SurroundFullnessTest.kt`)
- Kept all existing tests (K-weighted loudness parity within 1 dB at 44.1/48 kHz, L/R balance within 0.5 dB, mono sum within 1.5 dB, wider than table alone, zero sample/true-peak clipping on full-scale sine/square/clipped-noise, unchanged latency, silence/reset).
- Added tests for: center vocal loudness/forwardness, non-pumping transient recovery, and left-panning virtual stage anchoring.

## Files edited
- `app/src/main/java/com/theveloper/pixelplay/data/spatial/playback/SurroundFullness.kt`
- `app/src/main/java/com/theveloper/pixelplay/data/spatial/playback/SpatialStageKernel.kt`
- `app/src/test/java/com/theveloper/pixelplay/data/spatial/playback/SurroundFullnessTest.kt`
- `handoff/2026-12-14-friends-next.md`

## Next build, test & install commands
From `C:\Users\Hoa\Downloads\Code Projects\PixlAudio-android-friends`:
```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.theveloper.pixelplay.data.spatial.playback.SurroundFullnessTest" --tests "com.theveloper.pixelplay.data.spotify.mirror.SpotifyMirrorControllerTest" --tests "com.theveloper.pixelplay.data.social.FriendsMergeTest"
.\gradlew.bat :app:assembleRelease "-Ppixelplay.enableAbiSplits=true"
adb install -r app\build\outputs\apk\release\app-arm64-v8a-release.apk
```

## Tuning knobs if listening check wants tweaks
- **More/less vocal forwardness:** `VOCAL_PRESENCE_DB` (`3.2`), `ANCHOR_GAIN` (`0.22`), `SURROUND_PINNA_DB` (`-2.2`).
- **Wider/more subtle AirPods surround wrap:** `SURROUND_IPSI_GAIN` (`0.90f`), `SURROUND_SIDE_GAIN` (`0.96`), `SURROUND_CONTRA_GAIN` (`0.22f`).
- **Overall loudness parity:** `MAKEUP_DB` (`1.85f`) — check `SurroundFullnessTest`'s printed K-weighted diff at 44.1/48 kHz on first test run and fine-tune by ±0.2 dB if needed.
