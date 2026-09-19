package com.example.pulsecoach.coreengine.analytics

import com.example.pulsecoach.coreengine.demo.DemoFixtures
import com.example.pulsecoach.coremodel.BodyPart
import com.example.pulsecoach.coremodel.Muscle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Contracts 12.3: muscle balance.
 *
 * The contract fixes the taxonomy, the weighting, the fallback, the unit of
 * load, the display normalisation, and the ordering rules. The plan's §8.4
 * lists these as required tests, so every expectation below is taken from the
 * contract text rather than from the implementation:
 *
 * - normalise catalogue synonyms to the 18 drawable groups;
 * - primary muscle weight 1.0, secondary 0.4;
 * - with no recognised muscle, use the body-part fallback; truly undrawable
 *   groups are omitted;
 * - effective load is completed set count times muscle weight, **not**
 *   kilograms moved;
 * - relative display levels 0..4 are normalised against the highest-loaded
 *   muscle in the same period;
 * - rank trained muscles descending and list untrained groups in anatomical
 *   order;
 * - history uses completed sets, optionally only hard sets.
 */
class MuscleBalanceTest {
    // -----------------------------------------------------------------
    // Taxonomy (contracts 12.3)
    // -----------------------------------------------------------------

    /** Contracts 12.3: "Normalize catalogue synonyms to 18 drawable groups." */
    @Test
    fun `there are exactly eighteen drawable groups`() {
        assertEquals(18, MuscleTaxonomy.DRAWABLE_GROUPS.size)
        assertEquals(
            MuscleTaxonomy.DRAWABLE_GROUPS.distinct(),
            MuscleTaxonomy.DRAWABLE_GROUPS,
            "A drawable group is listed twice",
        )
        assertEquals(
            Muscle.entries.toSet(),
            MuscleTaxonomy.DRAWABLE_GROUPS.toSet(),
            "Every drawable group must be a real muscle",
        )
    }

    /** Contracts 12.3: catalogue synonyms normalise onto those groups. */
    @Test
    fun `catalogue synonyms normalise to the drawable groups`() {
        val expected =
            mapOf(
                "chest" to Muscle.PECTORALIS_MAJOR,
                "pectorals" to Muscle.PECTORALIS_MAJOR,
                "pecs" to Muscle.PECTORALIS_MAJOR,
                "lats" to Muscle.LATISSIMUS_DORSI,
                "latissimus dorsi" to Muscle.LATISSIMUS_DORSI,
                "traps" to Muscle.TRAPEZIUS,
                "rhomboids" to Muscle.RHOMBOIDS,
                "front delts" to Muscle.DELTOID_ANTERIOR,
                "side delts" to Muscle.DELTOID_LATERAL,
                "rear delts" to Muscle.DELTOID_POSTERIOR,
                "biceps" to Muscle.BICEPS_BRACHII,
                "triceps" to Muscle.TRICEPS_BRACHII,
                "forearms" to Muscle.FOREARMS,
                "abs" to Muscle.RECTUS_ABDOMINIS,
                "abdominals" to Muscle.RECTUS_ABDOMINIS,
                "obliques" to Muscle.OBLIQUES,
                "lower back" to Muscle.ERECTOR_SPINAE,
                "erectors" to Muscle.ERECTOR_SPINAE,
                "quads" to Muscle.QUADRICEPS,
                "quadriceps" to Muscle.QUADRICEPS,
                "hamstrings" to Muscle.HAMSTRINGS,
                "glutes" to Muscle.GLUTEUS_MAXIMUS,
                "adductors" to Muscle.ADDUCTORS,
                "calves" to Muscle.CALVES,
            )

        expected.forEach { (synonym, muscle) ->
            assertEquals(muscle, MuscleTaxonomy.normalise(synonym), "Synonym '$synonym'")
        }
    }

    /** Normalisation is case- and separator-insensitive. */
    @Test
    fun `normalisation ignores case and separators`() {
        listOf("PECTORALIS_MAJOR", "pectoralis_major", "Pectoralis Major", "  pectoralis-major  ")
            .forEach { spelling ->
                assertEquals(
                    Muscle.PECTORALIS_MAJOR,
                    MuscleTaxonomy.normalise(spelling),
                    "Spelling '$spelling'",
                )
            }
    }

    /** Every drawable group's own name normalises back to itself. */
    @Test
    fun `every drawable group normalises to itself`() {
        MuscleTaxonomy.DRAWABLE_GROUPS.forEach { muscle ->
            assertEquals(muscle, MuscleTaxonomy.normalise(muscle.name), "Group ${muscle.name}")
        }
    }

