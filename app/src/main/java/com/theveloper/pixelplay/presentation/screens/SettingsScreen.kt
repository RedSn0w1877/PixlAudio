package com.theveloper.pixelplay.presentation.screens

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.core.view.HapticFeedbackConstantsCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.theveloper.pixelplay.BuildConfig
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.preferences.AppThemeMode
import com.theveloper.pixelplay.data.preferences.AudioQuality
import com.theveloper.pixelplay.presentation.components.newlook.PageButton
import com.theveloper.pixelplay.presentation.components.newlook.settings.SettingsPage
import com.theveloper.pixelplay.presentation.components.newlook.settings.rememberSettingsCover
import com.theveloper.pixelplay.presentation.model.SettingsCategory
import com.theveloper.pixelplay.presentation.navigation.Screen
import com.theveloper.pixelplay.presentation.navigation.navigateSafely
import com.theveloper.pixelplay.presentation.screens.settings.SettingsHomeContent
import com.theveloper.pixelplay.presentation.screens.settings.SettingsSearchField
import com.theveloper.pixelplay.presentation.screens.settings.rememberSettingsFound
import com.theveloper.pixelplay.presentation.screens.settings.settingsFound
import com.theveloper.pixelplay.presentation.screens.settings.settingsHome
import com.theveloper.pixelplay.presentation.viewmodel.AccountsViewModel
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.presentation.viewmodel.SettingsUiState
import com.theveloper.pixelplay.presentation.viewmodel.SettingsViewModel
import com.theveloper.pixelplay.presentation.utils.LocalAppHapticsConfig
import com.theveloper.pixelplay.presentation.utils.performAppCompatHapticFeedback

/** The settings: the listener, all pages with a word on how they are set, and a search over what is on them. */
@Composable
fun SettingsScreen(
    navController: NavController,
    playerViewModel: PlayerViewModel,
    onNavigationIconClick: () -> Unit,
    settingsViewModel: SettingsViewModel = hiltViewModel(),
    accountsViewModel: AccountsViewModel = hiltViewModel(),
) {
    val uiState by settingsViewModel.uiState.collectAsStateWithLifecycle()
    val developerMode by settingsViewModel.developerMode.collectAsStateWithLifecycle()
    val accounts by accountsViewModel.uiState.collectAsStateWithLifecycle()
    val storage by settingsViewModel.storageUsage.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { settingsViewModel.refreshStorageUsage() }
    val change by settingsViewModel.change.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val onPhone = storage?.let { stringResource(R.string.settings_home_on_phone, Formatter.formatShortFileSize(context, it.downloadedBytes + it.autoCachedBytes)) }
    val content = SettingsHomeContent(
        name = accounts.connectedAccounts.firstOrNull()?.accountLabel?.takeIf { it.isNotBlank() },
        lines = settingsLines(uiState, autoMixes = change == SettingsViewModel.Change.AUTO_MIX) + listOfNotNull(
            onPhone?.let { SettingsCategory.LIBRARY to it },
            SettingsCategory.ABOUT to stringResource(R.string.settings_home_version, BuildConfig.VERSION_NAME),
        ),
        developerMode = developerMode,
        // Only once checkout is wired into the build (or in Developer mode); otherwise every button on that page
        // ends in a 'checkout is not connected' dialog.
        offersPlus = BuildConfig.PLUS_CHECKOUT_URL.isNotBlank() || developerMode,
    )

    var searching by rememberSaveable { mutableStateOf(false) }
    var words by rememberSaveable { mutableStateOf("") }
    val found = rememberSettingsFound(if (searching) words else "", developerMode)
    val stopSearching = {
        searching = false
        words = ""
    }
    BackHandler(enabled = searching, onBack = stopSearching)

    val cover = rememberSettingsCover(playerViewModel)
    val pages = rememberLazyListState()
    val results = rememberLazyListState()
    val open = remember(navController) { { category: SettingsCategory -> openSettingsCategory(navController, category) } }
    val view = LocalView.current
    val haptics = LocalAppHapticsConfig.current
    val shows = searching && words.isNotBlank()
    SettingsPage(
        title = stringResource(R.string.common_settings),
        cover = cover,
        onBack = { if (searching) stopSearching() else onNavigationIconClick() },
        list = if (shows) results else pages,
        beside = if (searching) null else {
            { PageButton(R.drawable.symbol_search_24, stringResource(R.string.settings_search), { searching = true }, cover.colors) }
        },
        name = if (!searching) null else {
            { SettingsSearchField(words, { words = it }, it) }
        },
    ) {
        if (shows) {
            settingsFound(words, found, open)
        } else {
            settingsHome(
                content = content,
                dark = cover.colors.dark,
                onAccount = { navController.navigateSafely(Screen.Accounts.route) },
                onPlus = { navController.navigateSafely(Screen.Plus.route) },
                onOpen = open,
                onDeveloperMode = { on ->
                    performAppCompatHapticFeedback(view, haptics, HapticFeedbackConstantsCompat.GESTURE_START)
                    settingsViewModel.setDeveloperMode(on)
                },
            )
        }
    }
}

/** How the pages are set right now, in a few words. */
@Composable
private fun settingsLines(state: SettingsUiState, autoMixes: Boolean): Map<SettingsCategory, String> {
    val quality = stringResource(
        when (state.audioQuality) {
            AudioQuality.LOW -> R.string.settings_audio_quality_low
            AudioQuality.MEDIUM -> R.string.settings_audio_quality_medium
            AudioQuality.HIGH -> R.string.settings_audio_quality_high
            AudioQuality.PRO -> R.string.settings_audio_quality_pro
            AudioQuality.STUDIO_PRO -> R.string.settings_audio_quality_studio_pro
        }
    )
    val theme = stringResource(
        when (state.appThemeMode) {
            AppThemeMode.LIGHT -> R.string.settings_theme_light
            AppThemeMode.DARK -> R.string.settings_theme_dark
            else -> R.string.settings_theme_follow_system
        }
    )
    return mapOf(
        SettingsCategory.PLAYBACK to
            if (autoMixes) stringResource(R.string.settings_home_playback_auto_mix, quality)
            else if (state.isCrossfadeEnabled) stringResource(R.string.settings_home_playback_crossfade, state.crossfadeDuration / 1000, quality)
            else stringResource(R.string.settings_home_playback, quality),
        SettingsCategory.APPEARANCE to theme,
        SettingsCategory.BEHAVIOR to stringResource(if (state.hapticsEnabled) R.string.settings_home_vibration_on else R.string.settings_home_vibration_off),
    )
}

private fun openSettingsCategory(navController: NavController, category: SettingsCategory) {
    when (category) {
        // Equalizer, Device capabilities and About are screens of their own, not category pages.
        SettingsCategory.EQUALIZER -> navController.navigateSafely(Screen.Equalizer.route)
        SettingsCategory.DEVICE_CAPABILITIES -> navController.navigateSafely(Screen.DeviceCapabilities.route)
        SettingsCategory.ABOUT -> navController.navigateSafely("about")
        else -> navController.navigateSafely(Screen.SettingsCategory.createRoute(category.id))
    }
}
