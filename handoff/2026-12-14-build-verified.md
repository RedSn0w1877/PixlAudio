# 2026-12-14 — Build & unit test verification complete (Friends + Spatial HRTF)

Continues `handoff/2026-12-14-build-and-verify.md`. All changes from the 2026-12-14 sessions (based on `origin/main` `c08a23e`, merged PR #86) now compile cleanly, pass the full JVM unit test suite, build into signed release split APKs, are installed on Hoa's Pixel 10 Pro, and are committed and pushed on branch `friends-polish-spatial-hrtf`.

---

## 1. Fixes made during compile & test verification

1. **`app/src/main/java/com/theveloper/pixelplay/presentation/social/FriendsHome.kt`** (lines 268, 332, 360)
   - Fixed 4 Kotlin Compose compiler errors (`COMPOSABLE_INVOCATION`): `MaterialShapes.*.toShape()` in Material 3 `1.5.0-alpha22` is itself a `@Composable` function (which caches internally), so wrapping it inside `remember { ... }` failed to compile.
   - Replaced `remember { MaterialShapes.*.toShape() }` with direct `.toShape()` calls matching `MixPage.kt` and `EndlessIntroScreen.kt`.
2. **`app/src/main/java/com/theveloper/pixelplay/data/spatial/playback/SurroundFullness.kt`** (lines 479–481)
   - `SurroundFullnessTest > full-scale input never clips` initially failed on `clipped noise at 44100 Hz` with 4× windowed-sinc true peak `1.0095` (0.08 dB over 1.0).
   - Lowered `CEILING` from `0.90f` to `0.88f` (`-1.11 dBFS`) and raised `ISP_LEAD_FACTOR` from `0.25f` to `0.30f`.
   - `SOFT_KNEE` (`0.77f`) and `MAKEUP_DB` (`1.85f`) are unchanged, so normal music loudness and zero-pumping guard transparency (`limiterGain >= 0.999f` on clean loud 1 kHz audio) are unaffected.

---

## 2. Verified (and how)

Ran with Android Studio's JBR JDK 21 (`C:\Program Files\Android\Android Studio\jbr`) and local SDK (`C:\Users\Hoa\AppData\Local\Android\Sdk`):

1. **Targeted Spatial + Mirror + Friends unit tests (`--info`)** — **59/59 passed**
   - `SurroundFullnessTest`, `SpatialStageGoldenTest`, `SpatialStageProcessorTest`, `SpotifyMirrorControllerTest`, `SilenceWatchTest`, `FriendsMergeTest`, `SpotifyBuddyTest`, `WebPlayerSecretsTest`.
   - Printed Surround K-weighted loudness vs. stereo (all within `±0.5 dB`):
     - `44100 Hz`: correlated `+0.19 dB`, uncorrelated `+0.47 dB`, mono `+0.07 dB`
     - `48000 Hz`: correlated `+0.16 dB`, uncorrelated `+0.40 dB`, mono `+0.06 dB`
2. **Full unit test suite** (`.\gradlew.bat :app:testDebugUnitTest`) — **PASS**
   - `3,015` tests across `379` suites: **0 failures, 0 errors, 3 skipped**.
3. **Signed release split APKs** (`.\gradlew.bat :app:assembleRelease "-Ppixelplay.enableAbiSplits=true"`) — **PASS**
   - Version `0.7.6-beta4` (`versionCode 15`, `com.theveloper.pixelplay`), R8 shrinking + baseline profiles included.
   - Outputs in `app/build/outputs/apk/release/`:
     - `app-arm64-v8a-release.apk` (159,336,040 bytes / ~152.0 MB) — verified V2 signature (`CN=PixlAudio, OU=Dev, O=PixlAudio, C=US`) via `apksigner verify`.
     - `app-armeabi-v7a-release.apk` (146,671,241 bytes / ~139.9 MB).

4. **Installed on Pixel 10 Pro (`59240DLCH004G6`)** — **PASS**
   - `adb -s 59240DLCH004G6 install -r app\build\outputs\apk\release\app-arm64-v8a-release.apk` → `Success` (kept user data).

---

## 3. Not yet verified

- **On-device manual checklist on Pixel 10 Pro** (now installed, ready for Hoa to try):
  1. Home **Friends** section + full Friends screen visual check (spacing, truncation, album-art theme colors, empty/not-connected tiles).
  2. Developer Mode → Spotify page → **Test friend feed** + **See friends' Spotify** login (`sp_dc` capture, token source, `client-token`, `buddylist`).
  3. Developer Mode → **Test Spotify sharing** + live **Show what I play on Spotify** listening check (100% silent on speaker/wired/Bluetooth, no ducking/pausing, friend activity sync across skips/seeks/pauses/screen-off, no weekly minute double-counting).
  4. **Spatial Surround** listening check (forward center vocals, wide wrap, no mushy pumping or clipping across vocal/bass tracks and local FLAC).
- **`:wear:assembleDebug`** was not run in this pass (no Wear changes in the diff).

---

## 4. Exact next step

Run through the on-device checklist above on the Pixel 10 Pro, then review/merge the follow-up PR from `friends-polish-spatial-hrtf` into `main` when happy with the phone test.