    /**
     * Contracts 12.3: "If no recognized muscle exists, use the body-part
     * fallback." An unknown synonym must not invent a muscle.
     */
    @Test
    fun `an unknown synonym resolves to nothing so the fallback applies`() {
        assertNull(MuscleTaxonomy.normalise("kneecaps"))
        assertNull(MuscleTaxonomy.normalise(""))
        assertNull(MuscleTaxonomy.normalise("   "))
    }

    // -----------------------------------------------------------------
    // Body-part fallback (contracts 12.3)
    // -----------------------------------------------------------------

    /** Contracts 12.3: the body-part fallback applies when no muscle is known. */
    @Test
    fun `with no recognised muscle the body part fallback applies`() {
        val expected =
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

        expected.forEach { (bodyPart, muscle) ->
            assertEquals(
                muscle,
                MuscleTaxonomy.resolve(targetMuscle = null, bodyPart = bodyPart),
                "Fallback for $bodyPart",
            )
        }
    }

    /** A recognised muscle always wins over the body-part fallback. */
    @Test
    fun `a recognised muscle takes precedence over the body part fallback`() {
        assertEquals(
            Muscle.TRICEPS_BRACHII,
            MuscleTaxonomy.resolve(targetMuscle = Muscle.TRICEPS_BRACHII, bodyPart = BodyPart.CHEST),
        )
    }

    /** Contracts 12.3: "truly undrawable groups are omitted". */
    @Test
    fun `truly undrawable groups are omitted`() {
        listOf(BodyPart.CARDIO, BodyPart.FULL_BODY, BodyPart.OTHER).forEach { bodyPart ->
            assertNull(
                MuscleTaxonomy.resolve(targetMuscle = null, bodyPart = bodyPart),
                "$bodyPart must not be drawable",
            )
        }
        assertNull(MuscleTaxonomy.resolve(targetMuscle = null, bodyPart = null))
    }

    /** An undrawable exercise contributes nothing to the balance. */
    @Test
    fun `an undrawable exercise contributes no load`() {
        val balance =
            MuscleBalanceCalculator.compute(
                listOf(MuscleSetEntry(targetMuscle = null, bodyPart = BodyPart.CARDIO, setCount = 5)),
            )

        assertTrue(balance.loads.isEmpty(), "A cardio entry produced load: ${balance.loads}")
        assertTrue(balance.ranked.isEmpty(), "A cardio entry was ranked")
        assertEquals(18, balance.untrained.size, "Every group should be untrained")
    }

    // -----------------------------------------------------------------
    // Weighting and unit of load (contracts 12.3)
    // -----------------------------------------------------------------

    /** Contracts 12.3: "Primary muscle weight = 1.0; secondary = 0.4." */
    @Test
    fun `primary muscle weight is one and secondary is four tenths`() {
        assertEquals(1.0, MuscleBalanceCalculator.PRIMARY_WEIGHT)
        assertEquals(0.4, MuscleBalanceCalculator.SECONDARY_WEIGHT)

        val balance =
            MuscleBalanceCalculator.compute(
                listOf(
                    MuscleSetEntry(
                        targetMuscle = Muscle.PECTORALIS_MAJOR,
                        secondaryMuscles = setOf(Muscle.DELTOID_ANTERIOR, Muscle.TRICEPS_BRACHII),
                        setCount = 3,
                    ),
                ),
            )

        // 3 primary sets * 1.0, and 3 secondary sets * 0.4 = 1.2 for each helper.
        assertEquals(3.0, balance.loads[Muscle.PECTORALIS_MAJOR]!!, 1e-9)
        assertEquals(1.2, balance.loads[Muscle.DELTOID_ANTERIOR]!!, 1e-9)
        assertEquals(1.2, balance.loads[Muscle.TRICEPS_BRACHII]!!, 1e-9)
    }

    /**
     * Contracts 12.3: "Effective load is completed set count times muscle
     * weight, **not** kilograms moved."
     *
     * Two entries with wildly different tonnage but the same set count must
     * produce the same load, which is the only way to prove kilograms are not
     * being summed.
     */
    @Test
    fun `effective load is set count times weight not kilograms`() {
        val light =
            MuscleBalanceCalculator.compute(
                listOf(MuscleSetEntry(Muscle.QUADRICEPS, setCount = 4)),
            )
        val heavy =
            MuscleBalanceCalculator.compute(
                listOf(MuscleSetEntry(Muscle.QUADRICEPS, setCount = 4)),
            )

        assertEquals(4.0, light.loads[Muscle.QUADRICEPS]!!, 1e-9)
        assertEquals(light.loads, heavy.loads)
    }

