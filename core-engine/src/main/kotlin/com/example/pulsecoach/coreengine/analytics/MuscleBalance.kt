package com.example.pulsecoach.coreengine.analytics

import com.example.pulsecoach.coremodel.BodyPart
import com.example.pulsecoach.coremodel.Muscle
import kotlin.math.ceil

/*
 * Contracts 12.3: muscle balance.
 *
 * The contract fixes six things, and this file implements exactly those:
 *
 * 1. "Normalize catalogue synonyms to 18 drawable groups."
 * 2. "Primary muscle weight = 1.0; secondary = 0.4."
 * 3. "If no recognized muscle exists, use body-part fallback; truly undrawable
 *    groups are omitted."
 * 4. "Effective load is completed set count times muscle weight, not kilograms
 *    moved."
 * 5. "Relative display levels 0..4 are normalized against the highest-loaded
 *    muscle in the same period."
 * 6. "Rank trained muscles descending and list untrained groups in anatomical
 *    order."
 *
 * The contract classifies this as *later* work, but the plan's §8.4 lists the
 * tests, so it is implemented rather than left as an undocumented gap.
 *
 * The module is pure Kotlin: the phone's body map and the routine preview both
 * consume [MuscleBalance], and neither has to know how the load was derived.
 * A plain block comment rather than KDoc: this describes the file, and KDoc attaches
 * to a declaration. As KDoc it would be a dangling comment that reads as
 * documentation of the declaration below it.
 */

/**
 * Contracts 12.3: catalogue synonyms normalise onto the drawable groups.
 *
 * The drawable groups are exactly the [Muscle] enum, which is declared in
 * anatomical order (chest, back, shoulders, arms, core, legs). Keeping that
 * order is what makes "list untrained groups in anatomical order" and the
 * tie-break rule in [MuscleBalanceCalculator] well defined.
 */
object MuscleTaxonomy {
    /** Contracts 12.3: the 18 drawable groups, in anatomical order. */
    val DRAWABLE_GROUPS: List<Muscle> = Muscle.entries.toList()

    // Declared before SYNONYMS: the synonym table calls key(), so these must
    // already be initialised or the object fails to construct.
    private val SEPARATORS = Regex("[_\\-]+")
    private val WHITESPACE = Regex("\\s+")

    /**
     * Synonym table. Built from the enum names first so every group's own name
     * resolves to itself, then extended with the catalogue spellings.
     */
    private val SYNONYMS: Map<String, Muscle> =
        buildMap {
            Muscle.entries.forEach { put(key(it.name), it) }

            // Chest
            put("chest", Muscle.PECTORALIS_MAJOR)
            put("pectorals", Muscle.PECTORALIS_MAJOR)
            put("pecs", Muscle.PECTORALIS_MAJOR)

            // Back
            put("lats", Muscle.LATISSIMUS_DORSI)
            put("latissimus", Muscle.LATISSIMUS_DORSI)
            put("traps", Muscle.TRAPEZIUS)
            put("rhomboid", Muscle.RHOMBOIDS)
            put("lower back", Muscle.ERECTOR_SPINAE)
            put("erectors", Muscle.ERECTOR_SPINAE)
            put("spinal erectors", Muscle.ERECTOR_SPINAE)

            // Shoulders. "shoulders" alone is ambiguous between the three deltoid
            // heads, so it resolves the same way the body-part fallback does rather
            // than silently picking an arbitrary head.
            put("shoulders", Muscle.DELTOID_LATERAL)
            put("front delts", Muscle.DELTOID_ANTERIOR)
            put("anterior deltoid", Muscle.DELTOID_ANTERIOR)
            put("side delts", Muscle.DELTOID_LATERAL)
            put("lateral deltoid", Muscle.DELTOID_LATERAL)
            put("rear delts", Muscle.DELTOID_POSTERIOR)
            put("posterior deltoid", Muscle.DELTOID_POSTERIOR)

            // Arms
            put("biceps", Muscle.BICEPS_BRACHII)
            put("triceps", Muscle.TRICEPS_BRACHII)
            put("forearm", Muscle.FOREARMS)
            put("grip", Muscle.FOREARMS)

            // Core
            put("abs", Muscle.RECTUS_ABDOMINIS)
            put("abdominals", Muscle.RECTUS_ABDOMINIS)
            put("abdominis", Muscle.RECTUS_ABDOMINIS)
            put("side abs", Muscle.OBLIQUES)

            // Legs
            put("quads", Muscle.QUADRICEPS)
            put("quad", Muscle.QUADRICEPS)
            put("hams", Muscle.HAMSTRINGS)
            put("glutes", Muscle.GLUTEUS_MAXIMUS)
            put("glute", Muscle.GLUTEUS_MAXIMUS)
            put("gluteus", Muscle.GLUTEUS_MAXIMUS)
            put("adductor", Muscle.ADDUCTORS)
            put("inner thigh", Muscle.ADDUCTORS)
            put("calf", Muscle.CALVES)
            put("calves", Muscle.CALVES)
        }

