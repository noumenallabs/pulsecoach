package com.example.pulsecoach.phone.progress

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.pulsecoach.phone.ui.theme.PulseTheme
import kotlinx.collections.immutable.ImmutableList

/** Test handles for the strip. */
object ConsistencyStripTags {
    const val STRIP = "progress-consistency-strip"

    fun day(index: Int): String = "progress-consistency-day-$index"
}

/**
 * UX AD-36: consistency is shown as a record, never as a threat.
 *
 * Each cell is one day. A day that has a session is filled; a day that does not
 * is an outline. There is no streak counter, no "don't break it" copy, and no
 * colour that means failure — a missed day is an empty cell, which is a fact
 * rather than a judgement.
 *
 * ## Why the cells take their size from the container
 *
 * They used to be a fixed 20 dp, and that was wrong in a way nothing caught. The
 * strip is a fixed *count* of days — four weeks, so 28 — which means its natural
 * width is a constant: 28 cells plus 27 gaps is 668 dp. Progress gives it 339 dp
 * (411 dp of viewport, less the 20 dp screen inset twice and the 16 dp card
 * padding twice). So the last eight days were laid out past the edge of the card
 * and clipped, and every test passed, because none of them measured a width.
 *
 * A screenshot caught it. That is the argument for the harness in one line: the
 * defect was invisible to semantics, invisible to assertions about cell count and
 * description, and obvious in a picture.
 *
 * The fix is not a smaller constant. Any constant is a width the component can
 * outgrow — a longer range, a narrower phone, a larger font scale — so the cells
 * now divide the width they are given: `weight` for the width, `aspectRatio` for
 * the height. The strip fits by construction rather than by arithmetic that
 * happens to work at one size.
 *
 * ## Why the gap is `xxs`
 *
 * The gap comes out of the same budget as the cells, so it is the lever that
 * decides how large a day can be. At `xs` (4 dp) the 27 gaps cost 108 dp and
 * leave roughly 8 dp per day; at `xxs` (2 dp) they cost 54 dp and leave roughly
 * 10 dp. Neither is generous, and that is the honest consequence of asking for 28
 * distinguishable days across a phone. If the cells need to be larger, the answer
 * is a different layout — a 7-column calendar grid, which is what "calendar heat
 * strip" most naturally describes — and that is a design decision rather than a
 * bug fix. It is recorded in `QUALITY-AUDIT.md` rather than taken here.
 *
 * ## Why the parameter is an `ImmutableList`
 *
 * The Compose lint ruleset rejects a plain `List` parameter in a composable,
 * because a `List` is an unstable type: the compiler cannot prove it will not
 * change identity on every recomposition, so it treats the composable as
 * always-dirty. `ImmutableList` carries the guarantee, so a strip of thirty
 * cells recomposes only when the days actually change.
 */
@Composable
fun ConsistencyStrip(
    days: ImmutableList<Boolean>,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.testTag(ConsistencyStripTags.STRIP),
        horizontalArrangement = Arrangement.spacedBy(PulseTheme.spacing.xxs),
    ) {
        days.forEachIndexed { index, trained ->
            ConsistencyDay(
                trained = trained,
                index = index,
                // Weight is a row-scope modifier, so it is applied here rather
                // than inside the cell: it is the row that divides the width.
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun ConsistencyDay(
    trained: Boolean,
    index: Int,
    modifier: Modifier = Modifier,
) {
    val shape = MaterialTheme.shapes.extraSmall
    val description = if (trained) "Trained" else "No session"

    // Filled when trained, outlined when not. The difference is whether there is
    // a fill at all, which survives greyscale; two tints of the same shape would
    // not (AD-21).
    val stateModifier =
        if (trained) {
            Modifier.background(PulseTheme.accents.targetMet)
        } else {
            Modifier.border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
                shape = shape,
            )
        }

    Box(
        modifier =
            modifier
                // Square, whatever width the row gave it.
                .aspectRatio(1f)
                .clip(shape)
                .then(stateModifier)
                .testTag(ConsistencyStripTags.day(index))
                // The colour is not readable to assistive technology, and the
                // strip has no axis labels, so each cell states its own state.
                .semantics { contentDescription = description },
    )
}
