package com.theveloper.pixelplay.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.media3.common.Player
import com.theveloper.pixelplay.data.equalizer.EqualizerPreset
import com.theveloper.pixelplay.data.diagnostics.AdvancedPerformanceDiagnostics
import com.theveloper.pixelplay.data.model.FolderSource
import com.theveloper.pixelplay.data.model.LyricsSourcePreference
import com.theveloper.pixelplay.data.model.PlaybackQueueSnapshot
import com.theveloper.pixelplay.data.model.Playlist
import com.theveloper.pixelplay.data.model.SortOption
import com.theveloper.pixelplay.data.model.StorageFilter
import com.theveloper.pixelplay.data.model.TransitionSettings
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

object ThemePreference {
    const val DEFAULT = "default"
    /**
     * Player Theme › Accent Color (shown as "System Dynamic" before the 2026-10-07 accent setting):
     * the player uses the app scheme, i.e. Settings › Appearance › Accent Color, which is Material
     * You while the accent is Dynamic. The stored value stays "dynamic" so old backups keep it.
     */
    const val DYNAMIC = "dynamic"
    const val ALBUM_ART = "album_art"
    const val GLOBAL = "global"
}

object AppThemeMode {
    const val FOLLOW_SYSTEM = "follow_system"
    const val LIGHT = "light"
    const val DARK = "dark"
}

const val MIN_NAV_BAR_CORNER_RADIUS = 0
const val MAX_NAV_BAR_CORNER_RADIUS = 60

internal fun sanitizeNavBarCornerRadius(radius: Int): Int =
    radius.coerceIn(MIN_NAV_BAR_CORNER_RADIUS, MAX_NAV_BAR_CORNER_RADIUS)

/**
 * Album art quality settings for developer options.
 * Controls maximum resolution for album artwork in player view.
 * Thumbnails in lists always use low resolution for performance.
 *
 * @property maxSize Maximum size in pixels (0 = original size)
 * @property label Human-readable label for UI
 */
enum class AlbumArtQuality(val maxSize: Int, val label: String) {
    LOW(256, "Low (256px) - Better performance"),
    MEDIUM(512, "Medium (512px) - Balanced"),
    HIGH(800, "High (800px) - Best quality"),
    ORIGINAL(0, "Original - Maximum quality");

    companion object {
        /**
         * Owner 2026-12-09: the crispest cover by default. Original is still capped by the view
         * (the full player asks for at most the screen's longest side, 2048 px at most), so it
         * costs no more memory than the screen can show. A stored choice is kept as it is.
         */
        val DEFAULT: AlbumArtQuality = ORIGINAL
    }
}

/**
 * User-selectable streaming audio quality tier (same five on iOS).
 *
 * - [LOW], [MEDIUM], [HIGH] cap the bitrate
 *   [com.theveloper.pixelplay.data.youtube.YouTubeStreamResolver.pickBestAudio] picks among what
 *   YouTube serves (96 / 160 / 256 kbps). SpotiFLAC's FLAC is then only the last resort, when
 *   YouTube has nothing for the song.
 * - [PRO], the default, plays SpotiFLAC's file first when it is at most 48 kHz: CD quality and most
 *   24-bit masters, about 1-1.8 Mbps. A bigger file plays from YouTube (uncapped) instead.
 * - [STUDIO_PRO] plays every SpotiFLAC file first, including 88.2-192 kHz masters (up to ~6 Mbps).
 *
 * Stored by name; the names before 2026-11-11 map over in [fromStoredName].
 *
 * @property maxBitrateKbps upper bound on YouTube's bitrate, or null for no cap.
 * @property flacFirst whether SpotiFLAC is tried before YouTube.
 * @property maxFlacSampleRateHz the highest FLAC sample rate played first, or null for any.
 */
enum class AudioQuality(
    val maxBitrateKbps: Int?,
    val label: String,
    val flacFirst: Boolean,
    val maxFlacSampleRateHz: Int?
) {
    LOW(96, "Low", false, null),
    MEDIUM(160, "Medium", false, null),
    HIGH(256, "High", false, null),
    PRO(null, "Pro", true, 48_000),
    STUDIO_PRO(null, "Studio Pro", true, null);

    /** Whether a SpotiFLAC file of [sampleRateHz] may play first (an unknown rate counts as allowed). */
    fun allowsFlacFirst(sampleRateHz: Int?): Boolean =
        flacFirst && (maxFlacSampleRateHz == null || sampleRateHz == null || sampleRateHz <= maxFlacSampleRateHz)

    /** The label for a YouTube stream on this tier: an uncapped tier plays YouTube's best, "High". */
    val youTubeLabel: String get() = if (maxBitrateKbps == null) HIGH.label else label

    companion object {
        val DEFAULT = PRO

        /** The tier for a stored name, including the old ones (Standard is Medium, Ultrasound is Pro). */
        fun fromStoredName(name: String?): AudioQuality = when (name) {
            null -> DEFAULT
            "STANDARD" -> MEDIUM
            "ULTRASOUND" -> PRO
            else -> entries.firstOrNull { it.name == name } ?: DEFAULT
        }
    }
}

/**
 * The full player's ambient background style — these are exclusive, not layered: picking one
 * replaces whatever was showing before, the same way [ThemePreference] or carousel style work.
 */
enum class PlayerAmbientStyle(val label: String) {
    OFF("Off"),
    BLENDED_COVER("Blended cover"),
    FLOWING_GRADIENT("Flowing gradient"),
    LOW_POLY_MESH("Low-poly mesh"),
    AUDIO_WAVEFORM("Audio waveform")
}

/**
 * Which wire protocol the "Render Studio Master (BS-RoFormer)" button should speak — these are
 * not interchangeable (see [com.theveloper.pixelplay.data.tais.stems.BsRoformerApiClient] and
 * [com.theveloper.pixelplay.data.tais.stems.DirectPostStemApiClient] class docs), so the base
 * URL/route/API key fields get reinterpreted per backend rather than duplicated per type.
 */
enum class TaisRoformerBackendType(val label: String) {
    GRADIO_SPACE("Gradio Space"),
    DIRECT_POST("Direct POST / FastAPI")
}

data class AdvancedPerformanceDiagnosticsSettings(
    val enabled: Boolean,
    val sessionStartedEpochMs: Long?,
    val expiresAtEpochMs: Long?
) {
    fun isActive(nowEpochMs: Long = System.currentTimeMillis()): Boolean =
        enabled && expiresAtEpochMs?.let { nowEpochMs < it } == true
}

