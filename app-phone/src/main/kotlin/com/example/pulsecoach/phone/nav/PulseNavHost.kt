package com.example.pulsecoach.phone.nav

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.example.pulsecoach.phone.library.LibraryScreen
import com.example.pulsecoach.phone.progress.ProgressScreen
import com.example.pulsecoach.phone.settings.SettingsRoute
import com.example.pulsecoach.phone.today.TodayScreen

/**
 * The navigation graph.
 *
 * Every destination is declared explicitly rather than generated from
 * [PulseDestination], so that the graph reads as the app's actual surface and a
 * destination cannot be reachable from the bar without appearing here. A
 * generated graph would make the bar the only record of what the app contains,
 * which is the wrong place for that fact.
 *
 * `startDestination = TodayRoute` is the Phase 0 gate: the app opens on Today,
 * because Today is the screen that answers "what am I doing right now", and the
 * plan's AD-33 makes time-to-first-rep the metric that must fall.
 */
@Composable
fun PulseNavHost(
    navController: NavHostController,
    modifier: Modifier = Modifier,
) {
    NavHost(
        navController = navController,
        startDestination = TodayRoute,
        modifier = modifier,
    ) {
        composable<TodayRoute> {
            // Today's primary action opens the library, because choosing a
            // workout is the first step of starting one and the active-workout
            // overlay is a later phase. Wiring it to a no-op would ship a
            // button that does nothing, which is worse than not having it.
            TodayScreen(onChooseWorkout = { navController.navigate(LibraryRoute) })
        }
        composable<LibraryRoute> { LibraryScreen() }
        composable<ProgressRoute> { ProgressScreen() }
        composable<SettingsRoute> { SettingsRoute() }
    }
}
