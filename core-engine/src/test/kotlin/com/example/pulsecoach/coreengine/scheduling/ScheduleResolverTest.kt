package com.example.pulsecoach.coreengine.scheduling

import com.example.pulsecoach.coremodel.DateOverride
import com.example.pulsecoach.coremodel.RoutineId
import com.example.pulsecoach.coremodel.ScheduledDay
import com.example.pulsecoach.coremodel.Weekday
import com.example.pulsecoach.coremodel.WeeklySchedule
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Contracts 13: the effective-routine resolver.
 *
 * The contract's rules:
 *
 * - "Weekly schedule maps weekday to routine or rest."
 * - "A date override may select a different routine, explicit rest, or return
 *   to weekly default."
 * - "Date override wins; invalid/missing routine references fall back to weekly
 *   default only when no explicit rest override exists."
 * - "Schedule is preference, not authority over an accepted active watch
 *   session."
 *
 * Destination per the contract: `core-engine` owns the daily-plan resolver.
 */
class ScheduleResolverTest {
    private val push = RoutineId("routine-push")
    private val pull = RoutineId("routine-pull")
    private val legs = RoutineId("routine-legs")
    private val known = setOf(push, pull, legs)

    /** Monday 2026-06-01, the anchor used across the suite. */
    private val monday = LocalDate.of(2026, 6, 1)
    private val wednesday = LocalDate.of(2026, 6, 3)
    private val saturday = LocalDate.of(2026, 6, 6)

    private val weekly =
        WeeklySchedule.of(
            Weekday.MONDAY to ScheduledDay.Routine(push),
            Weekday.WEDNESDAY to ScheduledDay.Routine(pull),
            Weekday.FRIDAY to ScheduledDay.Routine(legs),
        )

    private fun resolve(
        date: LocalDate,
        overrides: Map<LocalDate, DateOverride> = emptyMap(),
        schedule: WeeklySchedule = weekly,
        routines: Set<RoutineId> = known,
    ) = ScheduleResolver.resolve(date, schedule, overrides, routines)

    // -----------------------------------------------------------------
    // The weekly default
    // -----------------------------------------------------------------

    /** Contracts 13: with no override the weekly schedule decides. */
    @Test
    fun `the weekly schedule supplies the routine when no override exists`() {
        val resolved = resolve(monday)

        assertEquals(push, resolved.routineId)
        assertEquals(ScheduleSource.WEEKLY_DEFAULT, resolved.source)
        assertEquals(Weekday.MONDAY, resolved.weekday)
        assertEquals(monday, resolved.date)
        assertTrue(!resolved.isRest)
    }

    /** An unassigned weekday is a rest day. */
    @Test
    fun `an unassigned weekday resolves to rest`() {
        val resolved = resolve(LocalDate.of(2026, 6, 2))

        assertNull(resolved.routineId)
        assertTrue(resolved.isRest)
        assertEquals(ScheduleSource.NO_SCHEDULE, resolved.source)
    }

    /** Contracts 13: an explicit weekly rest day is rest, not "no schedule". */
    @Test
    fun `an explicit weekly rest day resolves to rest`() {
        val schedule =
            WeeklySchedule.of(
                Weekday.MONDAY to ScheduledDay.Routine(push),
                Weekday.TUESDAY to ScheduledDay.Rest,
            )

        val resolved = resolve(LocalDate.of(2026, 6, 2), schedule = schedule)

        assertTrue(resolved.isRest)
        assertEquals(ScheduleSource.NO_SCHEDULE, resolved.source)
    }

    // -----------------------------------------------------------------
    // Date overrides (contracts 13)
    // -----------------------------------------------------------------

    /** Contracts 13: "Date override wins." */
    @Test
    fun `a date override selects a different routine`() {
        val resolved =
            resolve(
                monday,
                overrides = mapOf(monday to DateOverride(monday, ScheduledDay.Routine(legs))),
            )

        assertEquals(legs, resolved.routineId)
        assertEquals(ScheduleSource.DATE_OVERRIDE, resolved.source)
    }

    /**
     * Contracts 13: an override may select "explicit rest". An explicit rest is
     * honoured absolutely — it must not be replaced by the weekly default.
     */
    @Test
    fun `an explicit rest override wins over a scheduled routine`() {
        val resolved =
            resolve(
                wednesday,
                overrides = mapOf(wednesday to DateOverride(wednesday, ScheduledDay.Rest)),
            )

        assertNull(resolved.routineId)
        assertTrue(resolved.isRest)
        assertEquals(ScheduleSource.EXPLICIT_REST, resolved.source)
    }

    /** Contracts 13: an override may "return to weekly default" — by removal. */
    @Test
    fun `clearing an override returns to the weekly default`() {
        val withOverride =
            resolve(
                monday,
                overrides = mapOf(monday to DateOverride(monday, ScheduledDay.Routine(legs))),
            )
        val cleared = resolve(monday, overrides = emptyMap())

        assertEquals(legs, withOverride.routineId)
        assertEquals(push, cleared.routineId)
        assertEquals(ScheduleSource.WEEKLY_DEFAULT, cleared.source)
    }

    /**
     * Contracts 13: "invalid/missing routine references fall back to weekly
     * default only when no explicit rest override exists."
     */
    @Test
    fun `a dangling routine override falls back to the weekly default`() {
        val deleted = RoutineId("routine-deleted")
        val resolved =
            resolve(
                monday,
                overrides = mapOf(monday to DateOverride(monday, ScheduledDay.Routine(deleted))),
            )

        assertEquals(push, resolved.routineId)
        assertEquals(ScheduleSource.WEEKLY_DEFAULT, resolved.source)
        assertTrue(resolved.overrideWasDangling, "The dangling override was not reported")
    }

