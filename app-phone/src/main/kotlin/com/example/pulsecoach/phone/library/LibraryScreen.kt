package com.example.pulsecoach.phone.library

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import com.example.pulsecoach.phone.ui.component.PulseChip
import com.example.pulsecoach.phone.ui.component.PulseEmptyState
import com.example.pulsecoach.phone.ui.component.PulseScreen
import com.example.pulsecoach.phone.ui.theme.PulseTheme

/** Test handles for the library. */
object LibraryTags {
    const val SEARCH_FIELD = "library-search"
    const val FILTER_ROW = "library-filters"
    const val EMPTY_STATE = "library-empty"
}

/**
 * The body-part filters.
 *
 * A small, fixed list rather than the domain's `BodyPart` enum. The two are
 * related but not the same thing: the enum is a storage vocabulary with thirteen
 * values including `OTHER`, and a filter row that scrolls past ten chips is a
 * filter row nobody uses. These are the groups a user actually thinks in, and
 * the mapping between the two belongs in the query layer where it can be tested,
 * not in a composable.
 */
private val LIBRARY_FILTERS = listOf("Chest", "Back", "Legs", "Shoulders", "Arms", "Core", "Cardio")

/**
 * The exercise catalogue.
 *
 * The search field and the filters hold real UI state — `rememberSaveable`, so a
 * rotation does not clear what the user typed — but they do not query anything
 * yet, because the paged catalogue is the next phase. What is here is the shell
 * the query attaches to, and the two states it has to distinguish: a catalogue
 * with no matches is a different screen from a catalogue that has not loaded,
 * and only one of them has a "clear the search" answer.
 *
 * The filter row scrolls horizontally. UX AD-7 caps a surface at two gestures,
 * and this surface's two are scroll and tap: the chip row's own scroll is the
 * same gesture as the list's, on a different axis, rather than a third one.
 *
 * This screen sits on [PulseScreen] with the default spacing, which is a change
 * from the `lg` it was first written with. That value was not chosen against the
 * other screens — it was the third different gap in four screens, and the frame
 * is what made the difference visible. When the catalogue becomes a `LazyColumn`
 * this screen will pass `scrollable = false`; the frame documents why.
 */
@Composable
fun LibraryScreen(modifier: Modifier = Modifier) {
    var query by rememberSaveable { mutableStateOf("") }
    var selectedFilter by rememberSaveable { mutableStateOf<String?>(null) }

    val isFiltered = query.isNotBlank() || selectedFilter != null

    PulseScreen(modifier = modifier) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier =
                Modifier
                    .fillMaxWidth()
                    .testTag(LibraryTags.SEARCH_FIELD),
            singleLine = true,
            placeholder = { Text("Search exercises") },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Filled.Search,
                    // The placeholder already says what the field is for, so a
                    // description here would be announced twice.
                    contentDescription = null,
                )
            },
            keyboardOptions =
                KeyboardOptions(
                    capitalization = KeyboardCapitalization.Words,
                    imeAction = ImeAction.Search,
                ),
        )

        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .testTag(LibraryTags.FILTER_ROW),
            horizontalArrangement = Arrangement.spacedBy(PulseTheme.spacing.sm),
        ) {
            LIBRARY_FILTERS.forEach { filter ->
                PulseChip(
                    label = filter,
                    selected = selectedFilter == filter,
                    onClick = { selectedFilter = if (selectedFilter == filter) null else filter },
                )
            }
        }

        PulseEmptyState(
            modifier = Modifier.testTag(LibraryTags.EMPTY_STATE),
            icon = Icons.Filled.FitnessCenter,
            title = if (isFiltered) "No matches" else "Nothing to show yet",
            body =
                if (isFiltered) {
                    "No exercises match this search. Clearing the search or the filter shows the whole library."
                } else {
                    "Your exercise library appears here once the catalogue is loaded."
                },
        )
    }
}
