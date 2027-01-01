package com.theveloper.pixelplay.presentation.screens

import androidx.compose.runtime.compositionLocalOf

/** Set by AppNavigation: opens the Spotify dashboard (sign-in). Null outside navigation (previews/tests). */
val LocalConnectSpotify = compositionLocalOf<(() -> Unit)?> { null }
