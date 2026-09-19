package com.example.pulsecoach.phone.nav

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Today
import androidx.compose.material.icons.filled.Tune
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.serialization.Serializable

/*
 * UX AD-38: Navigation Compose with type-safe routes, not string routes and not
 * Navigation 3.
 *
 * Type-safe routes are not only a nicety here. A string route is a value that
 * compiles whether or not anything is listening, so a typo in a navigation call
 * becomes a crash on a device rather than an error at build time. The serializable
 * objects below make an unreachable destination a compile failure.
 *
 * The routes are `data object`s rather than `data class`es because none of the
 * four top-level destinations takes an argument. Detail screens — exercise,
 * plan, session — will need `data class` routes carrying a stable id, and AD-24
 * requires that id to be part of the shared-content key rather than a string
 * derived from a position in a list.
 */

@Serializable
data object TodayRoute

@Serializable
data object LibraryRoute

@Serializable
data object ProgressRoute

@Serializable
data object SettingsRoute

/**
 * The four bottom destinations, in the order they appear (AD-11).
 *
 * [route] is held as `Any` because the four route types share no supertype
 * beyond `Any` — that is what makes them type-safe. The cost is that the
 * navigation call loses the generic overload; the benefit is that
 * `composable<TodayRoute>` in the graph and `TodayRoute` here cannot drift apart,
 * because they are the same object.
 *
 * [testTag] is on the enum rather than in the nav bar so that a test asserting
 * "tapping Progress reaches Progress" names the destination, not a UI detail.
 */
enum class PulseDestination(
    val label: String,
    val icon: ImageVector,
    val testTag: String,
    val route: Any,
) {
    Today(
        label = "Today",
        icon = Icons.Filled.Today,
        testTag = "nav-today",
        route = TodayRoute,
    ),
    Library(
        label = "Library",
        icon = Icons.Filled.FitnessCenter,
        testTag = "nav-library",
        route = LibraryRoute,
    ),
    Progress(
        label = "Progress",
        icon = Icons.Filled.Insights,
        testTag = "nav-progress",
        route = ProgressRoute,
    ),
    Settings(
        label = "Settings",
        icon = Icons.Filled.Tune,
        testTag = "nav-settings",
        route = SettingsRoute,
    ),
}
