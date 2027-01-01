package com.theveloper.pixelplay.presentation.navigation

import androidx.lifecycle.Lifecycle
import androidx.navigation.NavController
import androidx.navigation.NavOptionsBuilder

private fun NavController.isReadyForNavigation(): Boolean {
    return runCatching {
        // We allow navigation if the current entry is at least STARTED.
        // This is safer than strictly RESUMED as transitions can sometimes delay RESUMED state.
        currentBackStackEntry?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) == true
    }.getOrDefault(false)
}

fun NavController.navigateSafely(route: String): Boolean {
    if (!isReadyForNavigation()) return false
    navigate(route) {
        launchSingleTop = true
    }
    return true
}

fun NavController.navigateSafely(
    route: String,
    builder: NavOptionsBuilder.() -> Unit
): Boolean {
    if (!isReadyForNavigation()) return false
    navigate(route) {
        launchSingleTop = true
        builder()
    }
    return true
}

fun NavController.navigateSafelyReplacing(
    route: String,
    patternToPop: String,
    builder: NavOptionsBuilder.() -> Unit = {}
): Boolean {
    if (!isReadyForNavigation()) return false
    navigate(route) {
        launchSingleTop = false
        popUpTo(patternToPop) {
            inclusive = true
        }
        builder()
    }
    return true
}

/** The pages of the menu bar. At most one of them lies over the one the app starts with. */
private val TopLevelRoutes = listOf(Screen.Home.route, Screen.Library.route, Screen.Search.route)

private fun NavController.isInBackStack(route: String) = runCatching { getBackStackEntry(route) }.isSuccess

/**
 * Goes to a page of the menu bar, and there to what was open on it last. From a page that was opened from
 * it (an album) it leads back: what was open last is that very album, so going there would change nothing.
 */
fun NavController.navigateToTopLevelSafely(route: String): Boolean {
    val startDestinationId = runCatching { graph.startDestinationId }.getOrNull() ?: return false
    val isStart = graph.findNode(route)?.id == startDestinationId
    val isRightUnder = isInBackStack(route) && (!isStart || TopLevelRoutes.none { it != route && isInBackStack(it) })
    if (isRightUnder && currentDestination?.route != route) return popBackStack(route, inclusive = false)
    navigate(route) {
        popUpTo(startDestinationId) {
            saveState = true
        }
        launchSingleTop = true
        restoreState = true
    }
    return true
}