@Singleton
class UserPreferencesRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>,
    private val json: Json,
    /** Where the saved playback queue lives (see [PlaybackQueueDataStore]); not the settings file. */
    @PlaybackQueueDataStore private val queueDataStore: DataStore<Preferences>
) {

    /** For tools and tests that only have one store: the queue then stays in it, exactly as it used to. */
    constructor(dataStore: DataStore<Preferences>, json: Json) : this(dataStore, json, dataStore)

    private val backupExcludedKeyNames = setOf(
        PreferencesKeys.INITIAL_SETUP_DONE.name,
        // Device-local: the downloaded AI model itself is in noBackupFilesDir, so a restored
        // switch would point at a file that isn't there (and a restore must not clear it either).
        AiPreferencesRepository.DOWNLOADED_MODEL_ENABLED_KEY,
        // Derived data (the generated accent scheme): rebuilt on demand, never worth exporting.
        ThemePreferencesRepository.ACCENT_SCHEME_CACHE_KEY,
        // Device-local: whether this phone shows the advanced settings is not part of a backup,
        // and a restore must not flip it either way.
        PreferencesKeys.DEVELOPER_MODE.name
    )

    // ─── Preference keys ────────────────────────────────────────────────────

    private object PreferencesKeys {
        val AUTOMATIC_LYRICS = booleanPreferencesKey("automatic_lyrics")
        val SMART_DEFAULTS_APPLIED = booleanPreferencesKey("smart_defaults_applied_v1")
        val AUTOMATIC_INSTRUMENTALS = booleanPreferencesKey("automatic_instrumentals")
        val APP_REBRAND_DIALOG_SHOWN = booleanPreferencesKey("app_rebrand_dialog_shown")
        val BETA_05_CLEAN_INSTALL_DISCLAIMER_DISMISSED =
            booleanPreferencesKey("beta_05_clean_install_disclaimer_dismissed")
        val ALLOWED_DIRECTORIES = stringSetPreferencesKey("allowed_directories")
        val BLOCKED_DIRECTORIES = stringSetPreferencesKey("blocked_directories")
        val INITIAL_SETUP_DONE = booleanPreferencesKey("initial_setup_done")
        val PLAYER_THEME_PREFERENCE = stringPreferencesKey("player_theme_preference_v2")
        val ALBUM_ART_PALETTE_STYLE = stringPreferencesKey("album_art_palette_style_v1")
        val APP_THEME_MODE = stringPreferencesKey("app_theme_mode")
        val FAVORITE_SONG_IDS = stringSetPreferencesKey("favorite_song_ids")
        val USER_PLAYLISTS = stringPreferencesKey("user_playlists_json_v1")
        val PLAYLIST_SONG_ORDER_MODES = stringPreferencesKey("playlist_song_order_modes")

        // Sort options
        val SONGS_SORT_OPTION = stringPreferencesKey("songs_sort_option")
        val SONGS_SORT_OPTION_MIGRATED = booleanPreferencesKey("songs_sort_option_migrated_v2")
        /** Set once the library lists moved to "Date added, newest first" as their default (see [ensureLibrarySortDefaults]). */
        val SORT_DEFAULT_DATE_ADDED_APPLIED = booleanPreferencesKey("sort_default_date_added_applied_v1")
        val ALBUMS_SORT_OPTION = stringPreferencesKey("albums_sort_option")
        val ARTISTS_SORT_OPTION = stringPreferencesKey("artists_sort_option")
        val PLAYLISTS_SORT_OPTION = stringPreferencesKey("playlists_sort_option")
        val FOLDERS_SORT_OPTION = stringPreferencesKey("folders_sort_option")
        val LIKED_SONGS_SORT_OPTION = stringPreferencesKey("liked_songs_sort_option")

        // UI state
        val LAST_LIBRARY_TAB_INDEX = intPreferencesKey("last_library_tab_index")
        val LAST_STORAGE_FILTER = stringPreferencesKey("last_storage_filter")
        val MOCK_GENRES_ENABLED = booleanPreferencesKey("mock_genres_enabled")
        val LAST_DAILY_MIX_UPDATE = longPreferencesKey("last_daily_mix_update")
        val DAILY_MIX_SONG_IDS = stringPreferencesKey("daily_mix_song_ids")
        val YOUR_MIX_SONG_IDS = stringPreferencesKey("your_mix_song_ids")
        val NAV_BAR_CORNER_RADIUS = intPreferencesKey("nav_bar_corner_radius")
        val NAV_BAR_STYLE = stringPreferencesKey("nav_bar_style")
        val NAV_BAR_COMPACT_MODE = booleanPreferencesKey("nav_bar_compact_mode")
        val CAROUSEL_STYLE = stringPreferencesKey("carousel_style")
        val LIBRARY_NAVIGATION_MODE = stringPreferencesKey("library_navigation_mode")
        val LAUNCH_TAB = stringPreferencesKey("launch_tab")

        // Transition
        val GLOBAL_TRANSITION_SETTINGS = stringPreferencesKey("global_transition_settings_json")
        val LIBRARY_TABS_ORDER = stringPreferencesKey("library_tabs_order")
        val IS_FOLDER_FILTER_ACTIVE = booleanPreferencesKey("is_folder_filter_active")
        val IS_FOLDERS_PLAYLIST_VIEW = booleanPreferencesKey("is_folders_playlist_view")
        val HIDE_LOCAL_MEDIA = booleanPreferencesKey("hide_local_media")
        val FOLDERS_SOURCE = stringPreferencesKey("folders_source")
        val FOLDER_BACK_GESTURE_NAVIGATION = booleanPreferencesKey("folder_back_gesture_navigation")
        val USE_SMOOTH_CORNERS = booleanPreferencesKey("use_smooth_corners")
        val KEEP_PLAYING_IN_BACKGROUND = booleanPreferencesKey("keep_playing_in_background")
        val IS_CROSSFADE_ENABLED = booleanPreferencesKey("is_crossfade_enabled")
        val HI_FI_MODE_ENABLED = booleanPreferencesKey("hi_fi_mode_enabled")
        val LOSSLESS_STREAM_CACHE_CAP_GB = intPreferencesKey("lossless_stream_cache_cap_gb")
        val TAIS_VOCAL_ATTENUATION = floatPreferencesKey("tais_vocal_attenuation")
        val TAIS_ROFORMER_BASE_URL = stringPreferencesKey("tais_roformer_base_url")
        val TAIS_ROFORMER_API_NAME = stringPreferencesKey("tais_roformer_api_name")
        val TAIS_ROFORMER_API_KEY = stringPreferencesKey("tais_roformer_api_key")
        val TAIS_ROFORMER_EXTRA_ARG = stringPreferencesKey("tais_roformer_extra_arg")
        val TAIS_ROFORMER_BACKEND_TYPE = stringPreferencesKey("tais_roformer_backend_type")
        val CROSSFADE_DURATION = intPreferencesKey("crossfade_duration")
        val AUTO_MIX_ENABLED = booleanPreferencesKey("auto_mix_enabled")
        val AUTO_MIX_TASTE = stringPreferencesKey("auto_mix_taste")
        val CUSTOM_GENRES = stringSetPreferencesKey("custom_genres")
        val CUSTOM_GENRE_ICONS = stringPreferencesKey("custom_genre_icons")
        val REPEAT_MODE = intPreferencesKey("repeat_mode")
        val IS_SHUFFLE_ON = booleanPreferencesKey("is_shuffle_on")
        val PERSISTENT_SHUFFLE_ENABLED = booleanPreferencesKey("persistent_shuffle_enabled")
        val DISABLE_CAST_AUTOPLAY = booleanPreferencesKey("disable_cast_autoplay")
        // Music brain (docs/brain-spec.md, 7.1): Autoplay continues the queue; default on.
        val BRAIN_AUTOPLAY_ENABLED = booleanPreferencesKey("brain_autoplay_enabled")
        // Whether YouTube Music may be asked for related music; off means library-only autoplay.
        val BRAIN_YOUTUBE_SOURCE_ENABLED = booleanPreferencesKey("brain_youtube_source_enabled")
        // The station of the current queue (8.3) and the Familiar / Blend / Discover switch.
        val BRAIN_STATION = stringPreferencesKey("brain_station")
        val BRAIN_NOVELTY = intPreferencesKey("brain_novelty")
        // Endless Listening: the intro was shown once, and the host's notes between songs (default on).
        val ENDLESS_INTRO_SEEN = booleanPreferencesKey("endless_intro_seen")
        val ENDLESS_HOST_NOTES = booleanPreferencesKey("endless_host_notes")
        // The host says its notes aloud (off by default).
        val ENDLESS_SPOKEN_NOTES = booleanPreferencesKey("endless_spoken_notes")
        val BRAIN_PENDING_HISTORY_IMPORT = booleanPreferencesKey("brain_pending_history_import")
        // Which engine ranks Daily Mix and Your Mix: 0 legacy, 1 brain (default). Developer mode flips it.
        val BRAIN_ENGINE = intPreferencesKey("brain_engine")
        // The one background job of the brain (BrainRefreshWorker); default on.
        val BRAIN_REFRESH_ENABLED = booleanPreferencesKey("brain_refresh_enabled")
        val BRAIN_ASSIST_HELP_ENABLED = booleanPreferencesKey("brain_assist_help_enabled")
        val BRAIN_SPOTIFY_SHAPES_PICKS = booleanPreferencesKey("brain_spotify_shapes_picks")
        val BRAIN_STATE_SEEN = booleanPreferencesKey("brain_state_seen")
        val RESUME_ON_HEADSET_RECONNECT = booleanPreferencesKey("resume_on_headset_reconnect")
        val SHOW_QUEUE_HISTORY = booleanPreferencesKey("show_queue_history")
        val PLAYBACK_QUEUE_SNAPSHOT = stringPreferencesKey("playback_queue_snapshot_v1")
        val FULL_PLAYER_SHOW_FILE_INFO = booleanPreferencesKey("full_player_show_file_info")
        val FULL_PLAYER_DELAY_ALBUM = booleanPreferencesKey("full_player_delay_album")
        val FULL_PLAYER_DELAY_METADATA = booleanPreferencesKey("full_player_delay_metadata")
        val FULL_PLAYER_DELAY_PROGRESS = booleanPreferencesKey("full_player_delay_progress")
        val FULL_PLAYER_DELAY_CONTROLS = booleanPreferencesKey("full_player_delay_controls")
        val FULL_PLAYER_PLACEHOLDERS = booleanPreferencesKey("full_player_placeholders")
        val FULL_PLAYER_PLACEHOLDER_TRANSPARENT =
            booleanPreferencesKey("full_player_placeholder_transparent")
        val FULL_PLAYER_PLACEHOLDERS_ON_CLOSE =
            booleanPreferencesKey("full_player_placeholders_on_close")
        val FULL_PLAYER_SWITCH_ON_DRAG_RELEASE =
            booleanPreferencesKey("full_player_switch_on_drag_release")
        val FULL_PLAYER_DELAY_THRESHOLD = intPreferencesKey("full_player_delay_threshold_percent")
        val FULL_PLAYER_CLOSE_THRESHOLD = intPreferencesKey("full_player_close_threshold_percent")
        // Kept only for one-time cleanup after removing the legacy player sheet.
        val USE_PLAYER_SHEET_V2 = booleanPreferencesKey("use_player_sheet_v2")

        // Multi-artist
        val ARTIST_DELIMITERS = stringPreferencesKey("artist_delimiters")
        val ARTIST_WORD_DELIMITERS = stringPreferencesKey("artist_word_delimiters")
        val EXTRACT_ARTISTS_FROM_TITLE = booleanPreferencesKey("extract_artists_from_title")
        val GROUP_BY_ALBUM_ARTIST = booleanPreferencesKey("group_by_album_artist")
        val ARTIST_SETTINGS_RESCAN_REQUIRED =
            booleanPreferencesKey("artist_settings_rescan_required")

        // Equalizer
        val EQUALIZER_ENABLED = booleanPreferencesKey("equalizer_enabled")
        val EQUALIZER_PRESET = stringPreferencesKey("equalizer_preset")
        val EQUALIZER_CUSTOM_BANDS = stringPreferencesKey("equalizer_custom_bands")
        val BASS_BOOST_STRENGTH = intPreferencesKey("bass_boost_strength")
        val VIRTUALIZER_STRENGTH = intPreferencesKey("virtualizer_strength")
        val BASS_BOOST_ENABLED = booleanPreferencesKey("bass_boost_enabled")
        val VIRTUALIZER_ENABLED = booleanPreferencesKey("virtualizer_enabled")
        val LOUDNESS_ENHANCER_ENABLED = booleanPreferencesKey("loudness_enhancer_enabled")
        val LOUDNESS_ENHANCER_STRENGTH = intPreferencesKey("loudness_enhancer_strength")

        // Dismissed warning states
        val BASS_BOOST_DISMISSED = booleanPreferencesKey("bass_boost_dismissed")
        val VIRTUALIZER_DISMISSED = booleanPreferencesKey("virtualizer_dismissed")
        val LOUDNESS_DISMISSED = booleanPreferencesKey("loudness_dismissed")
        val BACKUP_INFO_DISMISSED = booleanPreferencesKey("backup_info_dismissed")

        // Equalizer view
        val VIEW_MODE = stringPreferencesKey("equalizer_view_mode")
        val CUSTOM_PRESETS = stringPreferencesKey("custom_presets_json")
        val PINNED_PRESETS = stringPreferencesKey("pinned_presets_json")

        // Library sync
        val LAST_SYNC_TIMESTAMP = longPreferencesKey("last_sync_timestamp")
        val DIRECTORY_RULES_VERSION = intPreferencesKey("directory_rules_version")
        val LAST_APPLIED_DIRECTORY_RULES_VERSION =
            intPreferencesKey("last_applied_directory_rules_version")

        // Lyrics
        val LYRICS_SYNC_OFFSETS = stringPreferencesKey("lyrics_sync_offsets_json")
        val LYRICS_SOURCE_PREFERENCE = stringPreferencesKey("lyrics_source_preference")
        val AUTO_SCAN_LRC_FILES = booleanPreferencesKey("auto_scan_lrc_files")
        // "Sync it yourself" lyrics editor
        val LYRICS_TAP_OFFSET_SPEAKER_MS = intPreferencesKey("lyrics_tap_offset_speaker_ms")
        val LYRICS_TAP_OFFSET_BLUETOOTH_MS = intPreferencesKey("lyrics_tap_offset_bluetooth_ms")
        val LYRICS_SYNC_DEFAULT_SPEED = floatPreferencesKey("lyrics_sync_default_speed")
        val LYRICS_SYNC_HAPTICS = booleanPreferencesKey("lyrics_sync_haptics")
        val LYRICS_SYNC_INTRO_SEEN_COUNT = intPreferencesKey("lyrics_sync_intro_seen_count")
        val LYRICS_SYNC_CHIP_DISMISSED_SONG_IDS = stringSetPreferencesKey("lyrics_sync_chip_dismissed_song_ids")

        // Playback
        val AUDIO_QUALITY = stringPreferencesKey("audio_quality")
        val PLAYER_AMBIENT_STYLE = stringPreferencesKey("player_ambient_style")
        // Animated covers in the full player: always / wifi_only (default) / off (data/canvas).
        val ANIMATED_COVERS_MODE = stringPreferencesKey("animated_covers_mode")

        // Home greeting (AI-generated, cached for the day it was produced)
        val HOME_GREETING_TEXT = stringPreferencesKey("home_greeting_text")
        val HOME_GREETING_DATE = stringPreferencesKey("home_greeting_date")

        // Developer options
        val ALBUM_ART_QUALITY = stringPreferencesKey("album_art_quality")
        val ALBUM_ART_CACHE_LIMIT_MB = intPreferencesKey("album_art_cache_limit_mb")
        val TAP_BACKGROUND_CLOSES_PLAYER = booleanPreferencesKey("tap_background_closes_player")
        val HAPTICS_ENABLED = booleanPreferencesKey("haptics_enabled")
        val DEVELOPER_MODE = booleanPreferencesKey("developer_mode_enabled")
        val ADVANCED_PERFORMANCE_DIAGNOSTICS_ENABLED =
            booleanPreferencesKey("advanced_performance_diagnostics_enabled")
        val ADVANCED_PERFORMANCE_DIAGNOSTICS_STARTED_AT =
            longPreferencesKey("advanced_performance_diagnostics_started_at_epoch_ms")
        val ADVANCED_PERFORMANCE_DIAGNOSTICS_EXPIRES_AT =
            longPreferencesKey("advanced_performance_diagnostics_expires_at_epoch_ms")
        val IMMERSIVE_LYRICS_ENABLED = booleanPreferencesKey("immersive_lyrics_enabled")
        val IMMERSIVE_LYRICS_TIMEOUT = longPreferencesKey("immersive_lyrics_timeout")
        val ANIMATED_LYRICS_BLUR_ENABLED = booleanPreferencesKey("animated_lyrics_blur_enabled")
        val ANIMATED_LYRICS_BLUR_STRENGTH = androidx.datastore.preferences.core.floatPreferencesKey("animated_lyrics_blur_strength")
        val DISABLE_BLUR_ALL_OVER = booleanPreferencesKey("disable_blur_all_over")
        // View preferences
        val IS_GENRE_GRID_VIEW = booleanPreferencesKey("is_genre_grid_view")
        val IS_ALBUMS_LIST_VIEW = booleanPreferencesKey("is_albums_list_view")
        val IS_ARTISTS_LIST_VIEW = booleanPreferencesKey("is_artists_list_view")
        val IS_PLAYLISTS_LIST_VIEW = booleanPreferencesKey("is_playlists_list_view")
        // Albums in Cover Flow (wins over list / grid while on; list / grid is kept for when it is off).
        val IS_ALBUMS_COVER_FLOW = booleanPreferencesKey("is_albums_cover_flow")

        // Collage
        val COLLAGE_PATTERN = stringPreferencesKey("collage_pattern")
        val COLLAGE_AUTO_ROTATE = booleanPreferencesKey("collage_auto_rotate")

        // Quick settings / last playlist
        val LAST_PLAYLIST_ID = stringPreferencesKey("last_playlist_id")
        val LAST_PLAYLIST_NAME = stringPreferencesKey("last_playlist_name")

        // Filtering
        val MIN_SONG_DURATION = intPreferencesKey("min_song_duration_ms")
        val MIN_TRACKS_PER_ALBUM = intPreferencesKey("min_tracks_per_album")

        // ReplayGain
        val REPLAYGAIN_ENABLED = booleanPreferencesKey("replaygain_enabled")
        val REPLAYGAIN_USE_ALBUM_GAIN = booleanPreferencesKey("replaygain_use_album_gain")
        val PAUSE_ON_VOLUME_ZERO = booleanPreferencesKey("pause_on_volume_zero")
        val SHOW_SCROLLBAR = booleanPreferencesKey("show_scrollbar")

        // Blocked artists (stored as "<id>|<name>" entries, backed up with the other settings)
        val BLOCKED_ARTISTS = stringSetPreferencesKey("blocked_artists")

        // Player gestures
        val GESTURE_PLAYER_SWIPE = booleanPreferencesKey("gesture_player_swipe_skip")
        val GESTURE_PLAYER_DOUBLE_TAP = booleanPreferencesKey("gesture_player_double_tap_like")
        val GESTURE_PLAYER_LONG_PRESS = booleanPreferencesKey("gesture_player_long_press_actions")
        val GESTURE_MINI_SWIPE = booleanPreferencesKey("gesture_mini_swipe_skip")
        val GESTURE_MINI_SWIPE_UP = booleanPreferencesKey("gesture_mini_swipe_up_open")
        val GESTURE_MINI_LONG_PRESS = booleanPreferencesKey("gesture_mini_long_press_actions")
        val GESTURE_ROW_SWIPE = booleanPreferencesKey("gesture_row_swipe_queue")

        // Music haptics
        val MUSIC_HAPTICS_ENABLED = booleanPreferencesKey("music_haptics_enabled")
        val MUSIC_HAPTICS_STRENGTH = intPreferencesKey("music_haptics_strength_percent")
        val MUSIC_HAPTICS_FOLLOWS = stringPreferencesKey("music_haptics_follows")
        val MUSIC_HAPTICS_ENGINE = stringPreferencesKey("music_haptics_engine")
    }

    // ─── Private helpers ─────────────────────────────────────────────────────

    /** Shorthand to map a single value out of the DataStore. */
    private fun <T> pref(transform: (Preferences) -> T): Flow<T> =
        dataStore.prefFlow(transform)

    /** Decode a JSON string preference, returning [default] on missing or malformed data. */
    private inline fun <reified T> decodeJsonPref(
        preferences: Preferences,
        key: Preferences.Key<String>,
        default: T
    ): T = preferences[key]
        ?.let { runCatching { json.decodeFromString<T>(it) }.getOrNull() }
        ?: default

    /** Read the current JSON map stored at [key], apply [block], and persist the result. */
    private suspend inline fun <reified V> editJsonMap(
        key: Preferences.Key<String>,
        crossinline block: MutableMap<String, V>.() -> Unit
    ) {
        dataStore.edit { preferences ->
            val current = decodeJsonPref(preferences, key, emptyMap<String, V>()).toMutableMap()
            current.block()
            preferences[key] = json.encodeToString(current)
        }
    }

    // ─── Onboarding / dialogs ─────────────────────────────────────────────────

    val appRebrandDialogShownFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.APP_REBRAND_DIALOG_SHOWN] ?: false }

    suspend fun setAppRebrandDialogShown(wasShown: Boolean) {
        dataStore.edit { it[PreferencesKeys.APP_REBRAND_DIALOG_SHOWN] = wasShown }
    }

    val beta05CleanInstallDisclaimerDismissedFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.BETA_05_CLEAN_INSTALL_DISCLAIMER_DISMISSED] ?: false }

    suspend fun setBeta05CleanInstallDisclaimerDismissed(dismissed: Boolean) {
        dataStore.edit { it[PreferencesKeys.BETA_05_CLEAN_INSTALL_DISCLAIMER_DISMISSED] = dismissed }
    }

    val backupInfoDismissedFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.BACKUP_INFO_DISMISSED] ?: false }

    suspend fun setBackupInfoDismissed(dismissed: Boolean) {
        dataStore.edit { it[PreferencesKeys.BACKUP_INFO_DISMISSED] = dismissed }
    }

    val initialSetupDoneFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.INITIAL_SETUP_DONE] ?: false }

    suspend fun setInitialSetupDone(isDone: Boolean) {
        dataStore.edit { it[PreferencesKeys.INITIAL_SETUP_DONE] = isDone }
    }

    // ─── Playback ─────────────────────────────────────────────────────────────

    val audioQualityFlow: Flow<AudioQuality> =
        pref { preferences -> AudioQuality.fromStoredName(preferences[PreferencesKeys.AUDIO_QUALITY]) }

    suspend fun setAudioQuality(quality: AudioQuality) {
        dataStore.edit { it[PreferencesKeys.AUDIO_QUALITY] = quality.name }
    }

    val playerAmbientStyleFlow: Flow<PlayerAmbientStyle> =
        pref { preferences ->
            preferences[PreferencesKeys.PLAYER_AMBIENT_STYLE]
                ?.let { runCatching { PlayerAmbientStyle.valueOf(it) }.getOrNull() }
                ?: PlayerAmbientStyle.BLENDED_COVER
        }

    suspend fun setPlayerAmbientStyle(style: PlayerAmbientStyle) {
        dataStore.edit { it[PreferencesKeys.PLAYER_AMBIENT_STYLE] = style.name }
    }

    val animatedCoversModeFlow: Flow<com.theveloper.pixelplay.data.canvas.AnimatedCoversMode> =
        pref { preferences ->
            com.theveloper.pixelplay.data.canvas.AnimatedCoversMode.fromStorageKey(preferences[PreferencesKeys.ANIMATED_COVERS_MODE])
        }

    suspend fun setAnimatedCoversMode(mode: com.theveloper.pixelplay.data.canvas.AnimatedCoversMode) {
        dataStore.edit { it[PreferencesKeys.ANIMATED_COVERS_MODE] = mode.storageKey }
    }

    val homeGreetingTextFlow: Flow<String> =
        pref { it[PreferencesKeys.HOME_GREETING_TEXT] ?: "" }

    val homeGreetingDateFlow: Flow<String> =
        pref { it[PreferencesKeys.HOME_GREETING_DATE] ?: "" }

    suspend fun setHomeGreeting(date: String, text: String) {
        dataStore.edit {
            it[PreferencesKeys.HOME_GREETING_DATE] = date
            it[PreferencesKeys.HOME_GREETING_TEXT] = text
        }
    }

    val repeatModeFlow: Flow<Int> =
        pref { it[PreferencesKeys.REPEAT_MODE] ?: Player.REPEAT_MODE_OFF }

    suspend fun setRepeatMode(@Player.RepeatMode mode: Int) {
        dataStore.edit { it[PreferencesKeys.REPEAT_MODE] = mode }
    }

    val isShuffleOnFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.IS_SHUFFLE_ON] ?: false }

    suspend fun setShuffleOn(on: Boolean) {
        dataStore.edit { it[PreferencesKeys.IS_SHUFFLE_ON] = on }
    }

    val persistentShuffleEnabledFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.PERSISTENT_SHUFFLE_ENABLED] ?: false }

    suspend fun setPersistentShuffleEnabled(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.PERSISTENT_SHUFFLE_ENABLED] = enabled }
    }

    val isCrossfadeEnabledFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.IS_CROSSFADE_ENABLED] ?: false }

    suspend fun setCrossfadeEnabled(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.IS_CROSSFADE_ENABLED] = enabled }
    }

    val crossfadeDurationFlow: Flow<Int> =
        pref { (it[PreferencesKeys.CROSSFADE_DURATION] ?: 2000).coerceIn(1000, 12000) }

    suspend fun setCrossfadeDuration(duration: Int) {
        dataStore.edit { it[PreferencesKeys.CROSSFADE_DURATION] = duration.coerceIn(1000, 12000) }
    }

    /** AutoMix takes the place of the crossfade where it finds a good way from one song into the next. */
    val autoMixEnabledFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.AUTO_MIX_ENABLED] ?: false }

    suspend fun setAutoMixEnabled(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.AUTO_MIX_ENABLED] = enabled }
    }

    val autoMixTasteFlow: Flow<com.theveloper.pixelplay.automix.MixTaste> =
        pref { p -> com.theveloper.pixelplay.automix.MixTaste.entries.firstOrNull { it.name == p[PreferencesKeys.AUTO_MIX_TASTE] } ?: com.theveloper.pixelplay.automix.MixTaste.SMOOTH }

    suspend fun setAutoMixTaste(taste: com.theveloper.pixelplay.automix.MixTaste) {
        dataStore.edit { it[PreferencesKeys.AUTO_MIX_TASTE] = taste.name }
    }

    val hiFiModeEnabledFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.HI_FI_MODE_ENABLED] ?: true }

    suspend fun setHiFiModeEnabled(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.HI_FI_MODE_ENABLED] = enabled }
    }

    // TAIS Engine 2's DSP fallback slider — 0f (off) to 1f (max mid-channel/vocal attenuation).
    val taisVocalAttenuationFlow: Flow<Float> =
        pref { (it[PreferencesKeys.TAIS_VOCAL_ATTENUATION] ?: 0f).coerceIn(0f, 1f) }

    suspend fun setTaisVocalAttenuation(amount: Float) {
        dataStore.edit { it[PreferencesKeys.TAIS_VOCAL_ATTENUATION] = amount.coerceIn(0f, 1f) }
    }

    // BS-RoFormer / Mel-Band RoFormer render backend — a real Gradio Spaces REST API target (see
    // BsRoformerApiClient doc). Blank base URL means the "Render Studio Master (BS-RoFormer)"
    // button stays disabled rather than silently falling back to anything else.
    val taisRoformerBaseUrlFlow: Flow<String> =
        pref { it[PreferencesKeys.TAIS_ROFORMER_BASE_URL] ?: "" }

    suspend fun setTaisRoformerBaseUrl(url: String) {
        dataStore.edit { it[PreferencesKeys.TAIS_ROFORMER_BASE_URL] = url.trim() }
    }

    /** The Gradio function route to call, e.g. "/predict" — every Space names this differently, so it can't be assumed. */
    val taisRoformerApiNameFlow: Flow<String> =
        pref { it[PreferencesKeys.TAIS_ROFORMER_API_NAME] ?: "/predict" }

    suspend fun setTaisRoformerApiName(apiName: String) {
        dataStore.edit { it[PreferencesKeys.TAIS_ROFORMER_API_NAME] = apiName.trim() }
    }

    /** Optional bearer token for gated/private Hugging Face Spaces. */
    val taisRoformerApiKeyFlow: Flow<String> =
        pref { it[PreferencesKeys.TAIS_ROFORMER_API_KEY] ?: "" }

    suspend fun setTaisRoformerApiKey(apiKey: String) {
        dataStore.edit { it[PreferencesKeys.TAIS_ROFORMER_API_KEY] = apiKey.trim() }
    }

    /**
     * Some Spaces' separation function takes a second positional argument after the audio file
     * (e.g. a stem-variant dropdown) that errors out server-side if the call omits it entirely,
     * even when the Space's own docs list it as optional with a default — confirmed against
     * `hugging-apps-bs-roformer-leap-audio-separator`, which needs exactly "Standard — Vocals"
     * here. Blank means send only the audio file, matching a Space with no such extra argument.
     */
    val taisRoformerExtraArgFlow: Flow<String> =
        pref { it[PreferencesKeys.TAIS_ROFORMER_EXTRA_ARG] ?: "" }

    suspend fun setTaisRoformerExtraArg(value: String) {
        dataStore.edit { it[PreferencesKeys.TAIS_ROFORMER_EXTRA_ARG] = value }
    }

    /** Defaults to Gradio Space since that's what every public HF Space is. */
    val taisRoformerBackendTypeFlow: Flow<TaisRoformerBackendType> =
        pref { preferences ->
            preferences[PreferencesKeys.TAIS_ROFORMER_BACKEND_TYPE]
                ?.let { runCatching { TaisRoformerBackendType.valueOf(it) }.getOrNull() }
                ?: TaisRoformerBackendType.GRADIO_SPACE
        }

    suspend fun setTaisRoformerBackendType(type: TaisRoformerBackendType) {
        dataStore.edit { it[PreferencesKeys.TAIS_ROFORMER_BACKEND_TYPE] = type.name }
    }

    val keepPlayingInBackgroundFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.KEEP_PLAYING_IN_BACKGROUND] ?: true }

    suspend fun setKeepPlayingInBackground(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.KEEP_PLAYING_IN_BACKGROUND] = enabled }
    }

    val disableCastAutoplayFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.DISABLE_CAST_AUTOPLAY] ?: false }

    suspend fun setDisableCastAutoplay(disabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.DISABLE_CAST_AUTOPLAY] = disabled }
    }

    val brainAutoplayEnabledFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.BRAIN_AUTOPLAY_ENABLED] ?: true }

    suspend fun setBrainAutoplayEnabled(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.BRAIN_AUTOPLAY_ENABLED] = enabled }
    }

    val brainYouTubeSourceEnabledFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.BRAIN_YOUTUBE_SOURCE_ENABLED] ?: true }

    suspend fun setBrainYouTubeSourceEnabled(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.BRAIN_YOUTUBE_SOURCE_ENABLED] = enabled }
    }

    /** The encoded station of the current queue (`Station.encode`), or null. */
    val brainStationFlow: Flow<String?> =
        pref { it[PreferencesKeys.BRAIN_STATION] }

    suspend fun setBrainStation(encoded: String?) {
        dataStore.edit {
            if (encoded == null) it.remove(PreferencesKeys.BRAIN_STATION) else it[PreferencesKeys.BRAIN_STATION] = encoded
        }
    }

    /** Endless Listening: true once its three-page introduction was shown (on Start listening or Not now). */
    val endlessIntroSeenFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.ENDLESS_INTRO_SEEN] ?: false }

    suspend fun setEndlessIntroSeen(seen: Boolean) {
        dataStore.edit { it[PreferencesKeys.ENDLESS_INTRO_SEEN] = seen }
    }

    /** Endless Listening: the host's short notes about the songs coming up. On by default. */
    val endlessHostNotesFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.ENDLESS_HOST_NOTES] ?: true }

    suspend fun setEndlessHostNotes(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.ENDLESS_HOST_NOTES] = enabled }
    }

    /** Endless Listening: the host says its notes aloud between songs. Off by default; the system voice is not touched while it is off. */
    val endlessSpokenNotesFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.ENDLESS_SPOKEN_NOTES] ?: false }

    suspend fun setEndlessSpokenNotes(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.ENDLESS_SPOKEN_NOTES] = enabled }
    }

    /** 0 Familiar, 1 Blend (default), 2 Discover. */
    val brainNoveltyFlow: Flow<Int> =
        pref { it[PreferencesKeys.BRAIN_NOVELTY] ?: 1 }

    suspend fun setBrainNovelty(level: Int) {
        dataStore.edit { it[PreferencesKeys.BRAIN_NOVELTY] = level }
    }

    /** Set by the setup page's "Import your listening history" link; Home opens the import once and clears it. */
    val pendingHistoryImportFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.BRAIN_PENDING_HISTORY_IMPORT] ?: false }

    suspend fun setPendingHistoryImport(pending: Boolean) {
        dataStore.edit { it[PreferencesKeys.BRAIN_PENDING_HISTORY_IMPORT] = pending }
    }

    /** 0 legacy, 1 brain (default): the engine that ranks Daily Mix and Your Mix. */
    val brainEngineFlow: Flow<Int> =
        pref { it[PreferencesKeys.BRAIN_ENGINE] ?: 1 }

    suspend fun setBrainEngine(engine: Int) {
        dataStore.edit { it[PreferencesKeys.BRAIN_ENGINE] = engine }
    }

    val brainRefreshEnabledFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.BRAIN_REFRESH_ENABLED] ?: true }

    suspend fun setBrainRefreshEnabled(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.BRAIN_REFRESH_ENABLED] = enabled }
    }

    /** "Let Taizo help the engine" (stage 4, docs/brain-spec.md, 9.4 batch jobs): off unless the listener turns it on. */
    val brainAssistHelpEnabledFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.BRAIN_ASSIST_HELP_ENABLED] ?: false }

    suspend fun setBrainAssistHelpEnabled(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.BRAIN_ASSIST_HELP_ENABLED] = enabled }
    }

    /**
     * One off switch per open-data knowledge source (docs/brain-spec.md, 3.7 "Switches"; owner decision on third-party terms):
     * `deezer`, `musicbrainz`, `listenbrainz`, `wikidata`, `itunes`. Default on while the testers are friends and nothing in the
     * brain is paid.
     */
    fun brainSourceEnabledFlow(source: String): Flow<Boolean> =
        pref { it[androidx.datastore.preferences.core.booleanPreferencesKey("brain_source_$source")] ?: true }

    suspend fun setBrainSourceEnabled(source: String, enabled: Boolean) {
        dataStore.edit { it[androidx.datastore.preferences.core.booleanPreferencesKey("brain_source_$source")] = enabled }
    }

    /**
     * "Use my Spotify music to shape picks" (docs/brain-spec.md, 15, owner question 1): the Spotify facts the
     * brain keeps, and the likes, top lists, follows and imported Spotify plays it counts. Off removes them
     * from the picks at the next rebuild. Default on.
     */
    val brainSpotifyShapesPicksFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.BRAIN_SPOTIFY_SHAPES_PICKS] ?: true }

    suspend fun setBrainSpotifyShapesPicks(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.BRAIN_SPOTIFY_SHAPES_PICKS] = enabled }
    }

    /**
     * True once the brain has had played tracks to rank by. A cheap marker so that app start can tell
     * whether the brain may own the mixes without opening `brain.db` or loading its state.
     */
    val brainStateSeenFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.BRAIN_STATE_SEEN] ?: false }

    suspend fun setBrainStateSeen() {
        dataStore.edit { it[PreferencesKeys.BRAIN_STATE_SEEN] = true }
    }

    val resumeOnHeadsetReconnectFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.RESUME_ON_HEADSET_RECONNECT] ?: false }

    suspend fun setResumeOnHeadsetReconnect(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.RESUME_ON_HEADSET_RECONNECT] = enabled }
    }

    val showQueueHistoryFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.SHOW_QUEUE_HISTORY] ?: false }

    suspend fun setShowQueueHistory(show: Boolean) {
        dataStore.edit { it[PreferencesKeys.SHOW_QUEUE_HISTORY] = show }
    }

    private fun decodeQueueSnapshot(raw: String?): PlaybackQueueSnapshot? =
        raw?.let { runCatching { json.decodeFromString<PlaybackQueueSnapshot>(it) }.getOrNull() }

    val playbackQueueSnapshotFlow: Flow<PlaybackQueueSnapshot?> =
        queueDataStore.prefFlow { preferences -> decodeQueueSnapshot(preferences[PreferencesKeys.PLAYBACK_QUEUE_SNAPSHOT]) }

    private val queueMigrationLock = Mutex()
    @Volatile private var queueMigrated = false

    /**
     * One-time move of a queue saved by an earlier version, from the `settings` key to the queue store.
     * Write first, remove second: a crash in between leaves the queue in both places (never in neither),
     * and the next call finishes the job. A queue already present in the new store is newer and wins.
     */
    private suspend fun migrateLegacyQueueSnapshot() {
        if (queueMigrated || queueDataStore === dataStore) return
        queueMigrationLock.withLock {
            if (queueMigrated) return
            val legacy = dataStore.data.first()[PreferencesKeys.PLAYBACK_QUEUE_SNAPSHOT]
            if (legacy != null) {
                queueDataStore.edit { preferences ->
                    if (preferences[PreferencesKeys.PLAYBACK_QUEUE_SNAPSHOT] == null) {
                        preferences[PreferencesKeys.PLAYBACK_QUEUE_SNAPSHOT] = legacy
                    }
                }
                dataStore.edit { preferences -> preferences.remove(PreferencesKeys.PLAYBACK_QUEUE_SNAPSHOT) }
            }
            queueMigrated = true
        }
    }

    suspend fun getPlaybackQueueSnapshotOnce(): PlaybackQueueSnapshot? {
        // A failed move is retried next time; meanwhile the queue is still readable from where it was.
        runCatching { migrateLegacyQueueSnapshot() }
        return withContext(Dispatchers.Default) {
            playbackQueueSnapshotFlow.first()
                ?: if (queueDataStore !== dataStore) {
                    decodeQueueSnapshot(dataStore.data.first()[PreferencesKeys.PLAYBACK_QUEUE_SNAPSHOT])
                } else {
                    null
                }
        }
    }

    suspend fun setPlaybackQueueSnapshot(snapshot: PlaybackQueueSnapshot?) {
        runCatching { migrateLegacyQueueSnapshot() }
        // Encoded before the store's single writer is entered, so the multi-MB string is not built inside it.
        val encoded = if (snapshot == null || snapshot.items.isEmpty()) {
            null
        } else {
            withContext(Dispatchers.Default) { json.encodeToString(snapshot) }
        }
        queueDataStore.edit { preferences ->
            if (encoded == null) {
                preferences.remove(PreferencesKeys.PLAYBACK_QUEUE_SNAPSHOT)
            } else {
                preferences[PreferencesKeys.PLAYBACK_QUEUE_SNAPSHOT] = encoded
            }
        }
    }

    /** The queue store holds nothing but the queue: a settings reset / restore that wipes the queue key wipes it. */
    private suspend fun clearQueueStore() {
        if (queueDataStore !== dataStore) queueDataStore.edit { it.clear() }
    }

    // ─── Full player loading tweaks ───────────────────────────────────────────

    val showPlayerFileInfoFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.FULL_PLAYER_SHOW_FILE_INFO] ?: true }

    suspend fun setShowPlayerFileInfo(show: Boolean) {
        dataStore.edit { it[PreferencesKeys.FULL_PLAYER_SHOW_FILE_INFO] = show }
    }

    val fullPlayerLoadingTweaksFlow: Flow<FullPlayerLoadingTweaks> =
        pref { preferences ->
            val delayAlbum = preferences[PreferencesKeys.FULL_PLAYER_DELAY_ALBUM] ?: true
            val delayMetadata = preferences[PreferencesKeys.FULL_PLAYER_DELAY_METADATA] ?: true
            val delayProgress = preferences[PreferencesKeys.FULL_PLAYER_DELAY_PROGRESS] ?: true
            val delayControls = preferences[PreferencesKeys.FULL_PLAYER_DELAY_CONTROLS] ?: true
            FullPlayerLoadingTweaks(
                delayAll = delayAlbum && delayMetadata && delayProgress && delayControls,
                delayAlbumCarousel = delayAlbum,
                delaySongMetadata = delayMetadata,
                delayProgressBar = delayProgress,
                delayControls = delayControls,
                showPlaceholders = preferences[PreferencesKeys.FULL_PLAYER_PLACEHOLDERS] ?: true,
                transparentPlaceholders =
                    preferences[PreferencesKeys.FULL_PLAYER_PLACEHOLDER_TRANSPARENT] ?: false,
                applyPlaceholdersOnClose =
                    preferences[PreferencesKeys.FULL_PLAYER_PLACEHOLDERS_ON_CLOSE] ?: false,
                switchOnDragRelease =
                    preferences[PreferencesKeys.FULL_PLAYER_SWITCH_ON_DRAG_RELEASE] ?: true,
                contentAppearThresholdPercent =
                    preferences[PreferencesKeys.FULL_PLAYER_DELAY_THRESHOLD] ?: 98,
                contentCloseThresholdPercent =
                    preferences[PreferencesKeys.FULL_PLAYER_CLOSE_THRESHOLD] ?: 0
            )
        }

    /** Sets all four delay flags to [enabled] atomically. */
    suspend fun setDelayAllFullPlayerContent(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.FULL_PLAYER_DELAY_ALBUM] = enabled
            preferences[PreferencesKeys.FULL_PLAYER_DELAY_METADATA] = enabled
            preferences[PreferencesKeys.FULL_PLAYER_DELAY_PROGRESS] = enabled
            preferences[PreferencesKeys.FULL_PLAYER_DELAY_CONTROLS] = enabled
        }
    }

    suspend fun setDelayAlbumCarousel(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.FULL_PLAYER_DELAY_ALBUM] = enabled }
    }

    suspend fun setDelaySongMetadata(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.FULL_PLAYER_DELAY_METADATA] = enabled }
    }

    suspend fun setDelayProgressBar(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.FULL_PLAYER_DELAY_PROGRESS] = enabled }
    }

    suspend fun setDelayControls(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.FULL_PLAYER_DELAY_CONTROLS] = enabled }
    }

    suspend fun setFullPlayerPlaceholders(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.FULL_PLAYER_PLACEHOLDERS] = enabled
            if (!enabled) preferences[PreferencesKeys.FULL_PLAYER_PLACEHOLDER_TRANSPARENT] = false
        }
    }

    suspend fun setTransparentPlaceholders(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.FULL_PLAYER_PLACEHOLDER_TRANSPARENT] = enabled }
    }

    suspend fun setFullPlayerPlaceholdersOnClose(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.FULL_PLAYER_PLACEHOLDERS_ON_CLOSE] = enabled }
    }

    suspend fun setFullPlayerSwitchOnDragRelease(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.FULL_PLAYER_SWITCH_ON_DRAG_RELEASE] = enabled }
    }

    suspend fun setFullPlayerAppearThreshold(thresholdPercent: Int) {
        dataStore.edit {
            it[PreferencesKeys.FULL_PLAYER_DELAY_THRESHOLD] = thresholdPercent.coerceIn(0, 100)
        }
    }

    suspend fun setFullPlayerCloseThreshold(thresholdPercent: Int) {
        dataStore.edit {
            it[PreferencesKeys.FULL_PLAYER_CLOSE_THRESHOLD] = thresholdPercent.coerceIn(0, 100)
        }
    }

    /** Removes the deprecated player sheet V2 preference key. */
    suspend fun clearDeprecatedPlayerSheetPreference() {
        dataStore.edit { it.remove(PreferencesKeys.USE_PLAYER_SHEET_V2) }
    }

    // ─── Transitions ──────────────────────────────────────────────────────────

    val globalTransitionSettingsFlow: Flow<TransitionSettings> =
        pref { preferences ->
            val duration = (preferences[PreferencesKeys.CROSSFADE_DURATION] ?: 2000).coerceIn(1000, 12000)
            val settings = decodeJsonPref(preferences, PreferencesKeys.GLOBAL_TRANSITION_SETTINGS, TransitionSettings())
            settings.copy(durationMs = duration)
        }

    suspend fun saveGlobalTransitionSettings(settings: TransitionSettings) {
        dataStore.edit { it[PreferencesKeys.GLOBAL_TRANSITION_SETTINGS] = json.encodeToString(settings) }
    }

    // ─── Favorites ────────────────────────────────────────────────────────────

    val favoriteSongIdsFlow: Flow<Set<String>> =
        pref { it[PreferencesKeys.FAVORITE_SONG_IDS] ?: emptySet() }

    /**
     * Adds or removes [songId] from favorites depending on [isFavorite].
     * Prefer this over [toggleFavoriteSong] when the desired state is known.
     */
    suspend fun setFavoriteSong(songId: String, isFavorite: Boolean) {
        dataStore.edit { preferences ->
            val current = preferences[PreferencesKeys.FAVORITE_SONG_IDS] ?: emptySet()
            preferences[PreferencesKeys.FAVORITE_SONG_IDS] =
                if (isFavorite) current + songId else current - songId
        }
    }

    /** Toggles [songId] in the favorites set. */
    suspend fun toggleFavoriteSong(songId: String) {
        dataStore.edit { preferences ->
            val current = preferences[PreferencesKeys.FAVORITE_SONG_IDS] ?: emptySet()
            preferences[PreferencesKeys.FAVORITE_SONG_IDS] =
                if (songId in current) current - songId else current + songId
        }
    }

    suspend fun clearFavoriteSongIds() {
        dataStore.edit { it[PreferencesKeys.FAVORITE_SONG_IDS] = emptySet() }
    }

    // ─── Playlists ────────────────────────────────────────────────────────────

    val playlistSongOrderModesFlow: Flow<Map<String, String>> =
        pref { preferences ->
            decodeJsonPref(preferences, PreferencesKeys.PLAYLIST_SONG_ORDER_MODES, emptyMap())
        }

    suspend fun setPlaylistSongOrderMode(playlistId: String, modeValue: String) {
        editJsonMap<String>(PreferencesKeys.PLAYLIST_SONG_ORDER_MODES) { put(playlistId, modeValue) }
    }

    suspend fun setPlaylistSongOrderModes(modes: Map<String, String>) {
        dataStore.edit { preferences ->
            if (modes.isEmpty()) {
                preferences.remove(PreferencesKeys.PLAYLIST_SONG_ORDER_MODES)
            } else {
                preferences[PreferencesKeys.PLAYLIST_SONG_ORDER_MODES] = json.encodeToString(modes)
            }
        }
    }

    suspend fun clearPlaylistSongOrderMode(playlistId: String) {
        editJsonMap<String>(PreferencesKeys.PLAYLIST_SONG_ORDER_MODES) { remove(playlistId) }
    }

    // Legacy DataStore playlist payload kept only for one-time migration and old backup compatibility.
    val legacyUserPlaylistsFlow: Flow<List<Playlist>> =
        pref { preferences ->
            decodeJsonPref(preferences, PreferencesKeys.USER_PLAYLISTS, emptyList())
        }

    suspend fun getLegacyUserPlaylistsOnce(): List<Playlist> = legacyUserPlaylistsFlow.first()

    suspend fun clearLegacyUserPlaylists() {
        dataStore.edit { it.remove(PreferencesKeys.USER_PLAYLISTS) }
    }

    // ─── Directories ──────────────────────────────────────────────────────────

    val allowedDirectoriesFlow: Flow<Set<String>> =
        pref { it[PreferencesKeys.ALLOWED_DIRECTORIES] ?: emptySet() }.distinctUntilChanged()

    val blockedDirectoriesFlow: Flow<Set<String>> =
        pref { it[PreferencesKeys.BLOCKED_DIRECTORIES] ?: emptySet() }.distinctUntilChanged()

    suspend fun updateAllowedDirectories(allowedPaths: Set<String>) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.ALLOWED_DIRECTORIES] = allowedPaths
            preferences[PreferencesKeys.LAST_SYNC_TIMESTAMP] = 0L
            preferences[PreferencesKeys.DIRECTORY_RULES_VERSION] =
                incrementWrapped(preferences[PreferencesKeys.DIRECTORY_RULES_VERSION])
        }
    }

    suspend fun updateDirectorySelections(allowedPaths: Set<String>, blockedPaths: Set<String>) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.ALLOWED_DIRECTORIES] = allowedPaths
            preferences[PreferencesKeys.BLOCKED_DIRECTORIES] = blockedPaths
            preferences[PreferencesKeys.LAST_SYNC_TIMESTAMP] = 0L
            preferences[PreferencesKeys.DIRECTORY_RULES_VERSION] =
                incrementWrapped(preferences[PreferencesKeys.DIRECTORY_RULES_VERSION])
        }
    }

    // ─── Blocked artists ──────────────────────────────────────────────────────

    val blockedArtistsFlow: Flow<List<com.theveloper.pixelplay.data.blocking.BlockedArtist>> =
        pref { it[PreferencesKeys.BLOCKED_ARTISTS] ?: emptySet() }.map { raw ->
            raw.mapNotNull(com.theveloper.pixelplay.data.blocking.BlockedArtistCodec::decode)
        }.distinctUntilChanged()

    suspend fun blockArtist(artist: com.theveloper.pixelplay.data.blocking.BlockedArtist) {
        dataStore.edit { preferences ->
            val current = preferences[PreferencesKeys.BLOCKED_ARTISTS] ?: emptySet()
            // One entry per artist id: re-blocking refreshes the stored name.
            val kept = current.filterNot {
                com.theveloper.pixelplay.data.blocking.BlockedArtistCodec.decode(it)?.id == artist.id
            }
            preferences[PreferencesKeys.BLOCKED_ARTISTS] =
                (kept + com.theveloper.pixelplay.data.blocking.BlockedArtistCodec.encode(artist)).toSet()
        }
    }

    suspend fun unblockArtist(artistId: Long, name: String? = null) {
        val foldedName = com.theveloper.pixelplay.data.text.FoldedText.fold(name)
        dataStore.edit { preferences ->
            val current = preferences[PreferencesKeys.BLOCKED_ARTISTS] ?: return@edit
            preferences[PreferencesKeys.BLOCKED_ARTISTS] = current.filterNot {
                com.theveloper.pixelplay.data.blocking.BlockedArtistCodec.decode(it)?.let { entry -> entry.id == artistId || (foldedName.isNotEmpty() && com.theveloper.pixelplay.data.text.FoldedText.fold(entry.name) == foldedName) } == true
            }.toSet()
        }
    }

    suspend fun unblockAllArtists() {
        dataStore.edit { it.remove(PreferencesKeys.BLOCKED_ARTISTS) }
    }

    // ─── Player gestures ──────────────────────────────────────────────────────

    val playerGesturesFlow: Flow<PlayerGestureSettings> = pref { p ->
        val d = PlayerGestureSettings()
        PlayerGestureSettings(
            playerSwipeSkip = p[PreferencesKeys.GESTURE_PLAYER_SWIPE] ?: d.playerSwipeSkip,
            playerDoubleTapLike = p[PreferencesKeys.GESTURE_PLAYER_DOUBLE_TAP] ?: d.playerDoubleTapLike,
            playerLongPressActions = p[PreferencesKeys.GESTURE_PLAYER_LONG_PRESS] ?: d.playerLongPressActions,
            miniSwipeSkip = p[PreferencesKeys.GESTURE_MINI_SWIPE] ?: d.miniSwipeSkip,
            miniSwipeUpOpen = p[PreferencesKeys.GESTURE_MINI_SWIPE_UP] ?: d.miniSwipeUpOpen,
            miniLongPressActions = p[PreferencesKeys.GESTURE_MINI_LONG_PRESS] ?: d.miniLongPressActions,
            rowSwipeQueue = p[PreferencesKeys.GESTURE_ROW_SWIPE] ?: d.rowSwipeQueue,
        )
    }

    suspend fun setPlayerGesture(gesture: PlayerGesture, enabled: Boolean) {
        val key = when (gesture) {
            PlayerGesture.PLAYER_SWIPE_SKIP -> PreferencesKeys.GESTURE_PLAYER_SWIPE
            PlayerGesture.PLAYER_DOUBLE_TAP_LIKE -> PreferencesKeys.GESTURE_PLAYER_DOUBLE_TAP
            PlayerGesture.PLAYER_LONG_PRESS -> PreferencesKeys.GESTURE_PLAYER_LONG_PRESS
            PlayerGesture.MINI_SWIPE_SKIP -> PreferencesKeys.GESTURE_MINI_SWIPE
            PlayerGesture.MINI_SWIPE_UP -> PreferencesKeys.GESTURE_MINI_SWIPE_UP
            PlayerGesture.MINI_LONG_PRESS -> PreferencesKeys.GESTURE_MINI_LONG_PRESS
            PlayerGesture.ROW_SWIPE_QUEUE -> PreferencesKeys.GESTURE_ROW_SWIPE
        }
        dataStore.edit { it[key] = enabled }
    }

    // ─── Music haptics ────────────────────────────────────────────────────────

    val musicHapticsFlow: Flow<MusicHapticsSettings> = pref { p ->
        MusicHapticsSettings(
            enabled = p[PreferencesKeys.MUSIC_HAPTICS_ENABLED] ?: false,
            strengthPercent = (p[PreferencesKeys.MUSIC_HAPTICS_STRENGTH] ?: MusicHapticsSettings.DEFAULT_STRENGTH)
                .coerceIn(MusicHapticsSettings.MIN_STRENGTH, MusicHapticsSettings.MAX_STRENGTH),
            follows = MusicHapticsFollows.fromKey(p[PreferencesKeys.MUSIC_HAPTICS_FOLLOWS]),
            engine = MusicHapticsEngineChoice.fromKey(p[PreferencesKeys.MUSIC_HAPTICS_ENGINE]),
        )
    }

    suspend fun setMusicHapticsEnabled(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.MUSIC_HAPTICS_ENABLED] = enabled }
    }

    suspend fun setMusicHapticsStrength(percent: Int) {
        dataStore.edit {
            it[PreferencesKeys.MUSIC_HAPTICS_STRENGTH] =
                percent.coerceIn(MusicHapticsSettings.MIN_STRENGTH, MusicHapticsSettings.MAX_STRENGTH)
        }
    }

    suspend fun setMusicHapticsEngine(engine: MusicHapticsEngineChoice) {
        dataStore.edit { it[PreferencesKeys.MUSIC_HAPTICS_ENGINE] = engine.key }
    }

    suspend fun setMusicHapticsFollows(follows: MusicHapticsFollows) {
        dataStore.edit { it[PreferencesKeys.MUSIC_HAPTICS_FOLLOWS] = follows.key }
    }

    // ─── Library sync ─────────────────────────────────────────────────────────

    val lastSyncTimestampFlow: Flow<Long> =
        pref { it[PreferencesKeys.LAST_SYNC_TIMESTAMP] ?: 0L }

    val directoryRulesVersionFlow: Flow<Int> =
        pref { it[PreferencesKeys.DIRECTORY_RULES_VERSION] ?: 0 }

    val lastAppliedDirectoryRulesVersionFlow: Flow<Int> =
        pref { it[PreferencesKeys.LAST_APPLIED_DIRECTORY_RULES_VERSION] ?: 0 }

    suspend fun getLastSyncTimestamp(): Long = lastSyncTimestampFlow.first()
    suspend fun getDirectoryRulesVersion(): Int = directoryRulesVersionFlow.first()
    suspend fun getLastAppliedDirectoryRulesVersion(): Int =
        lastAppliedDirectoryRulesVersionFlow.first()

    suspend fun setLastSyncTimestamp(timestamp: Long) {
        dataStore.edit { it[PreferencesKeys.LAST_SYNC_TIMESTAMP] = timestamp }
    }

