package com.theveloper.pixelplay.presentation.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.SpeakerGroup
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.listenparty.timingText
import com.theveloper.pixelplay.presentation.model.SettingsCategory
import com.theveloper.pixelplay.presentation.navigation.Screen
import com.theveloper.pixelplay.presentation.navigation.navigateSafely
import com.theveloper.pixelplay.presentation.viewmodel.ListenPartyViewModel

/**
 * Settings > Listen Party: the way in that works with nothing playing (a guest needs no music of its own), the name the other
 * phones show (Song Tap's), and this phone's timing correction.
 */
@Composable
fun SettingsListenParty(navController: NavController, viewModel: ListenPartyViewModel = hiltViewModel()) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val name by viewModel.name.collectAsStateWithLifecycle()
    Column {
        SettingsSubsection(title = stringResource(R.string.listenparty_title)) {
            SettingsItem(
                title = stringResource(R.string.listenparty_settings_open),
                subtitle = stringResource(R.string.listenparty_settings_open_subtitle),
                leadingIcon = { Icon(Icons.Rounded.SpeakerGroup, null, tint = MaterialTheme.colorScheme.secondary) },
                trailingIcon = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null) },
                onClick = { navController.navigateSafely(Screen.ListenParty.route) },
            )
            SettingsItem(
                title = stringResource(R.string.listenparty_settings_name),
                subtitle = stringResource(R.string.listenparty_settings_name_subtitle, name),
                leadingIcon = { Icon(Icons.Rounded.Badge, null, tint = MaterialTheme.colorScheme.secondary) },
                trailingIcon = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null) },
                onClick = { navController.navigateSafely(Screen.SettingsCategory.createRoute(SettingsCategory.SONG_TAP.id)) },
            )
            SettingsItem(
                title = stringResource(R.string.listenparty_settings_timing),
                subtitle = stringResource(R.string.listenparty_settings_timing_subtitle, timingText(ui.nudgeMs)),
                leadingIcon = { Icon(Icons.Rounded.Timer, null, tint = MaterialTheme.colorScheme.secondary) },
                onClick = { viewModel.nudge(0); viewModel.saveNudge() },
            )
        }
    }
}