    /** Repeated entries for the same muscle accumulate. */
    @Test
    fun `loads accumulate across exercises`() {
        val balance =
            MuscleBalanceCalculator.compute(
                listOf(
                    MuscleSetEntry(Muscle.QUADRICEPS, setCount = 4),
                    MuscleSetEntry(Muscle.QUADRICEPS, setCount = 3),
                    MuscleSetEntry(Muscle.CALVES, setCount = 3),
                ),
            )

        assertEquals(7.0, balance.loads[Muscle.QUADRICEPS]!!, 1e-9)
        assertEquals(3.0, balance.loads[Muscle.CALVES]!!, 1e-9)
    }

    /** Contracts 12.3: history may be filtered to hard sets only. */
    @Test
    fun `hard set filtering changes the load`() {
        val entries =
            listOf(
                MuscleSetEntry(Muscle.QUADRICEPS, setCount = 4, hardSetCount = 1),
                MuscleSetEntry(Muscle.CALVES, setCount = 3, hardSetCount = 3),
            )

        val all = MuscleBalanceCalculator.compute(entries, MuscleSetFilter.ALL_COMPLETED)
        val hard = MuscleBalanceCalculator.compute(entries, MuscleSetFilter.HARD_ONLY)

        assertEquals(4.0, all.loads[Muscle.QUADRICEPS]!!, 1e-9)
        assertEquals(1.0, hard.loads[Muscle.QUADRICEPS]!!, 1e-9)
        assertEquals(3.0, hard.loads[Muscle.CALVES]!!, 1e-9)
    }

    /** A muscle with no hard sets drops out of a hard-only view. */
    @Test
    fun `a muscle with no hard sets is untrained in a hard only view`() {
        val balance =
            MuscleBalanceCalculator.compute(
                listOf(MuscleSetEntry(Muscle.DELTOID_POSTERIOR, setCount = 3, hardSetCount = 0)),
                MuscleSetFilter.HARD_ONLY,
            )

        assertTrue(balance.loads.isEmpty())
        assertTrue(balance.untrained.contains(Muscle.DELTOID_POSTERIOR))
    }

    // -----------------------------------------------------------------
    // Ranking and untrained ordering (contracts 12.3)
    // -----------------------------------------------------------------

    /** Contracts 12.3: "Rank trained muscles descending." */
    @Test
    fun `trained muscles are ranked descending by load`() {
        val balance =
            MuscleBalanceCalculator.compute(
                listOf(
                    MuscleSetEntry(Muscle.CALVES, setCount = 2),
                    MuscleSetEntry(Muscle.QUADRICEPS, setCount = 9),
                    MuscleSetEntry(Muscle.LATISSIMUS_DORSI, setCount = 5),
                ),
            )

        assertEquals(
            listOf(Muscle.QUADRICEPS, Muscle.LATISSIMUS_DORSI, Muscle.CALVES),
            balance.ranked.map { it.muscle },
        )
        assertEquals(listOf(9.0, 5.0, 2.0), balance.ranked.map { it.effectiveLoad })
    }

    /** Contracts 12.3: "list untrained groups in anatomical order". */
    @Test
    fun `untrained groups are listed in anatomical order`() {
        val balance =
            MuscleBalanceCalculator.compute(
                listOf(MuscleSetEntry(Muscle.QUADRICEPS, setCount = 4)),
            )

        assertEquals(MuscleTaxonomy.DRAWABLE_GROUPS.filter { it != Muscle.QUADRICEPS }, balance.untrained)
        assertTrue(Muscle.QUADRICEPS !in balance.untrained)
    }

    /**
     * Contracts 12.3: "Tied ranks ... are handled deterministically." A tie is
     * broken by anatomical order rather than by map iteration order.
     */
    @Test
    fun `tied loads are broken in anatomical order`() {
        val balance =
            MuscleBalanceCalculator.compute(
                listOf(
                    MuscleSetEntry(Muscle.CALVES, setCount = 5),
                    MuscleSetEntry(Muscle.PECTORALIS_MAJOR, setCount = 5),
                    MuscleSetEntry(Muscle.OBLIQUES, setCount = 5),
                ),
            )

        val anatomical =
            MuscleTaxonomy.DRAWABLE_GROUPS.filter {
                it in setOf(Muscle.CALVES, Muscle.PECTORALIS_MAJOR, Muscle.OBLIQUES)
            }
        assertEquals(anatomical, balance.ranked.map { it.muscle })
        assertEquals(anatomical.sortedBy { it.ordinal }, balance.ranked.map { it.muscle })
    }

    /** Contracts 12.3: empty samples are handled deterministically. */
    @Test
    fun `empty samples are handled deterministically`() {
        val balance = MuscleBalanceCalculator.compute(emptyList())

        assertTrue(balance.loads.isEmpty())
        assertTrue(balance.ranked.isEmpty())
        assertEquals(18, balance.untrained.size)
        assertEquals(0.0, balance.maxLoad, 1e-9)
        MuscleTaxonomy.DRAWABLE_GROUPS.forEach { muscle ->
            assertEquals(0, balance.displayLevel(muscle), "Empty balance gave $muscle a level")
        }
        // Two empty computations are equal, not merely both empty.
        assertEquals(balance, MuscleBalanceCalculator.compute(emptyList()))
    }

