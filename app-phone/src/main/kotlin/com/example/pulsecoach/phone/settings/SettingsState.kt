package com.example.pulsecoach.phone.settings

/** Contracts 16: the inherited display unit preference. */
enum class DisplayUnit(
    val label: String,
) {
    KILOGRAMS("kg"),
    POUNDS("lb"),
}

/**
 * Spec 14.1.7: "Settings reflects spoken cues, units, language, and Health
 * Connect state."
 *
 * Canonical storage is always SI, so [displayUnit] is a presentation choice and
 * never changes what is stored (spec 14.1: "changing display units converts
 * values from canonical SI storage; it never relabels an unchanged number").
 */
data class SettingsState(
    val spokenCuesEnabled: Boolean,
    val displayUnit: DisplayUnit,
    val languageTag: String,
    val healthConnectEnabled: Boolean,
) {
    companion object {
        /**
         * Contracts 16: the defaults inherited from openGym where relevant —
         * kilograms, sound on, English, and Health Connect off (spec 4.1.5).
         */
        fun defaults(): SettingsState =
            SettingsState(
                spokenCuesEnabled = true,
                displayUnit = DisplayUnit.KILOGRAMS,
                languageTag = "en-US",
                healthConnectEnabled = false,
            )
    }
}
