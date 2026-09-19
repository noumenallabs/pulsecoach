package com.example.pulsecoach.phone.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

/**
 * Owns the settings state and hands [SettingsScreen] a pure snapshot.
 *
 * The split is the UX plan's own: a `Route` owns state and side effects, a
 * `Screen` renders what it is given. Keeping the screen free of state is what
 * makes it assertable without a ViewModel, and it is the shape the ViewModel
 * will drop into when persistence arrives.
 *
 * The state is `rememberSaveable` with an explicit [SettingsStateSaver] rather
 * than plain `remember`. A rotation is not a rare event on a phone, and a
 * settings screen that forgets which unit the user just picked is a bug a user
 * will notice immediately. The saver is explicit because the state is a data
 * class rather than a primitive, so there is no automatic saver for it.
 *
 * What this does *not* do is persist to disk. The settings table is a later
 * phase; until it exists, a process death loses the change, and that is stated
 * here rather than left to be discovered.
 */
@Composable
fun SettingsRoute(modifier: Modifier = Modifier) {
    var state by rememberSaveable(stateSaver = SettingsStateSaver) {
        mutableStateOf(SettingsState.defaults())
    }

    SettingsScreen(
        state = state,
        onChange = { state = it },
        modifier = modifier,
    )
}

/**
 * Saves [SettingsState] as a list of primitives.
 *
 * `listSaver` rather than `mapSaver` because the fields are positional and
 * ordered, and a list keeps the save and restore functions next to each other
 * where a missing field is visible. The enum is stored by `name` rather than by
 * ordinal: an ordinal would silently re-point at a different unit if a value
 * were ever inserted into the enum, and the failure would be a wrong unit rather
 * than a crash.
 */
private val SettingsStateSaver =
    listSaver<SettingsState, Any>(
        save = {
            listOf(
                it.spokenCuesEnabled,
                it.displayUnit.name,
                it.languageTag,
                it.healthConnectEnabled,
            )
        },
        restore = {
            SettingsState(
                spokenCuesEnabled = it[0] as Boolean,
                displayUnit = DisplayUnit.valueOf(it[1] as String),
                languageTag = it[2] as String,
                healthConnectEnabled = it[3] as Boolean,
            )
        },
    )
