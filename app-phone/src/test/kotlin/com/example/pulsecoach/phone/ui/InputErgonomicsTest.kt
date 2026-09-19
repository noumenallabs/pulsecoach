package com.example.pulsecoach.phone.ui

import com.example.pulsecoach.coremodel.EffortScalePreference
import com.example.pulsecoach.phone.settings.DisplayUnit
import com.example.pulsecoach.phone.settings.SettingsState
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Spec 14.1 and contracts 17: input ergonomics and historical display.
 */
class InputErgonomicsTest {
    // =================================================================
    // 14.1 / C 6 Decimal entry
    // =================================================================

    /** S 14.1: "numeric fields accept either comma or period as the decimal separator". */
    @Test
    fun `a decimal field accepts both a comma and a period`() {
        assertEquals(12.5, DecimalInput.parse("12,5"))
        assertEquals(12.5, DecimalInput.parse("12.5"))
        assertEquals(0.5, DecimalInput.parse(",5"))
    }

    /** S 14.1: "distinguish blank from zero". */
    @Test
    fun `a blank field is null while an explicit zero is zero`() {
        assertNull(DecimalInput.parse(""), "Blank was read as a value")
        assertNull(DecimalInput.parse("   "), "Whitespace was read as a value")
        assertEquals(0.0, DecimalInput.parse("0"))
        assertEquals(0.0, DecimalInput.parse("0,0"))
    }

    /** S 14.1: unparseable text is rejected rather than silently coerced to zero. */
    @Test
    fun `unparseable text is rejected`() {
        assertNull(DecimalInput.parse("abc"))
        assertNull(DecimalInput.parse("-"))
        assertNull(DecimalInput.parse("1,2,3"))
        assertNull(DecimalInput.parse(Double.NaN.toString()))
    }

    /** S 14.1: "select their value for quick replacement". */
    @Test
    fun `editing a populated field selects the whole value`() {
        // The range is half-open, matching TextRange: "60.0" is four characters.
        assertEquals(0 until 4, DecimalInput.selectionFor("60.0", isDeliberateEdit = true))
        assertEquals(0 until 4, DecimalInput.selectionFor("12,5", isDeliberateEdit = true))
    }

    /** S 14.1: focusing without intending to replace must not destroy the value. */
    @Test
    fun `focusing a populated field does not select the value`() {
        assertNull(DecimalInput.selectionFor("60.0", isDeliberateEdit = false))
    }

    /** S 14.1: a blank field has nothing to select. */
    @Test
    fun `a blank field has no selection`() {
        assertNull(DecimalInput.selectionFor("", isDeliberateEdit = true))
    }

    // =================================================================
    // 14.1 Unilateral repetition semantics
    // =================================================================

    /** S 14.1: "unilateral exercises display repetitions per side while storing a canonical total". */
    @Test
    fun `a unilateral exercise displays repetitions per side but stores the total`() {
        val display = UnilateralReps.display(canonicalTotal = 8, isPerSide = true)

        assertEquals(4, display.perSide)
        assertEquals(8, display.canonicalTotal, "The stored total must remain the canonical value")
        assertEquals("4 / side", display.label)
    }

    /** S 14.1: a bilateral exercise shows the plain total. */
    @Test
    fun `a bilateral exercise displays the total`() {
        val display = UnilateralReps.display(canonicalTotal = 8, isPerSide = false)

        assertNull(display.perSide)
        assertEquals("8", display.label)
    }

    /** S 14.1: an odd total still reports a whole canonical total. */
    @Test
    fun `an odd unilateral total keeps the canonical total intact`() {
        val display = UnilateralReps.display(canonicalTotal = 9, isPerSide = true)

        assertEquals(9, display.canonicalTotal)
        assertEquals(4, display.perSide, "Half-reps are not shown per side")
    }

    // =================================================================
    // C 5.1 Historical display keeps the logged scale
    // =================================================================

    /** C 5.1: "Historical display keeps the scale used when the set was logged." */
    @Test
    fun `history renders a set in the scale it was logged in`() {
        // Logged under RPE, while the user's current preference is RIR.
        assertEquals("RPE 7.0", HistoryEffortFormatter.format(rir = 3.0, loggedScale = EffortScalePreference.RPE))
        assertEquals("RIR 3.0", HistoryEffortFormatter.format(rir = 3.0, loggedScale = EffortScalePreference.RIR))
    }

    /** C 8: an unrated set shows nothing rather than a zero. */
    @Test
    fun `an unrated set renders no effort value`() {
        assertEquals("", HistoryEffortFormatter.format(rir = null, loggedScale = EffortScalePreference.RIR))
    }

    /** C 5.1: a legacy set with no recorded scale falls back to the canonical RIR. */
    @Test
    fun `a set with no recorded scale falls back to RIR`() {
        assertEquals("RIR 2.0", HistoryEffortFormatter.format(rir = 2.0, loggedScale = null))
    }

    // =================================================================
    // 14.1.7 Settings
    // =================================================================

    /** S 14.1.7: "Settings reflects spoken cues, units, language, and Health Connect state." */
    @Test
    fun `settings reflects spoken cues units language and health connect state`() {
        val settings =
            SettingsState(
                spokenCuesEnabled = false,
                displayUnit = DisplayUnit.POUNDS,
                languageTag = "fr-FR",
                healthConnectEnabled = true,
            )

        assertFalse(settings.spokenCuesEnabled)
        assertEquals(DisplayUnit.POUNDS, settings.displayUnit)
        assertEquals("fr-FR", settings.languageTag)
        assertTrue(settings.healthConnectEnabled)
    }

    /** C 16: the inherited defaults are kg, sound on, English, and Health Connect off. */
    @Test
    fun `settings defaults match the inherited openGym defaults`() {
        val settings = SettingsState.defaults()

        assertTrue(settings.spokenCuesEnabled, "Spoken cues default to on")
        assertEquals(DisplayUnit.KILOGRAMS, settings.displayUnit, "Weight defaults to kilograms")
        assertEquals("en-US", settings.languageTag)
        assertFalse(settings.healthConnectEnabled, "Health Connect must default to off")
    }
}
