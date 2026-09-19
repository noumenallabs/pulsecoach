package com.example.pulsecoach.phone.ui

/**
 * Spec 14.1 and contracts 6: numeric entry.
 *
 * The rules here are small but they are the difference between a set that is
 * logged correctly and one that is silently wrong: a blank field is not a zero,
 * and a decimal comma is not a malformed number.
 */
object DecimalInput {
    /**
     * Spec 14.1: "numeric fields accept either comma or period as the decimal
     * separator, [and] distinguish blank from zero".
     *
     * Returns `null` for blank, unparseable, or non-finite input. `null` is
     * deliberately overloaded for "no value", because a blank field and a field
     * the user mistyped must both be re-asked rather than coerced to `0.0`.
     */
    fun parse(text: String): Double? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null

        // A second separator means this is not a number, not that we should
        // guess: "1,2,3" has no single sensible reading.
        if (trimmed.count { it == ',' || it == '.' } > 1) return null

        val value = trimmed.replace(',', '.').toDoubleOrNull() ?: return null
        return value.takeIf { it.isFinite() }
    }

    /**
     * Spec 14.1: "select their value for quick replacement".
     *
     * Selecting on focus would destroy a value the user only meant to look at,
     * so the selection is offered only for a deliberate edit. The range is
     * half-open, matching `TextRange`, so `"60.0"` yields `0..3`.
     */
    fun selectionFor(
        text: String,
        isDeliberateEdit: Boolean,
    ): IntRange? = if (isDeliberateEdit && text.isNotEmpty()) 0 until text.length else null
}

/** Spec 14.1: how a repetition count is presented. */
data class RepsDisplay(
    val perSide: Int?,
    /** The canonical value, which is what is stored regardless of presentation. */
    val canonicalTotal: Int,
    val label: String,
)

/**
 * Spec 14.1: "unilateral exercises display repetitions per side while storing an
 * explicit canonical total."
 *
 * The total is the stored value and the per-side figure is derived, so changing
 * the presentation can never change what is recorded. An odd total keeps its
 * canonical value and shows whole repetitions per side, because half a
 * repetition is not something a user can perform.
 */
object UnilateralReps {
    fun display(
        canonicalTotal: Int,
        isPerSide: Boolean,
    ): RepsDisplay =
        if (isPerSide) {
            RepsDisplay(
                perSide = canonicalTotal / 2,
                canonicalTotal = canonicalTotal,
                label = "${canonicalTotal / 2} / side",
            )
        } else {
            RepsDisplay(
                perSide = null,
                canonicalTotal = canonicalTotal,
                label = canonicalTotal.toString(),
            )
        }
}
