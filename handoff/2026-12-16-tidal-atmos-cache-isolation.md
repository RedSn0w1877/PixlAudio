# 2026-12-16 — WebM Cache Isolation, Authenticated Tidal Atmos/Hi-Res Adapter & Hardware Dolby Atmos Spatial Bypass

Branch: `friends-polish-spatial-hrtf`

## Summary of Changes

### 1. WebM-in-Lossless-Cache Leak Fix (FLAC + Atmos Allowlist)
- **`app/src/main/java/com/theveloper/pixelplay/data/cache/LosslessStreamCache.kt`**:
  - `LosslessRoutingDataSource` opens each cache-miss upstream socket once (`PreOpenedDataSource`), checks response `Content-Type` and `X-PixlAudio-Lossless`, and only writes into `lossless_stream_cache` when verified lossless (`audio/flac`, `application/dash+xml`, verified DASH/fMP4 FLAC) or native Dolby Atmos (`audio/eac3-joc`, `audio/eac3`, `audio/ac4`, or verified Atmos fMP4).
  - YouTube `.webm`/`.m4a` fallback streams (`X-PixlAudio-Lossless: 0` or lossy MIME types) stream directly without writing any bytes to `lossless_stream_cache` and without reopening upstream.
  - Startup `purgeNonLosslessCachedEntries` purges any pre-existing WebM/EBML spans while preserving FLAC, E-AC-3, AC-4, fMP4 (`ftyp`/`styp`/`moof`), and MPD XML entries.
- **`app/src/main/java/com/theveloper/pixelplay/data/spotify/SpotifyStreamProxy.kt`**:
  - Emits `X-PixlAudio-Lossless: 1` for verified lossless and Dolby Atmos streams (including Atmos-in-MP4 BTS and DASH MPD) and `0` for YouTube fallbacks.
  - Preserves container MIME (`audio/mp4`) for MP4-wrapped Atmos so Media3's `Mp4Extractor` works cleanly, while tracking canonical inner codec MIME (`audio/eac3-joc` / `audio/ac4` / `audio/flac`) via `activeStreamCodecFor(spotifyId)`.
- **`app/src/main/java/com/theveloper/pixelplay/data/spotiflac/AudioFileFacts.kt`** & **`CloudStreamSecurity.kt`**:
  - Added raw E-AC-3 (`0x0B 0x77`) and AC-4 (`0xAC 0x40`/`0xAC 0x41`) signature detection and `application/dash+xml` allowlist support.

### 2. Authenticated `TidalCatalogAdapter` & First-Boot Token Management
- **`app/src/main/java/com/theveloper/pixelplay/data/lossless/LosslessStreamResolver.kt`** & **`RemoteLosslessCatalogSettings.kt`**:
  - Added pre-populated first-boot Tidal OAuth bootstrap defaults (`TidalCredentials.DEFAULT_BOOTSTRAP`, redacted in `toString()`, encrypted on first load into Android Keystore-backed `EncryptedSharedPreferences` excluded from backups).
  - User edits and **Clear** in **Settings › Playback › Lossless Streaming** set `tidal_user_modified = true` so cleared credentials remain cleared across restarts.
  - Settings UI includes editable Tidal OAuth fields (`access_token`, `refresh_token`, `client_id`, `country_code`) and **Custom HiFi / Bridge Endpoint URL (optional)**.
- **`app/src/main/java/com/theveloper/pixelplay/data/lossless/KtorOnDeviceLosslessResolver.kt`**:
  - `TidalCatalogAdapter` matches tracks by ISRC first (falling back to `Artist + Title` + duration match) and prioritizes **`DOLBY_ATMOS`** (including dual-edition Atmos track selection + `&immersiveaudio=true`), falling back cleanly to **`HI_RES_LOSSLESS`** and **`LOSSLESS`** FLAC across both direct BTS JSON (`application/vnd.tidal.bts`) and DASH MPD (`application/dash+xml`) manifests while rejecting lossy AAC (`mp4a`) downgrades.
  - Implemented mutex-guarded automatic token refresh via `POST https://auth.tidal.com/v1/oauth2/token` (`grant_type=refresh_token`, `client_id`, `refresh_token`) **proactively before JWT `exp` expiry** (2-minute margin) as well as reactively on HTTP `401`, immediately persisting any rotated `refresh_token` synchronously via `.commit()`.