    /**
     * The mirror of the previous test: a dangling override falls back, but an
     * explicit rest override does not. The distinction is the whole content of
     * the contract's "only when no explicit rest override exists".
     */
    @Test
    fun `a dangling override does not override an explicit rest`() {
        val deleted = RoutineId("routine-deleted")

        val dangling =
            resolve(
                monday,
                overrides = mapOf(monday to DateOverride(monday, ScheduledDay.Routine(deleted))),
            )
        val explicitRest =
            resolve(
                monday,
                overrides = mapOf(monday to DateOverride(monday, ScheduledDay.Rest)),
            )

        assertEquals(push, dangling.routineId, "A dangling reference should fall back")
        assertNull(explicitRest.routineId, "An explicit rest should not fall back")
        assertEquals(ScheduleSource.EXPLICIT_REST, explicitRest.source)
    }

    /** A dangling reference on a rest weekday stays rest. */
    @Test
    fun `a dangling override on a rest weekday resolves to rest`() {
        val resolved =
            resolve(
                LocalDate.of(2026, 6, 2),
                overrides =
                    mapOf(
                        LocalDate.of(2026, 6, 2) to
                            DateOverride(
                                LocalDate.of(2026, 6, 2),
                                ScheduledDay.Routine(RoutineId("routine-deleted")),
                            ),
                    ),
            )

        assertTrue(resolved.isRest)
        assertEquals(ScheduleSource.NO_SCHEDULE, resolved.source)
        assertTrue(resolved.overrideWasDangling)
    }

    /**
     * Contracts 13: an override may move a routine onto a rest day. This is the
     * case the demo fixture exercises.
     */
    @Test
    fun `an override may move a routine onto a rest day`() {
        val resolved =
            resolve(
                saturday,
                overrides = mapOf(saturday to DateOverride(saturday, ScheduledDay.Routine(pull))),
            )

        assertEquals(pull, resolved.routineId)
        assertEquals(Weekday.SATURDAY, resolved.weekday)
        assertEquals(ScheduleSource.DATE_OVERRIDE, resolved.source)
    }

    /** An override only applies to its own date. */
    @Test
    fun `an override does not leak to another date`() {
        val overrides = mapOf(monday to DateOverride(monday, ScheduledDay.Routine(legs)))

        assertEquals(legs, resolve(monday, overrides).routineId)
        assertEquals(
            pull,
            resolve(wednesday, overrides).routineId,
            "The Monday override affected Wednesday",
        )
        assertTrue(resolve(LocalDate.of(2026, 6, 8), overrides).routineId == push)
    }

    // -----------------------------------------------------------------
    // Dangling weekly defaults
    // -----------------------------------------------------------------

    /**
     * Contracts 13: a missing routine reference is invalid wherever it appears.
     * A weekly default pointing at a deleted routine must not resolve to a
     * routine that no longer exists.
     */
    @Test
    fun `a dangling weekly default resolves to no routine`() {
        val schedule =
            WeeklySchedule.of(
                Weekday.MONDAY to ScheduledDay.Routine(RoutineId("routine-deleted")),
            )

        val resolved = resolve(monday, schedule = schedule)

        assertNull(resolved.routineId)
        assertTrue(resolved.isRest)
        assertEquals(ScheduleSource.NO_SCHEDULE, resolved.source)
    }

    /** A dangling weekly default is not reported as an override problem. */
    @Test
    fun `a dangling weekly default does not report an override problem`() {
        val schedule =
            WeeklySchedule.of(
                Weekday.MONDAY to ScheduledDay.Routine(RoutineId("routine-deleted")),
            )

        assertTrue(!resolve(monday, schedule = schedule).overrideWasDangling)
    }

    // -----------------------------------------------------------------
    // Determinism and purity
    // -----------------------------------------------------------------

    /** The resolver is a pure function, so the same inputs give the same answer. */
    @Test
    fun `resolution is deterministic`() {
        val overrides = mapOf(monday to DateOverride(monday, ScheduledDay.Routine(legs)))

        assertEquals(resolve(monday, overrides), resolve(monday, overrides))
    }

    /** Every weekday resolves to its own weekday, across a whole week. */
    @Test
    fun `each day of the week resolves with its own weekday`() {
        (0L..6L).forEach { offset ->
            val date = monday.plusDays(offset)
            assertEquals(Weekday.of(date), resolve(date).weekday, "Wrong weekday for $date")
        }
    }

    /** An empty schedule resolves every day to rest. */
    @Test
    fun `an empty schedule resolves every day to rest`() {
        (0L..6L).forEach { offset ->
            val resolved = resolve(monday.plusDays(offset), schedule = WeeklySchedule.empty)
            assertTrue(resolved.isRest, "A rest day resolved to a routine")
            assertEquals(ScheduleSource.NO_SCHEDULE, resolved.source)
        }
    }

    /**
     * Contracts 13: "Schedule is preference, not authority over an accepted
     * active watch session."
     *
     * The resolver therefore reports a *preference*. It has no access to session
     * state at all, which is what makes the rule structural rather than a
     * convention somebody has to remember.
     */
    @Test
    fun `resolution is a preference with no session input`() {
        val resolved = resolve(monday)

        assertEquals(push, resolved.routineId)
        assertEquals(
            ScheduleSource.WEEKLY_DEFAULT,
            resolved.source,
            "Resolution must report a preference source, not an authoritative one",
        )
    }
}
