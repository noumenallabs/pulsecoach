package com.example.pulsecoach.phone

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.pulsecoach.phone.motion.LocalHaptics
import com.example.pulsecoach.phone.motion.ViewHapticTokens
import com.example.pulsecoach.phone.nav.PulseDestination
import com.example.pulsecoach.phone.nav.PulseNavBar
import com.example.pulsecoach.phone.nav.PulseNavHost
import com.example.pulsecoach.phone.nav.PulseTopBar

/**
 * The app shell: one scaffold, one navigation graph, one place where the
 * platform's view is bound to the haptic tokens.
 *
 * UX AD-10 governs the insets. The app draws edge to edge and the scaffold
 * consumes the system bar insets, so the navigation bar is never overlapped by
 * content and no interactive target sits under a gesture region. `imePadding()`
 * is applied to the content rather than to the scaffold so that the bottom
 * navigation bar stays put while the keyboard is up — the bar is navigation, not
 * content, and having it jump is what makes a form feel unstable.
 *
 * Haptics are provided here rather than in `PulseCoachTheme` because they need
 * the window's view, which is this composable's business. A component previewed
 * outside the shell therefore gets the no-op double, which is the right default.
 *
 * AD-13's persistent return-to-workout affordance is deliberately absent. It is
 * a Phase 4 concern: it appears only while a session is active, and the phone's
 * session mirror does not exist yet. Rendering a chip that can never appear
 * would be a component with no state to be wrong about.
 */
@Composable
fun PulseCoachApp(
    modifier: Modifier = Modifier,
    navController: NavHostController = rememberNavController(),
) {
    val view = LocalView.current
    val haptics = remember(view) { ViewHapticTokens(view) }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val current = currentDestination(backStackEntry)

    CompositionLocalProvider(LocalHaptics provides haptics) {
        Scaffold(
            modifier = modifier.fillMaxSize(),
            topBar = { PulseTopBar(title = current.label) },
            bottomBar = {
                PulseNavBar(
                    current = current,
                    onSelect = { destination -> selectDestination(navController, destination, current) },
                )
            },
        ) { contentPadding ->
            PulseNavHost(
                navController = navController,
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(contentPadding)
                        .imePadding(),
            )
        }
    }
}

/**
 * Which of the four destinations is showing.
 *
 * Matched by route class rather than by a route string, which is the point of
 * type-safe navigation: `hasRoute` compares against the same object the graph
 * was built from, so a renamed destination breaks the build instead of leaving
 * the bar highlighting the wrong tab.
 *
 * Falls back to Today rather than returning null. Before the first entry is
 * resolved there is no destination, and a bar with nothing selected on the first
 * frame is a visible flicker on cold start.
 */
private fun currentDestination(entry: NavBackStackEntry?): PulseDestination {
    val destination: NavDestination = entry?.destination ?: return PulseDestination.Today
    return PulseDestination.entries.firstOrNull { destination.hasRoute(it.route::class) }
        ?: PulseDestination.Today
}

/**
 * AD-14: re-tapping the active tab returns to that tab's root instead of pushing
 * a second copy of it.
 *
 * Switching tabs saves and restores each tab's own stack, which is what makes a
 * four-tab app behave like four apps rather than one deep stack. The
 * scroll-to-top half of AD-14 is not here: it needs the scroll state of each
 * list, and those arrive with the paged surfaces. Half of the pattern that can be
 * implemented correctly now is better than the whole of it implemented against
 * state that does not exist.
 */
private fun selectDestination(
    navController: NavHostController,
    destination: PulseDestination,
    current: PulseDestination,
) {
    if (destination == current) {
        navController.popBackStack(destination.route, inclusive = false)
        return
    }

    navController.navigate(destination.route) {
        popUpTo(navController.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
