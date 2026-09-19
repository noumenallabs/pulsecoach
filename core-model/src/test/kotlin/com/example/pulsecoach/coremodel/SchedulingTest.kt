package com.example.pulsecoach.coremodel

import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Contracts 13: scheduling and templates.
 *
 * The contract fixes the weekday representation and the schedule shape:
 *
 * - "Calendar is Monday-first, while stored weekday values must use an explicit
 *   enum rather than platform integer conventions."
 * - "Weekly schedule maps weekday to routine or rest."
 * - "A date override may select a different routine, explicit rest, or return
 *   to weekly default."
 *
 * Destination per the contract: `core-model` owns `Weekday`, `WeeklySchedule`,
 * and `DateOverride`.
 */
class SchedulingTest {
    // -----------------------------------------------------------------
    // Weekday (contracts 13)
    // -----------------------------------------------------------------

    /**
     * Contracts 13: an explicit enum, not platform integers. The point of the
     * enum is that a stored value carries its meaning with it.
     */
    @Test
    fun `weekday is an explicit enum covering all seven days`() {
        assertEquals(7, Weekday.entries.size)
        assertEquals(
            listOf(
                Weekday.MONDAY,
                Weekday.TUESDAY,
                Weekday.WEDNESDAY,
                Weekday.THURSDAY,
                Weekday.FRIDAY,
                Weekday.SATURDAY,
                Weekday.SUNDAY,
            ),
            Weekday.entries.toList(),
        )
    }

    /** Contracts 13: "Calendar is Monday-first." */
    @Test
    fun `weekday order is monday first`() {
        assertEquals(Weekday.MONDAY, Weekday.MONDAY_FIRST.first())
        assertEquals(Weekday.SUNDAY, Weekday.MONDAY_FIRST.last())
        assertEquals(0, Weekday.MONDAY.mondayFirstIndex)
        assertEquals(6, Weekday.SUNDAY.mondayFirstIndex)

        // The display order and the stored index must agree, so a schedule
        // rendered from either cannot disagree with one stored from the other.
        Weekday.MONDAY_FIRST.forEachIndexed { index, day ->
            assertEquals(index, day.mondayFirstIndex, "$day is out of order")
        }
        assertEquals(
            Weekday.MONDAY_FIRST,
            Weekday.MONDAY_FIRST.sortedBy { it.mondayFirstIndex },
        )
    }

    /**
     * Contracts 13: "Monday-first locale-independent display."
     *
     * `java.time` and the JVM's `Locale` both carry their own first-day-of-week
     * convention — the US locale starts on Sunday. The domain order must not
     * move with either.
     */
    @Test
    fun `weekday order does not depend on the default locale`() {
        val original = Locale.getDefault()
        try {
            listOf(Locale.US, Locale.UK, Locale.JAPAN, Locale.forLanguageTag("ar-SA")).forEach { locale ->
                Locale.setDefault(locale)
                assertEquals(
                    Weekday.MONDAY,
                    Weekday.MONDAY_FIRST.first(),
                    "Monday-first order broke under $locale",
                )
                assertEquals(
                    Weekday.FRIDAY,
                    Weekday.MONDAY_FIRST[4],
                    "Monday-first order broke under $locale",
                )
            }
        } finally {
            Locale.setDefault(original)
        }
    }

    /** The weekend is a property of the domain, not of a locale. */
    @Test
    fun `the weekend is saturday and sunday`() {
        assertEquals(setOf(Weekday.SATURDAY, Weekday.SUNDAY), Weekday.WEEKEND)
        assertEquals(
            listOf(Weekday.MONDAY, Weekday.TUESDAY, Weekday.WEDNESDAY, Weekday.THURSDAY, Weekday.FRIDAY),
            Weekday.WEEKDAYS,
        )
    }

    /**
     * The one place a platform convention is allowed is the boundary with
     * `java.time`, and the conversion must be explicit rather than arithmetic
     * on `DayOfWeek.value` scattered through the codebase.
     */
    @Test
    fun `weekday converts explicitly to and from java time`() {
        DayOfWeek.entries.forEach { javaDay ->
            val weekday = Weekday.from(javaDay)
            assertEquals(javaDay, weekday.toJavaDayOfWeek())
            assertEquals(weekday, Weekday.from(weekday.toJavaDayOfWeek()))
        }
        // java.time's MONDAY.value is 1; the domain's mondayFirstIndex is 0.
        assertEquals(1, DayOfWeek.MONDAY.value)
        assertEquals(0, Weekday.MONDAY.mondayFirstIndex)
    }

    /** A date maps to the right weekday, including across a month boundary. */
    @Test
    fun `a date resolves to the expected weekday`() {
        assertEquals(Weekday.MONDAY, Weekday.of(LocalDate.of(2026, 6, 1)))
        assertEquals(Weekday.WEDNESDAY, Weekday.of(LocalDate.of(2026, 6, 3)))
        assertEquals(Weekday.FRIDAY, Weekday.of(LocalDate.of(2026, 6, 5)))
        assertEquals(Weekday.SUNDAY, Weekday.of(LocalDate.of(2026, 6, 7)))
        // 2026-07-01 is a Wednesday, so this crosses the month boundary.
        assertEquals(Weekday.WEDNESDAY, Weekday.of(LocalDate.of(2026, 7, 1)))
    }

