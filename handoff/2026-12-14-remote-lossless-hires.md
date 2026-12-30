# 2026-12-14 — Private Remote Lossless Catalog, Bit-Perfect Hi-Res Playback & 24-bit FLAC

Added a private Remote Lossless Catalog provider (up to 24-bit/192 kHz raw `.flac`), bit-perfect Hi-Res ExoPlayer sink configuration with USB DAC routing and Now Playing bit-depth/sample-rate badge, and full 24-bit PCM preservation in `FlacEncoder`.

---

## 1. What changed

### 1. Broker Endpoint URL & Bearer Invite Token settings
- **`app/src/main/java/com/theveloper/pixelplay/data/cloudstudio/CloudConfig.kt`**
  - Added `RemoteLosslessCatalogConfig` (redacted `toString()` never prints the token), `CloudConfig.normalizedBrokerEndpoint(...)` (enforces HTTPS for public hosts, allows HTTP only for local/private hosts, rejects embedded credentials/queries/fragments), and `CloudConfig.brokerProblems(...)`.
- **`app/src/main/java/com/theveloper/pixelplay/data/lossless/RemoteLosslessCatalogSettings.kt`**
  - Persists `Broker Endpoint URL` in `remote_lossless_catalog_settings` and `Bearer Invite Token` strictly in `EncryptedSharedPreferences` (`remote_lossless_catalog_secrets`, AES-256 under Android Keystore, no plaintext fallback).
  - Excluded both files from cloud backup and device-to-device transfer in `app/src/main/res/xml/backup_rules.xml` and `app/src/main/res/xml/data_extraction_rules.xml`.
- **`app/src/main/java/com/theveloper/pixelplay/presentation/viewmodel/RemoteLosslessCatalogViewModel.kt`** & **`app/src/main/java/com/theveloper/pixelplay/presentation/screens/RemoteLosslessCatalogSettingsSection.kt`**
  - Added a **Remote Lossless Catalog** section under **Settings › Playback** (`SettingsCategoryScreen.kt` + `strings_settings.xml`) with `Broker Endpoint URL`, masked `Bearer Invite Token` with show/hide toggle, live `CloudConfig.brokerProblems(...)` validation, and Save/Clear actions that flush cached resolutions immediately.

### 2. ISRC resolution, broker lookup & raw `.flac` streaming/caching
- **`app/src/main/java/com/theveloper/pixelplay/data/network/lyrics/SongIsrcResolver.kt`**
  - Added `isrcForSpotifyId(spotifyId)` resolving normalized ISRCs across all imported rows for a track (shared with `isrcFor(song)`).
- **`app/src/main/java/com/theveloper/pixelplay/data/lossless/RemoteLosslessCatalogClient.kt`**
  - Calls `GET {endpoint}/v1/resolve/{isrc}` with `Authorization: Bearer <token>` and snappy timeouts (no redirects so Bearer tokens cannot leak).
  - `200 OK`: parses `streamUrl` (and optional `bitDepth`/`sampleRate`/`channels`), validates SSRF safety, caches result, and attaches Bearer headers only to same-origin non-presigned URLs.
  - `202 Accepted` or error (`401`/`403`/`404`/`429`/`5xx`/network/timeout): returns immediately with short cooldowns so playback falls back without stalling.
- **`app/src/main/java/com/theveloper/pixelplay/data/cache/AudioDownloadTransfer.kt`** & **`app/src/main/java/com/theveloper/pixelplay/data/cache/AudioCacheManager.kt`**
  - Added optional `headers` parameter on `AudioDownloadTransfer.fetch(...)` and limited `X-PixelPlay-Purpose` to loopback proxy requests.
  - Added `AudioCacheManager.cacheRawFlac(...)` and `cacheRawFlacInBackground(...)` to download and cache raw `.flac` streams without transcoding, verifying the `fLaC` magic header via `AudioFileFacts.parse`, atomically publishing `<id>.flac`, cleaning up stale temporary non-FLAC files, and never downgrading permanent downloads.