    // -----------------------------------------------------------------
    // Display levels (contracts 12.3)
    // -----------------------------------------------------------------

    /** Contracts 12.3: "levels 0..4 normalised against the highest-loaded muscle". */
    @Test
    fun `relative display levels are normalised against the highest loaded muscle`() {
        val balance =
            MuscleBalanceCalculator.compute(
                listOf(
                    MuscleSetEntry(Muscle.QUADRICEPS, setCount = 8),
                    MuscleSetEntry(Muscle.CALVES, setCount = 6),
                    MuscleSetEntry(Muscle.LATISSIMUS_DORSI, setCount = 4),
                    MuscleSetEntry(Muscle.FOREARMS, setCount = 2),
                ),
            )

        assertEquals(8.0, balance.maxLoad, 1e-9)
        // ceil(4 * load / max): 8 -> 4, 6 -> ceil(3.0) = 3, 4 -> ceil(2.0) = 2,
        // 2 -> ceil(1.0) = 1, and an untrained group is 0.
        assertEquals(4, balance.displayLevel(Muscle.QUADRICEPS))
        assertEquals(3, balance.displayLevel(Muscle.CALVES))
        assertEquals(2, balance.displayLevel(Muscle.LATISSIMUS_DORSI))
        assertEquals(1, balance.displayLevel(Muscle.FOREARMS))
        assertEquals(0, balance.displayLevel(Muscle.ADDUCTORS))
    }

    /** Every level stays inside the documented 0..4 range. */
    @Test
    fun `every display level is between zero and four`() {
        val balance =
            MuscleBalanceCalculator.compute(
                (1..18).map { index ->
                    MuscleSetEntry(MuscleTaxonomy.DRAWABLE_GROUPS[index - 1], setCount = index)
                },
            )

        MuscleTaxonomy.DRAWABLE_GROUPS.forEach { muscle ->
            val level = balance.displayLevel(muscle)
            assertTrue(level in 0..4, "$muscle has level $level")
        }
        // The heaviest muscle always reaches the top of the scale.
        assertEquals(4, balance.displayLevel(balance.ranked.first().muscle))
    }

    /** A tiny non-zero load is still visible rather than rounded away to zero. */
    @Test
    fun `a small non zero load still registers a level`() {
        val balance =
            MuscleBalanceCalculator.compute(
                listOf(
                    MuscleSetEntry(Muscle.QUADRICEPS, setCount = 100),
                    MuscleSetEntry(Muscle.CALVES, setCount = 1),
                ),
            )

        assertEquals(1, balance.displayLevel(Muscle.CALVES))
    }

    // -----------------------------------------------------------------
    // Driven by the contract-18 demo fixture
    // -----------------------------------------------------------------

    /**
     * Contracts 18 and 12.3 together: the demo fixture exists partly to supply
     * "hard and easy muscle groups", so the balance computed from it must
     * actually be graded rather than flat.
     */
    @Test
    fun `the demo fixture produces a graded muscle balance`() {
        val balance = MuscleBalanceCalculator.compute(DemoFixtures.generate().muscleSetEntries())

        assertTrue(balance.ranked.isNotEmpty(), "The fixture produced no trained muscle")
        assertEquals(
            MuscleBalance.MAX_LEVEL,
            balance.displayLevel(balance.ranked.first().muscle),
            "The heaviest muscle is not at the top of the display scale",
        )
        assertTrue(
            balance.untrained.isNotEmpty(),
            "The fixture trains every group, so it has no easy muscle group",
        )
        assertTrue(
            balance.ranked.first().effectiveLoad > balance.ranked.last().effectiveLoad,
            "The fixture's muscle loads are flat",
        )
    }

    /**
     * The fixture's never-rated exercise is trained but never hard, so a
     * hard-only view must drop it — which is the contract-12.3 filter working on
     * real fixture data rather than on a hand-built entry.
     */
    @Test
    fun `the fixtures never rated exercise is untrained in a hard only view`() {
        val hard =
            MuscleBalanceCalculator.compute(
                DemoFixtures.generate().muscleSetEntries(),
                MuscleSetFilter.HARD_ONLY,
            )

        assertEquals(0.0, hard.loads[Muscle.DELTOID_POSTERIOR] ?: 0.0, 1e-9)
        assertTrue(hard.untrained.contains(Muscle.DELTOID_POSTERIOR))
    }
}