    // -----------------------------------------------------------------
    // WeeklySchedule (contracts 13)
    // -----------------------------------------------------------------

    /** Contracts 13: "Weekly schedule maps weekday to routine or rest." */
    @Test
    fun `a weekly schedule maps weekdays to routines or rest`() {
        val push = RoutineId("routine-push")
        val pull = RoutineId("routine-pull")

        val schedule =
            WeeklySchedule.of(
                Weekday.MONDAY to ScheduledDay.Routine(push),
                Weekday.WEDNESDAY to ScheduledDay.Routine(pull),
                Weekday.FRIDAY to ScheduledDay.Rest,
            )

        assertEquals(ScheduledDay.Routine(push), schedule.on(Weekday.MONDAY))
        assertEquals(ScheduledDay.Routine(pull), schedule.on(Weekday.WEDNESDAY))
        assertEquals(ScheduledDay.Rest, schedule.on(Weekday.FRIDAY))
    }

    /** A weekday with no entry is a rest day, not an error. */
    @Test
    fun `an unassigned weekday is rest`() {
        val schedule = WeeklySchedule.of(Weekday.MONDAY to ScheduledDay.Routine(RoutineId("r")))

        assertEquals(ScheduledDay.Rest, schedule.on(Weekday.TUESDAY))
        assertEquals(ScheduledDay.Rest, schedule.on(Weekday.SUNDAY))
        assertEquals(
            Weekday.entries.toSet() - setOf(Weekday.MONDAY),
            schedule.restDays,
        )
    }

    @Test
    fun `assigned and rest days partition the week`() {
        val schedule =
            WeeklySchedule.of(
                Weekday.MONDAY to ScheduledDay.Routine(RoutineId("a")),
                Weekday.WEDNESDAY to ScheduledDay.Routine(RoutineId("b")),
                Weekday.FRIDAY to ScheduledDay.Routine(RoutineId("c")),
            )

        assertEquals(setOf(Weekday.MONDAY, Weekday.WEDNESDAY, Weekday.FRIDAY), schedule.assignedDays)
        assertEquals(Weekday.entries.toSet(), schedule.assignedDays + schedule.restDays)
        assertTrue(schedule.assignedDays.intersect(schedule.restDays).isEmpty())
    }

    /** The empty schedule is a valid, all-rest week rather than a null. */
    @Test
    fun `the empty schedule is all rest`() {
        assertEquals(Weekday.entries.toSet(), WeeklySchedule.empty.restDays)
        assertTrue(WeeklySchedule.empty.assignedDays.isEmpty())
    }

    /** A schedule is immutable: the caller's map cannot mutate it. */
    @Test
    fun `a weekly schedule copies the callers map`() {
        val source =
            mutableMapOf<Weekday, ScheduledDay>(
                Weekday.MONDAY to ScheduledDay.Routine(RoutineId("a")),
            )
        val schedule = WeeklySchedule(source)

        source[Weekday.TUESDAY] = ScheduledDay.Routine(RoutineId("injected"))

        assertEquals(ScheduledDay.Rest, schedule.on(Weekday.TUESDAY))
    }

    /** Contracts 13: `ScheduledDay` is exactly routine-or-rest. */
    @Test
    fun `scheduled day is a routine or an explicit rest`() {
        val routine: ScheduledDay = ScheduledDay.Routine(RoutineId("a"))
        val rest: ScheduledDay = ScheduledDay.Rest

        assertTrue(routine is ScheduledDay.Routine)
        assertEquals(RoutineId("a"), (routine as ScheduledDay.Routine).routineId)
        assertEquals(ScheduledDay.Rest, rest)
    }

    // -----------------------------------------------------------------
    // DateOverride (contracts 13)
    // -----------------------------------------------------------------

    /** Contracts 13: a date override carries the date it applies to. */
    @Test
    fun `a date override pairs a date with a scheduled day`() {
        val date = LocalDate.of(2026, 6, 6)
        val override = DateOverride(date, ScheduledDay.Routine(RoutineId("routine-pull")))

        assertEquals(date, override.date)
        assertEquals(Weekday.SATURDAY, override.weekday)
        assertEquals(ScheduledDay.Routine(RoutineId("routine-pull")), override.day)
    }

    /** Contracts 13: "explicit rest" is a first-class override. */
    @Test
    fun `an explicit rest override is representable`() {
        val override = DateOverride(LocalDate.of(2026, 6, 3), ScheduledDay.Rest)

        assertEquals(ScheduledDay.Rest, override.day)
        assertEquals(Weekday.WEDNESDAY, override.weekday)
    }

    /** `weekday` is derived from the date, so the two can never disagree. */
    @Test
    fun `the weekday is derived from the date and cannot disagree with it`() {
        val override = DateOverride(LocalDate.of(2026, 6, 1), ScheduledDay.Rest)

        assertEquals(Weekday.MONDAY, override.weekday)
        assertEquals(override.weekday, Weekday.of(override.date))
    }

    /** An override with a blank routine reference is rejected at construction. */
    @Test
    fun `a routine override requires a non blank reference`() {
        assertFailsWith<IllegalArgumentException> { RoutineId(" ") }
        assertFailsWith<IllegalArgumentException> { RoutineId("") }
    }
}