    /**
     * Contracts 12.3: the body-part fallback, used only when no muscle is
     * recognised. `CARDIO`, `FULL_BODY`, and `OTHER` are deliberately absent:
     * the contract says "truly undrawable groups are omitted", so they must
     * resolve to nothing rather than to an invented muscle.
     */
    private val BODY_PART_FALLBACK: Map<BodyPart, Muscle> =
        mapOf(
            BodyPart.CHEST to Muscle.PECTORALIS_MAJOR,
            BodyPart.BACK to Muscle.LATISSIMUS_DORSI,
            BodyPart.SHOULDERS to Muscle.DELTOID_LATERAL,
            BodyPart.UPPER_ARMS to Muscle.BICEPS_BRACHII,
            BodyPart.LOWER_ARMS to Muscle.FOREARMS,
            BodyPart.UPPER_LEGS to Muscle.QUADRICEPS,
            BodyPart.LOWER_LEGS to Muscle.CALVES,
            BodyPart.HIPS to Muscle.ADDUCTORS,
            BodyPart.GLUTES to Muscle.GLUTEUS_MAXIMUS,
            BodyPart.WAIST to Muscle.RECTUS_ABDOMINIS,
        )

    /**
     * Resolves a catalogue synonym, or null when nothing is recognised so the
     * caller can fall back to the body part.
     *
     * Case and separators are insignificant, because catalogue spellings arrive
     * as `PECTORALIS_MAJOR`, `pectoralis major`, and `pectoralis-major`.
     */
    fun normalise(synonym: String): Muscle? = SYNONYMS[key(synonym)]

    /** Contracts 12.3: a recognised muscle wins; otherwise the body part decides. */
    fun resolve(
        targetMuscle: Muscle?,
        bodyPart: BodyPart?,
    ): Muscle? = targetMuscle ?: bodyPart?.let { BODY_PART_FALLBACK[it] }

    private fun key(value: String): String =
        value
            .trim()
            .lowercase()
            .replace(SEPARATORS, " ")
            .replace(WHITESPACE, " ")
}

/** Contracts 12.3: which set count the balance is computed from. */
enum class MuscleSetFilter {
    /** Every completed set. */
    ALL_COMPLETED,

    /** Contracts 12.3: "optionally only hard sets". */
    HARD_ONLY,
}

/**
 * Contracts 12.3: one exercise's contribution.
 *
 * Deliberately free of load, reps, and tonnage: the contract is explicit that
 * effective load is a set count, so accepting kilograms here would make the
 * wrong behaviour expressible.
 */