### 3. Hardware Dolby Atmos vs. Custom Stereo Spatial DSP Bypass
- **`app/src/main/java/com/theveloper/pixelplay/data/service/player/DolbyAtmosRoutingPolicy.kt`**:
  - Pure, testable routing policy detecting `MimeTypes.AUDIO_E_AC3_JOC` (`audio/eac3-joc`) and `MimeTypes.AUDIO_AC4` (`audio/ac4`) and checking hardware/vendor decoder availability via `MediaCodecUtil` + `AudioDecoderPolicy.isLikelyHardwareDecoder`.
- **`app/src/main/java/com/theveloper/pixelplay/data/service/player/DualPlayerEngine.kt`**, **`SurroundDownmixProcessor.kt`**, **`SpatialStage.kt`**, & **`SpatialStageProcessor.kt`**:
  - When playing native Dolby Atmos with a hardware decoder available, bypasses custom stereo HRTF (`SpatialStageProcessor` bit-exact zero-delay pass-through) and `SurroundDownmixProcessor`, and permits audio offload/passthrough even when a Spatial profile is selected so Android's built-in Atmos renderer plays unmodified.
  - Standard stereo FLAC/PCM streams (and Atmos without a hardware decoder) continue routing decoded PCM frames through PixlAudio's custom spatial audio / HRTF pipeline unchanged.

## Verification
- Full unit test suite: `.\gradlew.bat testDebugUnitTest :app:assembleDebug --no-daemon` -> **BUILD SUCCESSFUL** (**3,041 tests, 0 failures, 0 errors**).
  - New/updated tests:
    - `LosslessStreamCacheTest` (WebM/M4A isolation + FLAC/DASH/E-AC-3 JOC/AC-4 caching + magic bytes)
    - `RemoteLosslessCatalogTest` (Tidal `DOLBY_ATMOS` → `HI_RES_LOSSLESS` → `LOSSLESS` priority, BTS + DASH MPD parsing, proactive pre-expiry JWT refresh & 401 refresh with `refresh_token` rotation persistence)
    - `RemoteLosslessCatalogSettingsTest` (first-boot seeding, rotated `refresh_token` persistence across restarts, and Clear staying cleared)
    - `DolbyAtmosSpatialBypassTest` (Atmos + HW decoder bypasses `SpatialStageProcessor` bit-for-bit & bypasses `SurroundDownmixProcessor`, while stereo FLAC & SW-only Atmos stay on custom HRTF)
- Debug APK assembled at `app/build/outputs/apk/debug/app-arm64-v8a-debug.apk`.
- Follow-up update:
  - Added redacted HTTP error logging and `x-tidal-token` header to `TidalCatalogAdapter`.
  - Updated `TidalCredentials.DEFAULT_BOOTSTRAP` to `r_usr`-scoped credentials (`clientId` updated) and added a one-time bootstrap version migration (`CURRENT_TIDAL_BOOTSTRAP_VERSION = 2`) in `RemoteLosslessCatalogSettings` so existing installs automatically upgrade from the legacy un-scoped default while preserving explicit user edits/clears and rotated refresh tokens.
  - Re-ran full `.\gradlew.bat testDebugUnitTest :app:assembleDebug --no-daemon` -> **BUILD SUCCESSFUL** (3,042 tests, 0 failures, 0 errors).
  - Installed onto Pixel 10 Pro (serial left out) via `adb install -r` -> `Success`.
- Regression fix after live device testing:
  - Fixed `TidalCatalogAdapter.isSafeAudioUrl` (now strictly enforces `allowedHostSuffixes` instead of accepting arbitrary `https://` hosts like `googlevideo.com`), tightened `KtorOnDeviceLosslessResolver.isVerifiedStreamUrl` to only trust `verifiedUrls`, and guarded `SpotifyStreamProxy.isLosslessUrl` via `identityByUrl` so YouTube streams can never be misclassified as lossless (fixing 3x parallel-chunk 403s on `googlevideo.com`).
  - Reordered `SpotifyStreamProxy.onUpstreamFailure` to call `markStreamRefused` before `invalidate` so `MonochromeCatalogAdapter` enters its 30-minute cooldown immediately on the first `401`/`403`.
  - Added optional encrypted `clientSecret` support (plus Basic auth / `client_secret` form param on `/v1/oauth2/token`, refresh error-body logging, and `400`/`401`/`403` auth cooldown) for confidential Tidal OAuth clients.
  - Verified with regression tests (`RemoteLosslessCatalogTest`, `RemoteLosslessCatalogSettingsTest`, `LosslessStreamCacheTest`, `DolbyAtmosSpatialBypassTest`) and `:app:assembleDebug` -> **BUILD SUCCESSFUL** (APK ready for `adb install -r`).
