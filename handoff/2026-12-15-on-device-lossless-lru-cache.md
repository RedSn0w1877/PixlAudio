# On-Device Lossless Stream Resolver & Bounded Media3 LRU Cache — 2026-12-15

Branch: `friends-polish-spatial-hrtf` (uncommitted working tree).

## What Changed

1. **Pluggable On-Device `LosslessStreamResolver` Architecture (Ktor)**
   - Added `ktor-client-core` and `ktor-client-okhttp` (`3.6.0`, matching the existing `ktor-server-*` version) to `gradle/libs.versions.toml` and `app/build.gradle.kts`.
   - Created `data/lossless/LosslessStreamResolver.kt`:
     - `LosslessResolutionMode` (`ON_DEVICE` default, `REMOTE_BROKER` optional toggle).
     - `LosslessTrackMetadata(trackId, isrc, title, artist, album, durationMs)`.
     - `ResolvedLosslessAudio` exposing playable `uri: Uri`, `streamUrl`, `headers`, `cacheKey`, and `toMediaItem(mediaId)` (Media3 `MediaItem` with `customCacheKey`).
     - Pluggable `LosslessStreamResolver` interface and `LosslessCatalogAdapter` interface so new catalog/provider endpoints can be plugged in cleanly.
   - Created `data/lossless/KtorOnDeviceLosslessResolver.kt`:
     - On-device Ktor `HttpClient(OkHttp)` resolver with pluggable `registerAdapter(...)`, built-in `MonochromeCatalogAdapter`, `HiFiOpenApiCatalogAdapter`, and `DeezerIsrcMetadataEnricher`.
   - Created `data/lossless/RemoteBrokerLosslessResolver.kt` and `data/lossless/ConfigurableLosslessStreamResolver.kt` (bound via `di/LosslessModule.kt`):
     - Defaults to **On-Device** mode (zero backend servers required).
     - Routes to the optional `lossless-broker` client only when the user enables **Use External Lossless Broker** in Settings.
   - Updated `data/lossless/RemoteLosslessCatalogSettings.kt` to persist `resolutionMode` (default `ON_DEVICE`).

2. **Bounded Media3 LRU Stream Cache (`LosslessStreamCache`)**
   - Created `data/cache/LosslessStreamCache.kt`:
     - Dedicated Media3 `SimpleCache` stored under `cacheDir/lossless_stream_cache` with `StandaloneDatabaseProvider` and `ResizableLruCacheEvictor` (wrapping Media3 `LeastRecentlyUsedCacheEvictor`) so cap changes evict excess oldest entries immediately without releasing an open cache or risking lock-order deadlocks.
     - `LosslessStreamCacheCap` presets: **1 GB / 2 GB / 3 GB / 5 GB / 10 GB** (default **3 GB**), persisted via `UserPreferencesRepository.losslessStreamCacheCapGbFlow` + mirrored prefs for synchronous cold-start reads.
     - Routing `DataSource.Factory` (`createRoutingDataSourceFactory`) routes only `lossless:`-keyed HTTP/HTTPS streams through `CacheDataSource`; local library files (`content://` / `file://`), permanent offline downloads (`AudioCacheManager.downloadsDir` under `filesDir/downloads`), and non-lossless streams bypass the LRU cache completely.
   - Wired `LosslessStreamResolver` and `LosslessStreamCache` into `SpotifyStreamProxy.kt`, `DualPlayerEngine.kt`, and `MusicService.kt`:
     - Permanent offline downloads (`isPermanent == true`) always take priority and are never touched or evicted by the stream LRU cache or **Clear Stream Cache**.
     - Removed duplicate background raw-FLAC copies from `SpotifyStreamProxy` and skipped legacy `audioCacheManager.maybeAutoCache` for lossless streams so streamed lossless tracks stay bounded strictly inside `LosslessStreamCache`.

3. **Settings UI**
   - Updated `RemoteLosslessCatalogViewModel.kt`, `RemoteLosslessCatalogSettingsSection.kt`, `SettingsCategoryScreen.kt`, and `strings_settings.xml`:
     - **Settings › Playback › Lossless Streaming**: On-Device status by default, optional **Use External Lossless Broker** switch (revealing Broker Endpoint URL & encrypted Bearer token only when enabled), **Lossless Stream Cache** cap selector (**1 / 2 / 3 / 5 / 10 GB**, default **3 GB**), live usage text, and **Clear Stream Cache** button showing current size.
     - **Settings › Library › Offline storage**: Added the synchronized `LosslessStreamCacheSettingsCard` right under permanent Downloaded music.

## Verification

- `.\gradlew.bat testDebugUnitTest :app:assembleDebug --no-daemon`: **BUILD SUCCESSFUL**
  - `:app:testDebugUnitTest`: **3,033 tests across 383 suites — 0 failures, 0 errors, 3 skipped**.
  - Added tests in `RemoteLosslessCatalogTest.kt` (Ktor on-device resolution, pluggable custom adapter, On-Device default never invoking remote broker, optional Remote Broker mode) and `LosslessStreamCacheTest.kt` (Robolectric + real Media3 `SimpleCache` + `LeastRecentlyUsedCacheEvictor`: 3 GB default & presets, LRU eviction, dynamic cap downgrade eviction, `clearCache()` leaving permanent offline downloads untouched).
  - `:app:assembleDebug`: built `app\build\outputs\apk\debug\app-arm64-v8a-debug.apk`.
- `adb install -r app\build\outputs\apk\debug\app-arm64-v8a-debug.apk` on Pixel 10 Pro (serial left out): **Success**.
