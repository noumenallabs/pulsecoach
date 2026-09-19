package com.example.pulsecoach.phone.ui

import com.example.pulsecoach.coremodel.EffortRating
import com.example.pulsecoach.coremodel.EffortScalePreference
import java.util.Locale

/**
 * Contracts 5.1: "Historical display keeps the scale used when the set was
 * logged."
 *
 * Effort is stored canonically as RIR (spec 2.14), so a set logged under RPE
 * would read differently if it were rendered with today's preference. A workout
 * the user remembers as "RPE 7" must keep saying "RPE 7" afterwards.
 */
object HistoryEffortFormatter {
    fun format(
        rir: Double?,
        loggedScale: EffortScalePreference?,
    ): String {
        // Contracts 8: an unrated set shows nothing rather than a zero, because
        // "RIR 0" means failure and blank means unrated.
        if (rir == null) return ""

        val rating = EffortRating.fromRir(rir)
        return when (loggedScale) {
            EffortScalePreference.RPE -> {
                String.format(Locale.ROOT, "RPE %.1f", rating.toRpe())
            }

            // RIR is the canonical scale, so it is also the fallback for a set
            // logged before a scale was recorded.
            EffortScalePreference.RIR, EffortScalePreference.OFF, null -> {
                String.format(Locale.ROOT, "RIR %.1f", rating.rir)
            }
        }
    }
}