- **`app/src/main/java/com/theveloper/pixelplay/data/stream/CloudStreamProxy.kt`** & **`app/src/main/java/com/theveloper/pixelplay/data/spotify/SpotifyStreamProxy.kt`**
  - Prioritizes the configured private Remote Lossless Catalog via `SongIsrcResolver` + `PreferredSourceRace` so `202 Accepted` or errors fall back instantly to SpotiFLAC/YouTube.
  - Accepts verified broker `streamUrl` hosts (including up to 24-bit/192 kHz FLAC without `Pro`'s 48 kHz cap), serves `Content-Type: audio/flac`, exposes `activeStreamFactsFor(spotifyId)`, and triggers `AudioCacheManager.cacheRawFlacInBackground(...)` when player streaming begins.
  - Replaced direct `android.net.Uri.parse(url).getQueryParameter(...)` calls in `CloudStreamProxy` with pure `StreamItag` helpers.

### 3. Bit-perfect Hi-Res `DefaultAudioSink` & Now Playing badge
- **`app/src/main/java/com/theveloper/pixelplay/data/service/player/UsbAudioRoutingPolicy.kt`**
  - Selects connected `AudioDeviceInfo.TYPE_USB_DEVICE` output sinks (preferring high-res PCM support and highest sample rate when multiple USB DACs are attached; `null` when unplugged to restore default routing).
- **`app/src/main/java/com/theveloper/pixelplay/data/service/player/DualPlayerEngine.kt`** & **`UserPreferencesRepository.kt`** / **`SettingsViewModel.kt`**
  - Enabled float PCM output by default (`hiFiModeEnabled = true` -> `DefaultAudioSink.Builder.setEnableFloatOutput(true)` when device supports `PCM_FLOAT` and Spatial Audio is inactive).
  - Explicitly wired `DefaultAudioOffloadSupportProvider(context)` on `DefaultAudioSink.Builder` alongside `TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED`.
  - Applied preferred USB DAC routing via `DefaultAudioSink.setPreferredDevice(usbDac)` at sink build time, `ExoPlayer.setPreferredAudioDevice(usbDac)`, and live `AudioDeviceCallback` hot-plug monitoring.
  - Exposed `activeAudioFormat: StateFlow<AudioFormatSnapshot?>` (including `bitDepth` parsed from FLAC STREAMINFO `initializationData` or PCM encoding) and `activeStreamFactsForMedia(...)`.
- **`app/src/main/java/com/theveloper/pixelplay/data/spotiflac/AudioFileFacts.kt`**, **`MediaControllerSyncStateHolder.kt`**, & **`FullPlayerContent.kt`**
  - Added `AudioFileFacts.parseFlacStreamInfo(...)` for both full `fLaC` headers and raw 34-byte STREAMINFO `initializationData`.
  - Wired active `bitDepth` and `sampleRate` (from FLAC STREAMINFO, live `DualPlayerEngine.activeAudioFormat`, proxy stream facts, and local file/MMR probing) into the Now Playing badge (e.g., `Studio Pro • 24-bit/192 kHz` in standard mode, `24-bit/192 kHz • Studio Pro • FLAC` in developer file-info mode).

### 4. 24-bit PCM preservation in `FlacEncoder`
- **`app/src/main/java/com/theveloper/pixelplay/data/cloudstudio/FlacEncoder.kt`**
  - Added `bitsPerSample: Int = 16` (`16` or `24`), `write(IntArray, Int)`, `writePcm24(...)` (LE/BE), and `writeFloat(...)` (bit-exact `2^23` scaling).
  - Updated STREAMINFO (`bitsPerSample - 1`), frame header sample-size code (`6` for 24-bit), 3-byte LE MD5 for 24-bit, dynamic `bps`/`bps + 1` stereo side channels (24/25-bit), and RFC 9639 `RICE2` 5-bit residual coding (`k = 0..30`).
- **`app/src/main/java/com/theveloper/pixelplay/data/cloudstudio/LiveCloudAudioPreparer.kt`**
  - Preserves 24-bit PCM depth when MediaCodec decodes `ENCODING_PCM_FLOAT`, `ENCODING_PCM_24BIT_PACKED`, or `ENCODING_PCM_32BIT` into `FlacEncoder(..., bitsPerSample = 24)`.

---

## 2. Verified (and how)

Ran with Android Studio JBR JDK 21 (`C:\Program Files\Android\Android Studio\jbr`) and local Android SDK (`C:\Users\Hoa\AppData\Local\Android\Sdk`):

1. **Full JVM unit test suite** (`.\gradlew.bat :app:testDebugUnitTest --no-daemon`) — **PASS**
   - `3,030` tests across `382` suites: **0 failures, 0 errors, 3 skipped**.
   - Includes new & expanded unit tests:
     - `FlacEncoderTest` + `FlacTestDecoder` (24-bit/192 kHz stereo music with RICE2, 24-bit extremes & 96 kHz, packed 24-bit LE & float bit-exact round-trip, CRCs & 3-byte MD5).
     - `RemoteLosslessCatalogTest` (`CloudConfig` broker validation, `200 OK` + Bearer auth & presigned header safety, `202 Accepted` instant fallback, SSRF defense, `AudioCacheManager.cacheRawFlac` raw 24-bit/192 kHz `.flac` caching, and end-to-end `SpotifyStreamProxy` `200 OK` + `202` fallback).
     - `UsbAudioRoutingPolicyTest` (`AudioDeviceInfo.TYPE_USB_DEVICE` preference & hot-unplug fallback).
     - `NowPlayingAudioBadgeTest` (24-bit/192 kHz badge formatting & 34-byte STREAMINFO parsing).
2. **Debug APK build** (`.\gradlew.bat :app:assembleDebug --no-daemon`) — **PASS**.

---

## 3. Not yet verified

- **On-device playback & USB DAC verification** (did not install onto Hoa's Pixel 10 Pro without asking):
  1. Enter a real `Broker Endpoint URL` and `Bearer Invite Token` in **Settings › Playback › Remote Lossless Catalog** and verify `200 OK` streams/caches `.flac` and `202 Accepted` falls back immediately.
  2. Connect a USB DAC (`TYPE_USB_DEVICE`) and verify bit-perfect Hi-Res routing + `24-bit/192 kHz` (or active track depth/rate) in the Now Playing badge.
- **Release build / `:wear:assembleDebug`** was not run in this pass.

---

## 4. Exact next step

Ask Hoa if they want to install the debug/release APK onto the Pixel 10 Pro to test against their private broker and USB DAC.