suspend fun markDirectoryRulesVersionApplied(version: Int) {
        dataStore.edit { it[PreferencesKeys.LAST_APPLIED_DIRECTORY_RULES_VERSION] = version }
    }

    val dailyMixSongIdsFlow: Flow<List<String>> =
            dataStore.prefFlow { preferences ->
                val jsonString = preferences[PreferencesKeys.DAILY_MIX_SONG_IDS]
                if (jsonString != null) {
                    try {
                        json.decodeFromString<List<String>>(jsonString)
                    } catch (e: Exception) {
                        emptyList()
                    }
                } else {
                    emptyList()
                }
            }

    suspend fun saveDailyMixSongIds(songIds: List<String>) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.DAILY_MIX_SONG_IDS] = json.encodeToString(songIds)
        }
    }

    val yourMixSongIdsFlow: Flow<List<String>> =
            dataStore.prefFlow { preferences ->
                val jsonString = preferences[PreferencesKeys.YOUR_MIX_SONG_IDS]
                if (jsonString != null) {
                    try {
                        json.decodeFromString<List<String>>(jsonString)
                    } catch (e: Exception) {
                        emptyList()
                    }
                } else {
                    emptyList()
                }
            }

    suspend fun saveYourMixSongIds(songIds: List<String>) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.YOUR_MIX_SONG_IDS] = json.encodeToString(songIds)
        }
    }

    val isGenreGridViewFlow: Flow<Boolean> =
        dataStore.prefFlow { preferences ->
            preferences[PreferencesKeys.IS_GENRE_GRID_VIEW] ?: true
        }

    suspend fun setGenreGridView(isGrid: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.IS_GENRE_GRID_VIEW] = isGrid
        }
    }

    val isAlbumsListViewFlow: Flow<Boolean> =
        dataStore.prefFlow { preferences ->
            preferences[PreferencesKeys.IS_ALBUMS_LIST_VIEW] ?: false
        }

    suspend fun setAlbumsListView(isList: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.IS_ALBUMS_LIST_VIEW] = isList
            preferences[PreferencesKeys.IS_ALBUMS_COVER_FLOW] = false
        }
    }

    val isArtistsListViewFlow: Flow<Boolean> =
        dataStore.prefFlow { preferences -> preferences[PreferencesKeys.IS_ARTISTS_LIST_VIEW] ?: false }

    suspend fun setArtistsListView(isList: Boolean) {
        dataStore.edit { preferences -> preferences[PreferencesKeys.IS_ARTISTS_LIST_VIEW] = isList }
    }

    val isPlaylistsListViewFlow: Flow<Boolean> =
        dataStore.prefFlow { preferences -> preferences[PreferencesKeys.IS_PLAYLISTS_LIST_VIEW] ?: false }

    suspend fun setPlaylistsListView(isList: Boolean) {
        dataStore.edit { preferences -> preferences[PreferencesKeys.IS_PLAYLISTS_LIST_VIEW] = isList }
    }

    val isAlbumsCoverFlowFlow: Flow<Boolean> =
        dataStore.prefFlow { preferences ->
            preferences[PreferencesKeys.IS_ALBUMS_COVER_FLOW] ?: false
        }

    suspend fun setAlbumsCoverFlow(on: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.IS_ALBUMS_COVER_FLOW] = on
        }
    }

    val lastDailyMixUpdateFlow: Flow<Long> =
            dataStore.prefFlow { preferences ->
                preferences[PreferencesKeys.LAST_DAILY_MIX_UPDATE] ?: 0L
            }

    suspend fun saveLastDailyMixUpdateTimestamp(timestamp: Long) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.LAST_DAILY_MIX_UPDATE] = timestamp
        }
    }

    val minSongDurationFlow: Flow<Int> =
        dataStore.prefFlow { preferences ->
            (preferences[PreferencesKeys.MIN_SONG_DURATION] ?: 10000).coerceIn(0, 120000)
        }

    suspend fun setMinSongDuration(durationMs: Int) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.MIN_SONG_DURATION] = durationMs.coerceIn(0, 120000)
        }
    }

    suspend fun getMinSongDuration(): Int {
        return minSongDurationFlow.first()
    }

    val minTracksPerAlbumFlow: Flow<Int> =
        dataStore.prefFlow { preferences ->
            preferences[PreferencesKeys.MIN_TRACKS_PER_ALBUM] ?: 1
        }

    suspend fun setMinTracksPerAlbum(minTracks: Int) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.MIN_TRACKS_PER_ALBUM] = minTracks
        }
    }

    val replayGainEnabledFlow: Flow<Boolean> =
        dataStore.prefFlow { preferences ->
            preferences[PreferencesKeys.REPLAYGAIN_ENABLED] ?: false
        }

    val replayGainUseAlbumGainFlow: Flow<Boolean> =
        dataStore.prefFlow { preferences ->
            preferences[PreferencesKeys.REPLAYGAIN_USE_ALBUM_GAIN] ?: false
        }

    suspend fun setReplayGainEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.REPLAYGAIN_ENABLED] = enabled
        }
    }

    suspend fun setReplayGainUseAlbumGain(useAlbumGain: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.REPLAYGAIN_USE_ALBUM_GAIN] = useAlbumGain
        }
    }

    // ─── Pause on volume zero ─────────────────────────────────────────────────

    val pauseOnVolumeZeroFlow: Flow<Boolean> =
        dataStore.prefFlow { preferences ->
            preferences[PreferencesKeys.PAUSE_ON_VOLUME_ZERO] ?: false
        }

    suspend fun setPauseOnVolumeZero(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.PAUSE_ON_VOLUME_ZERO] = enabled
        }
    }

    val showScrollbarFlow: Flow<Boolean> =
        dataStore.prefFlow { preferences ->
            preferences[PreferencesKeys.SHOW_SCROLLBAR] ?: true
        }

    suspend fun setShowScrollbar(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.SHOW_SCROLLBAR] = enabled
        }
    }

    // ─── Sort options ─────────────────────────────────────────────────────────

    // The library lists default to "Date added, newest first" (Hoa, 2026-10-26). Playlists have no "added", so
    // theirs is "Date created"; liked songs keep "Date liked". Only a list nobody chose a sort for uses the default.
    val songsSortOptionFlow: Flow<String> =
        pref { librarySortKey(it, PreferencesKeys.SONGS_SORT_OPTION, SortOption.SONGS, SortOption.SongTitleAZ, SortOption.SongDateAdded) }

    val albumsSortOptionFlow: Flow<String> =
        pref { librarySortKey(it, PreferencesKeys.ALBUMS_SORT_OPTION, SortOption.ALBUMS, SortOption.AlbumTitleAZ, SortOption.AlbumDateAdded) }

    val artistsSortOptionFlow: Flow<String> =
        pref { librarySortKey(it, PreferencesKeys.ARTISTS_SORT_OPTION, SortOption.ARTISTS, SortOption.ArtistNameAZ, SortOption.ArtistDateAdded) }

    val playlistsSortOptionFlow: Flow<String> =
        pref { librarySortKey(it, PreferencesKeys.PLAYLISTS_SORT_OPTION, SortOption.PLAYLISTS, SortOption.PlaylistNameAZ, SortOption.PlaylistDateCreated) }

    val foldersSortOptionFlow: Flow<String> =
        pref { SortOption.fromStorageKey(it[PreferencesKeys.FOLDERS_SORT_OPTION], SortOption.FOLDERS, SortOption.FolderNameAZ).storageKey }

    val likedSongsSortOptionFlow: Flow<String> =
        pref { SortOption.fromStorageKey(it[PreferencesKeys.LIKED_SONGS_SORT_OPTION], SortOption.LIKED, SortOption.LikedSongDateLiked).storageKey }

    suspend fun setSongsSortOption(optionKey: String) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.SONGS_SORT_OPTION] = optionKey
            preferences[PreferencesKeys.SONGS_SORT_OPTION_MIGRATED] = true
        }
    }

    suspend fun setAlbumsSortOption(optionKey: String) {
        dataStore.edit { it[PreferencesKeys.ALBUMS_SORT_OPTION] = optionKey }
    }

    suspend fun setArtistsSortOption(optionKey: String) {
        dataStore.edit { it[PreferencesKeys.ARTISTS_SORT_OPTION] = optionKey }
    }

    suspend fun setPlaylistsSortOption(optionKey: String) {
        dataStore.edit { it[PreferencesKeys.PLAYLISTS_SORT_OPTION] = optionKey }
    }

    suspend fun setFoldersSortOption(optionKey: String) {
        dataStore.edit { it[PreferencesKeys.FOLDERS_SORT_OPTION] = optionKey }
    }

    suspend fun setLikedSongsSortOption(optionKey: String) {
        dataStore.edit { it[PreferencesKeys.LIKED_SONGS_SORT_OPTION] = optionKey }
    }

    /**
     * The stored sort for a library list, or [newDefault] when none was chosen. Until [ensureLibrarySortDefaults] has
     * run once, a stored [legacyDefault] is not a choice either: older builds wrote their default (A-Z) into the
     * store, so it can't be told apart from a pick and is treated as unset. Reading it here (not only in the
     * migration) keeps the first launch consistent whichever of the two runs first.
     */
    private fun librarySortKey(
        preferences: Preferences,
        key: Preferences.Key<String>,
        allowed: Collection<SortOption>,
        legacyDefault: SortOption,
        newDefault: SortOption
    ): String {
        val raw = preferences[key]
        if (preferences[PreferencesKeys.SORT_DEFAULT_DATE_ADDED_APPLIED] != true && isLegacyDefault(raw, legacyDefault)) {
            return newDefault.storageKey
        }
        return SortOption.fromStorageKey(raw, allowed, newDefault).storageKey
    }

    private fun isLegacyDefault(raw: String?, legacyDefault: SortOption): Boolean =
        raw == legacyDefault.storageKey || raw == legacyDefault.displayName

    /**
     * One time: drops the old A-Z defaults that earlier builds stored, so the new default (date added, newest
     * first) applies. After that it only repairs a stored value that is no longer a valid option; it never writes
     * a sort for a list nobody chose one for. (Someone who had deliberately picked A-Z before this change has to
     * pick it once more: it can't be told from the stored default.)
     */
    suspend fun ensureLibrarySortDefaults() {
        dataStore.edit { preferences ->
            if (preferences[PreferencesKeys.SORT_DEFAULT_DATE_ADDED_APPLIED] != true) {
                fun dropLegacy(key: Preferences.Key<String>, legacyDefault: SortOption) {
                    if (isLegacyDefault(preferences[key], legacyDefault)) preferences.remove(key)
                }
                dropLegacy(PreferencesKeys.SONGS_SORT_OPTION, SortOption.SongTitleAZ)
                dropLegacy(PreferencesKeys.ALBUMS_SORT_OPTION, SortOption.AlbumTitleAZ)
                dropLegacy(PreferencesKeys.ARTISTS_SORT_OPTION, SortOption.ArtistNameAZ)
                dropLegacy(PreferencesKeys.PLAYLISTS_SORT_OPTION, SortOption.PlaylistNameAZ)
                preferences[PreferencesKeys.SORT_DEFAULT_DATE_ADDED_APPLIED] = true
            }

            migrateSortPreference(preferences, PreferencesKeys.SONGS_SORT_OPTION, SortOption.SONGS, SortOption.SongDateAdded)
            migrateSortPreference(preferences, PreferencesKeys.ALBUMS_SORT_OPTION, SortOption.ALBUMS, SortOption.AlbumDateAdded)
            migrateSortPreference(preferences, PreferencesKeys.ARTISTS_SORT_OPTION, SortOption.ARTISTS, SortOption.ArtistDateAdded)
            migrateSortPreference(preferences, PreferencesKeys.PLAYLISTS_SORT_OPTION, SortOption.PLAYLISTS, SortOption.PlaylistDateCreated)
            migrateSortPreference(preferences, PreferencesKeys.FOLDERS_SORT_OPTION, SortOption.FOLDERS, SortOption.FolderNameAZ)
            migrateSortPreference(preferences, PreferencesKeys.LIKED_SONGS_SORT_OPTION, SortOption.LIKED, SortOption.LikedSongDateLiked)
        }
    }

    private fun migrateSortPreference(
        preferences: MutablePreferences,
        key: Preferences.Key<String>,
        allowed: Collection<SortOption>,
        fallback: SortOption
    ) {
        val raw = preferences[key] ?: return
        val resolved = SortOption.fromStorageKey(raw, allowed, fallback)
        if (raw != resolved.storageKey) preferences[key] = resolved.storageKey
    }

    // ─── Library UI state ─────────────────────────────────────────────────────

    val lastLibraryTabIndexFlow: Flow<Int> =
        pref { it[PreferencesKeys.LAST_LIBRARY_TAB_INDEX] ?: 0 }

    suspend fun saveLastLibraryTabIndex(tabIndex: Int) {
        dataStore.edit { it[PreferencesKeys.LAST_LIBRARY_TAB_INDEX] = tabIndex }
    }

    val lastStorageFilterFlow: Flow<StorageFilter> =
        pref { preferences ->
            when (preferences[PreferencesKeys.LAST_STORAGE_FILTER]) {
                "ONLINE"  -> StorageFilter.ONLINE
                "OFFLINE" -> StorageFilter.OFFLINE
                else      -> StorageFilter.ALL
            }
        }

    suspend fun saveLastStorageFilter(filter: StorageFilter) {
        dataStore.edit { it[PreferencesKeys.LAST_STORAGE_FILTER] = filter.name }
    }

    val mockGenresEnabledFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.MOCK_GENRES_ENABLED] ?: false }

    suspend fun setMockGenresEnabled(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.MOCK_GENRES_ENABLED] = enabled }
    }

    val libraryTabsOrderFlow: Flow<String?> =
        pref { it[PreferencesKeys.LIBRARY_TABS_ORDER] }

    suspend fun saveLibraryTabsOrder(order: String) {
        dataStore.edit { it[PreferencesKeys.LIBRARY_TABS_ORDER] = order }
    }

    suspend fun resetLibraryTabsOrder() {
        dataStore.edit { it.remove(PreferencesKeys.LIBRARY_TABS_ORDER) }
    }

    suspend fun migrateTabOrder() {
        dataStore.edit { preferences ->
            val orderJson = preferences[PreferencesKeys.LIBRARY_TABS_ORDER] ?: return@edit
            val order = runCatching {
                json.decodeFromString<MutableList<String>>(orderJson)
            }.getOrNull() ?: return@edit  // Abort on malformed data; don't overwrite user data.

            if ("FOLDERS" !in order) {
                val insertAfter = order.indexOf("LIKED").takeIf { it != -1 } ?: order.lastIndex
                order.add(insertAfter + 1, "FOLDERS")
                preferences[PreferencesKeys.LIBRARY_TABS_ORDER] = json.encodeToString(order)
            }
        }
    }

    val isFolderFilterActiveFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.IS_FOLDER_FILTER_ACTIVE] ?: false }

    suspend fun setFolderFilterActive(isActive: Boolean) {
        dataStore.edit { it[PreferencesKeys.IS_FOLDER_FILTER_ACTIVE] = isActive }
    }

    val isFoldersPlaylistViewFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.IS_FOLDERS_PLAYLIST_VIEW] ?: false }

    suspend fun setFoldersPlaylistView(isPlaylistView: Boolean) {
        dataStore.edit { it[PreferencesKeys.IS_FOLDERS_PLAYLIST_VIEW] = isPlaylistView }
    }

    val hideLocalMediaFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.HIDE_LOCAL_MEDIA] ?: false }.distinctUntilChanged()

    suspend fun setHideLocalMedia(hide: Boolean) {
        dataStore.edit { it[PreferencesKeys.HIDE_LOCAL_MEDIA] = hide }
    }

    val foldersSourceFlow: Flow<FolderSource> =
        pref { FolderSource.fromStorageKey(it[PreferencesKeys.FOLDERS_SOURCE]) }

    suspend fun setFoldersSource(source: FolderSource) {
        dataStore.edit { it[PreferencesKeys.FOLDERS_SOURCE] = source.storageKey }
    }

    val folderBackGestureNavigationFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.FOLDER_BACK_GESTURE_NAVIGATION] ?: true }

    suspend fun setFolderBackGestureNavigation(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.FOLDER_BACK_GESTURE_NAVIGATION] = enabled }
    }

    // ─── Navigation bar ───────────────────────────────────────────────────────

    val navBarCornerRadiusFlow: Flow<Int> =
        pref { sanitizeNavBarCornerRadius(it[PreferencesKeys.NAV_BAR_CORNER_RADIUS] ?: 32) }

    suspend fun setNavBarCornerRadius(radius: Int) {
        dataStore.edit { it[PreferencesKeys.NAV_BAR_CORNER_RADIUS] = sanitizeNavBarCornerRadius(radius) }
    }

    val navBarStyleFlow: Flow<String> =
        pref { it[PreferencesKeys.NAV_BAR_STYLE] ?: NavBarStyle.DEFAULT }

    suspend fun setNavBarStyle(style: String) {
        dataStore.edit { it[PreferencesKeys.NAV_BAR_STYLE] = style }
    }

    val navBarCompactModeFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.NAV_BAR_COMPACT_MODE] ?: false }

    suspend fun setNavBarCompactMode(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.NAV_BAR_COMPACT_MODE] = enabled }
    }

    val libraryNavigationModeFlow: Flow<String> =
        pref { it[PreferencesKeys.LIBRARY_NAVIGATION_MODE] ?: LibraryNavigationMode.TAB_ROW }

    suspend fun setLibraryNavigationMode(mode: String) {
        dataStore.edit { it[PreferencesKeys.LIBRARY_NAVIGATION_MODE] = mode }
    }

    val carouselStyleFlow: Flow<String> =
        pref { it[PreferencesKeys.CAROUSEL_STYLE] ?: CarouselStyle.NO_PEEK }

    suspend fun setCarouselStyle(style: String) {
        dataStore.edit { it[PreferencesKeys.CAROUSEL_STYLE] = style }
    }

    val launchTabFlow: Flow<String> =
        pref { it[PreferencesKeys.LAUNCH_TAB] ?: LaunchTab.HOME }

    suspend fun setLaunchTab(tab: String) {
        dataStore.edit { it[PreferencesKeys.LAUNCH_TAB] = tab }
    }

    val useSmoothCornersFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.USE_SMOOTH_CORNERS] ?: false }

    suspend fun setUseSmoothCorners(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.USE_SMOOTH_CORNERS] = enabled }
    }

    // ─── Multi-artist settings ────────────────────────────────────────────────

    val artistDelimitersFlow: Flow<List<String>> =
        pref {
            normalizeLegacyDefaultArtistDelimiters(
                decodeJsonPref(it, PreferencesKeys.ARTIST_DELIMITERS, DEFAULT_ARTIST_DELIMITERS)
            )
        }

    suspend fun setArtistDelimiters(delimiters: List<String>) {
        if (delimiters.isEmpty()) return
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.ARTIST_DELIMITERS] = json.encodeToString(delimiters)
            preferences[PreferencesKeys.ARTIST_SETTINGS_RESCAN_REQUIRED] = true
        }
    }

    suspend fun resetArtistDelimitersToDefault() = setArtistDelimiters(DEFAULT_ARTIST_DELIMITERS)

    val artistWordDelimitersFlow: Flow<List<String>> =
        pref { decodeJsonPref(it, PreferencesKeys.ARTIST_WORD_DELIMITERS, DEFAULT_ARTIST_WORD_DELIMITERS) }

    suspend fun setArtistWordDelimiters(delimiters: List<String>) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.ARTIST_WORD_DELIMITERS] = json.encodeToString(delimiters)
            preferences[PreferencesKeys.ARTIST_SETTINGS_RESCAN_REQUIRED] = true
        }
    }

    suspend fun resetArtistWordDelimitersToDefault() = setArtistWordDelimiters(DEFAULT_ARTIST_WORD_DELIMITERS)

    val extractArtistsFromTitleFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.EXTRACT_ARTISTS_FROM_TITLE] ?: true }

    suspend fun setExtractArtistsFromTitle(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.EXTRACT_ARTISTS_FROM_TITLE] = enabled
            preferences[PreferencesKeys.ARTIST_SETTINGS_RESCAN_REQUIRED] = true
        }
    }

    val groupByAlbumArtistFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.GROUP_BY_ALBUM_ARTIST] ?: false }

    suspend fun setGroupByAlbumArtist(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.GROUP_BY_ALBUM_ARTIST] = enabled
            preferences[PreferencesKeys.ARTIST_SETTINGS_RESCAN_REQUIRED] = true
        }
    }

    val artistSettingsRescanRequiredFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.ARTIST_SETTINGS_RESCAN_REQUIRED] ?: false }

    suspend fun clearArtistSettingsRescanRequired() {
        dataStore.edit { it[PreferencesKeys.ARTIST_SETTINGS_RESCAN_REQUIRED] = false }
    }

    // ─── Lyrics ───────────────────────────────────────────────────────────────

    /**
     * Per-song lyrics sync offsets in milliseconds, stored as a JSON map.
     * Positive = lyrics appear later; negative = lyrics appear earlier.
     */
    private val lyricsSyncOffsetsFlow: Flow<Map<String, Int>> =
        pref { decodeJsonPref(it, PreferencesKeys.LYRICS_SYNC_OFFSETS, emptyMap()) }

    fun getLyricsSyncOffsetFlow(songId: String): Flow<Int> =
        lyricsSyncOffsetsFlow.map { it[songId] ?: 0 }

    suspend fun getLyricsSyncOffset(songId: String): Int =
        getLyricsSyncOffsetFlow(songId).first()

    suspend fun setLyricsSyncOffset(songId: String, offsetMs: Int) {
        editJsonMap<Int>(PreferencesKeys.LYRICS_SYNC_OFFSETS) {
            if (offsetMs == 0) remove(songId) else put(songId, offsetMs)
        }
    }

    val lyricsSourcePreferenceFlow: Flow<LyricsSourcePreference> =
        pref { LyricsSourcePreference.fromName(it[PreferencesKeys.LYRICS_SOURCE_PREFERENCE]) }

    suspend fun setLyricsSourcePreference(preference: LyricsSourcePreference) {
        dataStore.edit { it[PreferencesKeys.LYRICS_SOURCE_PREFERENCE] = preference.name }
    }

    val automaticLyricsEnabledFlow: Flow<Boolean> = pref { it[PreferencesKeys.AUTOMATIC_LYRICS] ?: true }
    val automaticInstrumentalsEnabledFlow: Flow<Boolean> = pref { it[PreferencesKeys.AUTOMATIC_INSTRUMENTALS] ?: true }

    /** Set once [com.theveloper.pixelplay.data.preferences.SmartFeatureDefaults] has switched the smart features on for this install. */
    val smartDefaultsAppliedFlow: Flow<Boolean> = pref { it[PreferencesKeys.SMART_DEFAULTS_APPLIED] ?: false }

    suspend fun setSmartDefaultsApplied(applied: Boolean) {
        dataStore.edit { it[PreferencesKeys.SMART_DEFAULTS_APPLIED] = applied }
    }

    suspend fun setAutomaticLyricsEnabled(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.AUTOMATIC_LYRICS] = enabled }
    }
    suspend fun setAutomaticInstrumentalsEnabled(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.AUTOMATIC_INSTRUMENTALS] = enabled }
    }

    val autoScanLrcFilesFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.AUTO_SCAN_LRC_FILES] ?: false }

    suspend fun setAutoScanLrcFiles(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.AUTO_SCAN_LRC_FILES] = enabled }
    }

    val immersiveLyricsEnabledFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.IMMERSIVE_LYRICS_ENABLED] ?: false }

    suspend fun setImmersiveLyricsEnabled(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.IMMERSIVE_LYRICS_ENABLED] = enabled }
    }

    val immersiveLyricsTimeoutFlow: Flow<Long> =
        pref { it[PreferencesKeys.IMMERSIVE_LYRICS_TIMEOUT] ?: 4000L }

    suspend fun setImmersiveLyricsTimeout(timeout: Long) {
        dataStore.edit { it[PreferencesKeys.IMMERSIVE_LYRICS_TIMEOUT] = timeout }
    }

    val animatedLyricsBlurEnabledFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.ANIMATED_LYRICS_BLUR_ENABLED] ?: true }

    suspend fun setAnimatedLyricsBlurEnabled(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.ANIMATED_LYRICS_BLUR_ENABLED] = enabled }
    }

    val animatedLyricsBlurStrengthFlow: Flow<Float> =
        // Keep in sync with LyricsSheet.kt's own read of the same key — both must agree on the
        // unset-value fallback or the Settings slider and the actual rendered blur disagree.
        pref { it[PreferencesKeys.ANIMATED_LYRICS_BLUR_STRENGTH] ?: 1.2f }

    suspend fun setAnimatedLyricsBlurStrength(strength: Float) {
        dataStore.edit { it[PreferencesKeys.ANIMATED_LYRICS_BLUR_STRENGTH] = strength }
    }

    // ─── "Sync it yourself" lyrics editor ────────────────────────────────────

    /** Reaction time taken off every tap, per audio route (spec: 100 ms speaker/wired, 180 ms Bluetooth). */
    val lyricsTapOffsetSpeakerMsFlow: Flow<Int> =
        pref { it[PreferencesKeys.LYRICS_TAP_OFFSET_SPEAKER_MS] ?: DEFAULT_LYRICS_TAP_OFFSET_SPEAKER_MS }

    val lyricsTapOffsetBluetoothMsFlow: Flow<Int> =
        pref { it[PreferencesKeys.LYRICS_TAP_OFFSET_BLUETOOTH_MS] ?: DEFAULT_LYRICS_TAP_OFFSET_BLUETOOTH_MS }

    suspend fun setLyricsTapOffsetSpeakerMs(offsetMs: Int) {
        dataStore.edit { it[PreferencesKeys.LYRICS_TAP_OFFSET_SPEAKER_MS] = offsetMs.coerceIn(0, MAX_LYRICS_TAP_OFFSET_MS) }
    }

    suspend fun setLyricsTapOffsetBluetoothMs(offsetMs: Int) {
        dataStore.edit { it[PreferencesKeys.LYRICS_TAP_OFFSET_BLUETOOTH_MS] = offsetMs.coerceIn(0, MAX_LYRICS_TAP_OFFSET_MS) }
    }

    val lyricsSyncDefaultSpeedFlow: Flow<Float> =
        pref { it[PreferencesKeys.LYRICS_SYNC_DEFAULT_SPEED] ?: 1f }

    suspend fun setLyricsSyncDefaultSpeed(speed: Float) {
        dataStore.edit { it[PreferencesKeys.LYRICS_SYNC_DEFAULT_SPEED] = speed }
    }

    val lyricsSyncHapticsFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.LYRICS_SYNC_HAPTICS] ?: true }

    suspend fun setLyricsSyncHaptics(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.LYRICS_SYNC_HAPTICS] = enabled }
    }

    val lyricsSyncIntroSeenCountFlow: Flow<Int> =
        pref { it[PreferencesKeys.LYRICS_SYNC_INTRO_SEEN_COUNT] ?: 0 }

    suspend fun incrementLyricsSyncIntroSeenCount() {
        dataStore.edit {
            it[PreferencesKeys.LYRICS_SYNC_INTRO_SEEN_COUNT] = (it[PreferencesKeys.LYRICS_SYNC_INTRO_SEEN_COUNT] ?: 0) + 1
        }
    }

    suspend fun setLyricsSyncIntroSeenCount(count: Int) {
        dataStore.edit { it[PreferencesKeys.LYRICS_SYNC_INTRO_SEEN_COUNT] = count }
    }

    val lyricsSyncChipDismissedSongIdsFlow: Flow<Set<String>> =
        pref { it[PreferencesKeys.LYRICS_SYNC_CHIP_DISMISSED_SONG_IDS] ?: emptySet() }

    suspend fun dismissLyricsSyncChip(songId: String) {
        dataStore.edit {
            val current = it[PreferencesKeys.LYRICS_SYNC_CHIP_DISMISSED_SONG_IDS] ?: emptySet()
            // Bounded so the set can't grow forever: keep the most recent 500.
            it[PreferencesKeys.LYRICS_SYNC_CHIP_DISMISSED_SONG_IDS] = (current + songId).toList().takeLast(500).toSet()
        }
    }

    // ─── Custom genres ────────────────────────────────────────────────────────

    val customGenresFlow: Flow<Set<String>> =
        pref { it[PreferencesKeys.CUSTOM_GENRES] ?: emptySet() }

    val customGenreIconsFlow: Flow<Map<String, Int>> =
        pref { decodeJsonPref(it, PreferencesKeys.CUSTOM_GENRE_ICONS, emptyMap()) }

    suspend fun addCustomGenre(genre: String, iconResId: Int? = null) {
        dataStore.edit { preferences ->
            val current = preferences[PreferencesKeys.CUSTOM_GENRES] ?: emptySet()
            preferences[PreferencesKeys.CUSTOM_GENRES] = current + genre

            if (iconResId != null) {
                val icons = decodeJsonPref(preferences, PreferencesKeys.CUSTOM_GENRE_ICONS, emptyMap<String, Int>())
                    .toMutableMap()
                icons[genre] = iconResId
                preferences[PreferencesKeys.CUSTOM_GENRE_ICONS] = json.encodeToString(icons)
            }
        }
    }

    val disableBlurAllOverFlow: Flow<Boolean> = dataStore.prefFlow { preferences ->
            preferences[PreferencesKeys.DISABLE_BLUR_ALL_OVER] ?: false
        }

    suspend fun setDisableBlurAllOver(disabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.DISABLE_BLUR_ALL_OVER] = disabled
        }
    }

    // ─── Collage ──────────────────────────────────────────────────────────────

    val collagePatternFlow: Flow<CollagePattern> =
        pref { CollagePattern.fromStorageKey(it[PreferencesKeys.COLLAGE_PATTERN]) }

    suspend fun setCollagePattern(pattern: CollagePattern) {
        dataStore.edit { it[PreferencesKeys.COLLAGE_PATTERN] = pattern.storageKey }
    }

    val collageAutoRotateFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.COLLAGE_AUTO_ROTATE] ?: false }

    suspend fun setCollageAutoRotate(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.COLLAGE_AUTO_ROTATE] = enabled }
    }

    // ─── Quick settings / last playlist ──────────────────────────────────────

    val lastPlaylistIdFlow: Flow<String?> =
        pref { it[PreferencesKeys.LAST_PLAYLIST_ID]?.takeIf { id -> id.isNotBlank() } }

    val lastPlaylistNameFlow: Flow<String?> =
        pref { it[PreferencesKeys.LAST_PLAYLIST_NAME] }

    suspend fun setLastPlaylist(playlistId: String, playlistName: String) {
        dataStore.edit {
            it[PreferencesKeys.LAST_PLAYLIST_ID] = playlistId
            it[PreferencesKeys.LAST_PLAYLIST_NAME] = playlistName
        }
    }

    suspend fun clearLastPlaylist() {
        dataStore.edit {
            it.remove(PreferencesKeys.LAST_PLAYLIST_ID)
            it.remove(PreferencesKeys.LAST_PLAYLIST_NAME)
        }
    }

    // ─── Developer options ────────────────────────────────────────────────────

    /**
     * Album art quality for player view.
     * Thumbnails in lists always use low resolution (256 px) for performance.
     */
    val albumArtQualityFlow: Flow<AlbumArtQuality> =
        pref { preferences ->
            preferences[PreferencesKeys.ALBUM_ART_QUALITY]
                ?.let { runCatching { AlbumArtQuality.valueOf(it) }.getOrNull() }
                ?: AlbumArtQuality.DEFAULT
        }

    suspend fun setAlbumArtQuality(quality: AlbumArtQuality) {
        dataStore.edit { it[PreferencesKeys.ALBUM_ART_QUALITY] = quality.name }
    }

    val albumArtCacheLimitMbFlow: Flow<Int> =
        pref { it[PreferencesKeys.ALBUM_ART_CACHE_LIMIT_MB] ?: DEFAULT_ALBUM_ART_CACHE_LIMIT_MB }

    suspend fun setAlbumArtCacheLimitMb(limitMb: Int) {
        dataStore.edit { it[PreferencesKeys.ALBUM_ART_CACHE_LIMIT_MB] = limitMb.coerceIn(50, 1500) }
    }

    val losslessStreamCacheCapGbFlow: Flow<Int> =
        pref {
            com.theveloper.pixelplay.data.cache.LosslessStreamCacheCap
                .fromGigabytes(it[PreferencesKeys.LOSSLESS_STREAM_CACHE_CAP_GB])
                .gigabytes
        }

    suspend fun setLosslessStreamCacheCapGb(gigabytes: Int) {
        val valid = com.theveloper.pixelplay.data.cache.LosslessStreamCacheCap.fromGigabytes(gigabytes)
        dataStore.edit { it[PreferencesKeys.LOSSLESS_STREAM_CACHE_CAP_GB] = valid.gigabytes }
    }

    /** Whether tapping the player sheet background closes it. Defaults to false to avoid accidental dismissal. */
    val tapBackgroundClosesPlayerFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.TAP_BACKGROUND_CLOSES_PLAYER] ?: false }

    suspend fun setTapBackgroundClosesPlayer(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.TAP_BACKGROUND_CLOSES_PLAYER] = enabled }
    }

    val hapticsEnabledFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.HAPTICS_ENABLED] ?: true }

    suspend fun setHapticsEnabled(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.HAPTICS_ENABLED] = enabled }
    }

    /**
     * Shows the advanced settings and testing tools. Off by default; hiding a row never touches
     * the value behind it, and the key stays out of backups (see [backupExcludedKeyNames]).
     */
    val developerModeFlow: Flow<Boolean> =
        pref { it[PreferencesKeys.DEVELOPER_MODE] ?: false }

    suspend fun setDeveloperMode(enabled: Boolean) {
        dataStore.edit { it[PreferencesKeys.DEVELOPER_MODE] = enabled }
    }

    // ─── Backup / restore ─────────────────────────────────────────────────────

    val advancedPerformanceDiagnosticsSettingsFlow: Flow<AdvancedPerformanceDiagnosticsSettings> =
        pref { preferences ->
            AdvancedPerformanceDiagnosticsSettings(
                enabled = preferences[PreferencesKeys.ADVANCED_PERFORMANCE_DIAGNOSTICS_ENABLED] ?: false,
                sessionStartedEpochMs =
                    preferences[PreferencesKeys.ADVANCED_PERFORMANCE_DIAGNOSTICS_STARTED_AT],
                expiresAtEpochMs =
                    preferences[PreferencesKeys.ADVANCED_PERFORMANCE_DIAGNOSTICS_EXPIRES_AT]
            )
        }.distinctUntilChanged()

    suspend fun setAdvancedPerformanceDiagnosticsEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            if (enabled) {
                val now = System.currentTimeMillis()
                preferences[PreferencesKeys.ADVANCED_PERFORMANCE_DIAGNOSTICS_ENABLED] = true
                preferences[PreferencesKeys.ADVANCED_PERFORMANCE_DIAGNOSTICS_STARTED_AT] = now
                preferences[PreferencesKeys.ADVANCED_PERFORMANCE_DIAGNOSTICS_EXPIRES_AT] =
                    now + AdvancedPerformanceDiagnostics.DEFAULT_SESSION_DURATION_MS
            } else {
                preferences[PreferencesKeys.ADVANCED_PERFORMANCE_DIAGNOSTICS_ENABLED] = false
                preferences.remove(PreferencesKeys.ADVANCED_PERFORMANCE_DIAGNOSTICS_STARTED_AT)
                preferences.remove(PreferencesKeys.ADVANCED_PERFORMANCE_DIAGNOSTICS_EXPIRES_AT)
            }
        }
    }

    suspend fun disableExpiredAdvancedPerformanceDiagnostics(nowEpochMs: Long = System.currentTimeMillis()) {
        dataStore.edit { preferences ->
            val enabled = preferences[PreferencesKeys.ADVANCED_PERFORMANCE_DIAGNOSTICS_ENABLED] ?: false
            val expiresAt = preferences[PreferencesKeys.ADVANCED_PERFORMANCE_DIAGNOSTICS_EXPIRES_AT]
            if (enabled && (expiresAt == null || nowEpochMs >= expiresAt)) {
                preferences[PreferencesKeys.ADVANCED_PERFORMANCE_DIAGNOSTICS_ENABLED] = false
                preferences.remove(PreferencesKeys.ADVANCED_PERFORMANCE_DIAGNOSTICS_STARTED_AT)
                preferences.remove(PreferencesKeys.ADVANCED_PERFORMANCE_DIAGNOSTICS_EXPIRES_AT)
            }
        }
    }

    suspend fun clearPreferencesByKeys(keyNames: Set<String>) {
        if (keyNames.isEmpty()) return
        if (PreferencesKeys.PLAYBACK_QUEUE_SNAPSHOT.name in keyNames) clearQueueStore()
        dataStore.edit { preferences ->
            preferences.asMap().keys
                .filter { key -> key.name in keyNames && key.name !in backupExcludedKeyNames }
                .forEach { key ->
                    @Suppress("UNCHECKED_CAST")
                    preferences.remove(key as Preferences.Key<Any>)
                }
        }
    }

    suspend fun clearPreferencesExceptKeys(excludedKeyNames: Set<String>) {
        val protected = excludedKeyNames + backupExcludedKeyNames
        if (PreferencesKeys.PLAYBACK_QUEUE_SNAPSHOT.name !in protected) clearQueueStore()
        dataStore.edit { preferences ->
            preferences.asMap().keys
                .filterNot { key -> key.name in protected }
                .forEach { key ->
                    @Suppress("UNCHECKED_CAST")
                    preferences.remove(key as Preferences.Key<Any>)
                }
        }
    }

    /**
     * Deletes stored values of settings that no longer exist ([RETIRED_PREFERENCE_KEYS]), so they
     * neither linger in the DataStore nor travel in new backups. Called once per launch.
     */
    suspend fun removeRetiredPreferences() {
        dataStore.edit { preferences ->
            preferences.asMap().keys
                .filter { key -> key.name in RETIRED_PREFERENCE_KEYS }
                .forEach { key ->
                    @Suppress("UNCHECKED_CAST")
                    preferences.remove(key as Preferences.Key<Any>)
                }
        }
    }

    suspend fun exportPreferencesForBackup(): List<PreferenceBackupEntry> {
        val snapshot = dataStore.data.first().asMap()
        return snapshot.mapNotNull { (key, value) ->
            if (key.name in backupExcludedKeyNames) return@mapNotNull null
            if (key.name in RETIRED_PREFERENCE_KEYS) return@mapNotNull null
            when (value) {
                is String  -> PreferenceBackupEntry(key = key.name, type = "string",     stringValue = value)
                is Int     -> PreferenceBackupEntry(key = key.name, type = "int",        intValue = value)
                is Long    -> PreferenceBackupEntry(key = key.name, type = "long",       longValue = value)
                is Boolean -> PreferenceBackupEntry(key = key.name, type = "boolean",    booleanValue = value)
                is Float   -> PreferenceBackupEntry(key = key.name, type = "float",      floatValue = value)
                is Double  -> PreferenceBackupEntry(key = key.name, type = "double",     doubleValue = value)
                is Set<*>  -> PreferenceBackupEntry(
                    key = key.name, type = "string_set",
                    stringSetValue = value.filterIsInstance<String>().toSet()
                )
                else -> null
            }
        }
    }

    suspend fun importPreferencesFromBackup(
        entries: List<PreferenceBackupEntry>,
        clearExisting: Boolean = true
    ) {
        if (clearExisting) clearQueueStore()
        // An old backup may carry a queue under the settings key: let the next access move it over.
        queueMigrated = false
        dataStore.edit { preferences ->
            if (clearExisting) {
                preferences.asMap().keys
                    .filterNot { key -> key.name in backupExcludedKeyNames }
                    .forEach { key ->
                        @Suppress("UNCHECKED_CAST")
                        preferences.remove(key as Preferences.Key<Any>)
                    }
            }
            entries.forEach { entry ->
                if (entry.key in backupExcludedKeyNames) return@forEach
                // Old backups still carry settings that were removed since: skip them, so a
                // stale value never comes back (the restore preview lists them as skipped).
                if (entry.key in RETIRED_PREFERENCE_KEYS) return@forEach
                when (entry.type) {
                    "string"     -> entry.stringValue?.let { preferences[stringPreferencesKey(entry.key)] = it }
                    "int"        -> (entry.intValue ?: entry.doubleValue?.toInt() ?: entry.longValue?.toInt())
                        ?.let { preferences[intPreferencesKey(entry.key)] = it }
                    "long"       -> (entry.longValue ?: entry.doubleValue?.toLong() ?: entry.intValue?.toLong())
                        ?.let { preferences[longPreferencesKey(entry.key)] = it }
                    "boolean"    -> entry.booleanValue?.let { preferences[booleanPreferencesKey(entry.key)] = it }
                    "float"      -> (entry.floatValue ?: entry.doubleValue?.toFloat())
                        ?.let { preferences[floatPreferencesKey(entry.key)] = it }
                    "double"     -> (entry.doubleValue ?: entry.floatValue?.toDouble())
                        ?.let { preferences[androidx.datastore.preferences.core.doublePreferencesKey(entry.key)] = it }
                    "string_set" -> entry.stringSetValue?.let { preferences[stringSetPreferencesKey(entry.key)] = it }
                }
            }
        }
    }

    // ─── Companion ────────────────────────────────────────────────────────────

    companion object {
        /**
         * Settings that were removed. Old backups may still carry them: restore skips them and its
         * preview says so (ModuleSchemaValidator), exports leave them out, and
         * [removeRetiredPreferences] deletes any stored value.
         *
         * - `keep_screen_on_lyrics`, retired 2026-10: the lyrics screen always keeps the screen on.
         */
        const val KEEP_SCREEN_ON_LYRICS_KEY = "keep_screen_on_lyrics"
        val RETIRED_PREFERENCE_KEYS: Set<String> = setOf(KEEP_SCREEN_ON_LYRICS_KEY)

        /** Default character delimiters for splitting multi-artist tags. */
        val DEFAULT_ARTIST_DELIMITERS = listOf(";")

        private val LEGACY_DEFAULT_ARTIST_DELIMITERS = listOf("/", ";", ",", "+", "&")

        /** Default word-based delimiters matched case-insensitively with whitespace boundaries. */
        val DEFAULT_ARTIST_WORD_DELIMITERS = listOf(
            "featuring", "feat.", "feat", "ft.", "ft",
            "vs.", "vs", "versus", "with", "prod.", "prod"
        )

        const val DEFAULT_ALBUM_ART_CACHE_LIMIT_MB = 200

        const val DEFAULT_LYRICS_TAP_OFFSET_SPEAKER_MS = 100
        const val DEFAULT_LYRICS_TAP_OFFSET_BLUETOOTH_MS = 180
        const val MAX_LYRICS_TAP_OFFSET_MS = 400
    }

    // ─── Private utilities ────────────────────────────────────────────────────

    private fun normalizeLegacyDefaultArtistDelimiters(delimiters: List<String>): List<String> =
        if (delimiters == LEGACY_DEFAULT_ARTIST_DELIMITERS) DEFAULT_ARTIST_DELIMITERS else delimiters

    /** Increments [value] by 1, wrapping back to 0 on overflow. */
    private fun incrementWrapped(value: Int?) =
        if (value == null || value == Int.MAX_VALUE) 0 else value + 1
}