data class MuscleSetEntry(
    val targetMuscle: Muscle?,
    val secondaryMuscles: Set<Muscle> = emptySet(),
    val bodyPart: BodyPart? = null,
    /** Completed sets for this exercise in the period. */
    val setCount: Int,
    /** The subset of [setCount] that was hard. */
    val hardSetCount: Int = setCount,
) {
    init {
        require(setCount >= 0) { "setCount must not be negative, was $setCount" }
        require(hardSetCount >= 0) { "hardSetCount must not be negative, was $hardSetCount" }
        require(hardSetCount <= setCount) {
            "hardSetCount ($hardSetCount) cannot exceed setCount ($setCount)"
        }
    }
}

/** One muscle's effective load in the period. */
data class MuscleLoad(
    val muscle: Muscle,
    val effectiveLoad: Double,
)

/**
 * The computed balance.
 *
 * [ranked] is descending and [untrained] is anatomical, so both orderings are
 * part of the value rather than something a caller re-derives.
 */
data class MuscleBalance(
    val loads: Map<Muscle, Double>,
    val ranked: List<MuscleLoad>,
    val untrained: List<Muscle>,
) {
    /** Contracts 12.3: the normalisation reference for the period. */
    val maxLoad: Double get() = ranked.firstOrNull()?.effectiveLoad ?: 0.0

    /**
     * Contracts 12.3: "Relative display levels 0..4 are normalized against the
     * highest-loaded muscle in the same period."
     *
     * An untrained muscle is level 0; the heaviest muscle is always level 4; and
     * a very small but non-zero load still reaches level 1 rather than rounding
     * away to nothing.
     */
    fun displayLevel(muscle: Muscle): Int {
        val load = loads[muscle] ?: 0.0
        if (load <= 0.0 || maxLoad <= 0.0) return 0
        return minOf(MAX_LEVEL, ceil(MAX_LEVEL * load / maxLoad).toInt())
    }

    companion object {
        /** Contracts 12.3: the display scale runs 0..4. */
        const val MAX_LEVEL = 4
    }
}

object MuscleBalanceCalculator {
    /** Contracts 12.3: "Primary muscle weight = 1.0". */
    const val PRIMARY_WEIGHT: Double = 1.0

    /** Contracts 12.3: "secondary = 0.4". */
    const val SECONDARY_WEIGHT: Double = 0.4

    /**
     * Computes the balance for a period.
     *
     * The same function serves the routine preview, the active preview, and
     * history; only the entries and the [filter] differ, which is how the
     * contract's "planned sets / completed sets / hard sets only" variants are
     * expressed without three near-identical code paths.
     */
    fun compute(
        entries: List<MuscleSetEntry>,
        filter: MuscleSetFilter = MuscleSetFilter.ALL_COMPLETED,
    ): MuscleBalance {
        val loads = linkedMapOf<Muscle, Double>()

        entries.forEach { entry ->
            val sets =
                when (filter) {
                    MuscleSetFilter.ALL_COMPLETED -> entry.setCount
                    MuscleSetFilter.HARD_ONLY -> entry.hardSetCount
                }
            if (sets <= 0) return@forEach

            MuscleTaxonomy.resolve(entry.targetMuscle, entry.bodyPart)?.let { primary ->
                loads[primary] = (loads[primary] ?: 0.0) + sets * PRIMARY_WEIGHT
            }
            entry.secondaryMuscles.forEach { secondary ->
                loads[secondary] = (loads[secondary] ?: 0.0) + sets * SECONDARY_WEIGHT
            }
        }

        // Contracts 12.3: descending by load, ties broken in anatomical order so
        // the result does not depend on map iteration order.
        val ranked =
            loads.entries
                .filter { it.value > 0.0 }
                .sortedWith(
                    compareByDescending<Map.Entry<Muscle, Double>> { it.value }.thenBy { it.key.ordinal },
                ).map { MuscleLoad(muscle = it.key, effectiveLoad = it.value) }

        val untrained = MuscleTaxonomy.DRAWABLE_GROUPS.filter { (loads[it] ?: 0.0) <= 0.0 }

        return MuscleBalance(loads = loads, ranked = ranked, untrained = untrained)
    }
}
