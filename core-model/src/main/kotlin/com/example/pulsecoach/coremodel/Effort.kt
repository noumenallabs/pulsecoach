package com.example.pulsecoach.coremodel

/**
 * Effort (RIR/RPE) rating and its documented normalisation.
 *
 * Spec 2.14: "RIR is the internal effort scale. RPE is a display/input
 * preference and is converted to RIR at the domain boundary."
 * Contracts 8 defines the conversion and the range rules.
 *
 * The canonical stored quantity is always RIR. RPE exists only as a display
 * or input preference, so a rating that originated as RPE is normalised on
 * construction and never round-trips through two conversions.
 */
@JvmInline
value class EffortRating private constructor(
    val rir: Double,
) {
    /** RIR 0 is a valid "failure" rating and is distinct from blank (null). */
    val isFailure: Boolean get() = rir == 0.0

    val isHard: Boolean get() = rir <= HARD_RIR

    /** Contracts 8: `rpe = 10 - rir`, rounded to one decimal. */
    fun toRpe(): Double = roundToOneDecimal(RPE_MAX - rir)

    fun display(preference: EffortScalePreference): Double =
        when (preference) {
            EffortScalePreference.RIR -> roundToOneDecimal(rir)
            EffortScalePreference.RPE -> toRpe()
            EffortScalePreference.OFF -> roundToOneDecimal(rir)
        }

    override fun toString(): String = "RIR $rir"

    companion object {
        /** Contracts 8: `HARD_RIR = 3`. */
        const val HARD_RIR: Double = 3.0

        const val RIR_MIN: Double = 0.0
        const val RIR_MAX: Double = 10.0
        const val RPE_MIN: Double = 6.0
        const val RPE_MAX: Double = 10.0
        const val STEP: Double = 0.5

        /** RIR is on a 0.5 grid across its full range. */
        fun fromRir(value: Double): EffortRating {
            require(value in RIR_MIN..RIR_MAX) {
                "RIR must be between $RIR_MIN and $RIR_MAX, was $value"
            }
            return EffortRating(snap(value))
        }

        /** Contracts 8: `rir = 10 - rpe`, rounded to one decimal. */
        fun fromRpe(value: Double): EffortRating {
            require(value in RPE_MIN..RPE_MAX) {
                "RPE must be between $RPE_MIN and $RPE_MAX, was $value"
            }
            return EffortRating(snap(roundToOneDecimal(RPE_MAX - value)))
        }

        /**
         * Contracts 8: "If malformed input contains both, RIR wins."
         * Returns null when neither is present, because blank is not zero.
         */
        fun from(
            rir: Double?,
            rpe: Double?,
        ): EffortRating? =
            when {
                rir != null -> fromRir(rir)
                rpe != null -> fromRpe(rpe)
                else -> null
            }

        private fun snap(value: Double): Double {
            val snapped = roundToIncrement(value, STEP)
            return snapped.coerceIn(RIR_MIN, RIR_MAX)
        }
    }
}

/** Spec 2.14 and contracts 16: the user's chosen effort scale. */
enum class EffortScalePreference { OFF, RIR, RPE }

/**
 * Contracts 8: "Display scale follows explicit profile preference. If effort
 * logging is off and imported history exists, use whichever scale has more
 * stored records."
 */
fun resolveDisplayScale(
    preference: EffortScalePreference,
    storedRirCount: Int,
    storedRpeCount: Int,
): EffortScalePreference =
    when (preference) {
        EffortScalePreference.RIR, EffortScalePreference.RPE -> {
            preference
        }

        EffortScalePreference.OFF -> {
            if (storedRpeCount > storedRirCount) {
                EffortScalePreference.RPE
            } else {
                EffortScalePreference.RIR
            }
        }
    }
