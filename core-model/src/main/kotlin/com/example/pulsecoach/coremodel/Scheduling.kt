package com.example.pulsecoach.coremodel

import java.time.DayOfWeek
import java.time.LocalDate

/*
 * Contracts 13: scheduling and templates.
 *
 * The contract fixes the weekday representation and the schedule shape:
 *
 * - "Weekly schedule maps weekday to routine or rest."
 * - "A date override may select a different routine, explicit rest, or return
 *   to weekly default."
 * - "Calendar is Monday-first, while stored weekday values must use an explicit
 *   enum rather than platform integer conventions."
 *
 * The destination is `core-model`, so the schedule is part of the persisted
 * domain rather than a UI concern. The resolver that turns a schedule plus its
 * overrides into the routine for a given date lives in `core-engine`.
 * A plain block comment rather than KDoc: this describes the file, and KDoc attaches
 * to a declaration. As KDoc it would be a dangling comment that reads as
 * documentation of the declaration below it.
 */

/**
 * Contracts 13: an explicit weekday enum.
 *
 * The contract is specific about why this is an enum and not an integer:
 * "stored weekday values must use an explicit enum rather than platform integer
 * conventions." A raw `Int` weekday carries no meaning with it, and the two
 * platforms disagree about the convention — `java.time` numbers Monday 1..Sunday
 * 7, `Calendar` numbers Sunday 1..Saturday 7, and the JVM's default locale
 * decides which day a calendar week *starts* on.
 *
 * The declaration order is therefore Monday-first and [mondayFirstIndex] is the
 * ordinal, so the stored value and the display order cannot drift apart. The
 * conversion to `java.time` exists only at the boundary and is explicit.
 */
enum class Weekday {
    MONDAY,
    TUESDAY,
    WEDNESDAY,
    THURSDAY,
    FRIDAY,
    SATURDAY,
    SUNDAY,
    ;

    /** Contracts 13: "Calendar is Monday-first." Monday is 0. */
    val mondayFirstIndex: Int get() = ordinal

    /** The explicit boundary conversion to the platform type. */
    fun toJavaDayOfWeek(): DayOfWeek = DayOfWeek.of(ordinal + 1)

    companion object {
        /** The working week, in display order. */
        val WEEKDAYS: List<Weekday> = listOf(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY)

        /** Contracts 13: the weekend is a domain fact, not a locale setting. */
        val WEEKEND: Set<Weekday> = setOf(SATURDAY, SUNDAY)

        /**
         * Display order. Deliberately a stored list rather than a computed one:
         * the point of the contract clause is that no locale can reorder it.
         */
        val MONDAY_FIRST: List<Weekday> = entries.toList()

        /** The explicit boundary conversion from the platform type. */
        fun from(javaDayOfWeek: DayOfWeek): Weekday = entries[javaDayOfWeek.value - 1]

        fun of(date: LocalDate): Weekday = from(date.dayOfWeek)
    }
}

/**
 * Contracts 13: a weekday is either assigned to a routine or explicitly rest.
 *
 * Rest is a value rather than the absence of one, because the contract
 * distinguishes "explicit rest" from "nothing scheduled" when resolving
 * overrides.
 */
sealed interface ScheduledDay {
    data class Routine(
        val routineId: RoutineId,
    ) : ScheduledDay

    data object Rest : ScheduledDay
}

/**
 * Contracts 13: "Weekly schedule maps weekday to routine or rest."
 *
 * A regular class rather than a `data class` for one reason: the contract's
 * snapshot rules (and spec 6.2) require a caller holding the original collection
 * not to be able to mutate the schedule afterwards, and a `data class` primary
 * constructor stores its parameter as given. A secondary constructor cannot fix
 * that either, because the primary constructor is the one that defines `copy()`.
 * So the map is copied on construction and value semantics are written out.
 */
class WeeklySchedule(
    entries: Map<Weekday, ScheduledDay>,
) {
    /** A defensive copy: mutating the caller's map cannot reach this schedule. */
    val entries: Map<Weekday, ScheduledDay> = entries.toMap()

    /** Contracts 13: an unassigned weekday is rest, not an error. */
    fun on(day: Weekday): ScheduledDay = entries[day] ?: ScheduledDay.Rest

    /** Weekdays explicitly assigned to a routine. */
    val assignedDays: Set<Weekday> =
        Weekday.entries.filterTo(linkedSetOf()) { on(it) is ScheduledDay.Routine }

    /** Weekdays that are rest, whether explicit or unassigned. */
    val restDays: Set<Weekday> =
        Weekday.entries.filterTo(linkedSetOf()) { on(it) is ScheduledDay.Rest }

    /** A new schedule with one weekday replaced. This schedule is unchanged. */
    fun with(
        day: Weekday,
        scheduled: ScheduledDay,
    ): WeeklySchedule = WeeklySchedule(entries + (day to scheduled))

    /** A new schedule with one weekday returned to rest. */
    fun cleared(day: Weekday): WeeklySchedule = WeeklySchedule(entries - day)

    override fun equals(other: Any?): Boolean = this === other || (other is WeeklySchedule && other.entries == entries)

    override fun hashCode(): Int = entries.hashCode()

    override fun toString(): String = "WeeklySchedule($entries)"

    companion object {
        /** A week with nothing scheduled. */
        val empty: WeeklySchedule = WeeklySchedule(emptyMap())

        fun of(vararg entries: Pair<Weekday, ScheduledDay>): WeeklySchedule = WeeklySchedule(entries.toMap())

        /** Convenience for the common case of assigning routines only. */
        fun from(assignments: Map<Weekday, RoutineId>): WeeklySchedule =
            WeeklySchedule(assignments.mapValues { ScheduledDay.Routine(it.value) })
    }
}

/**
 * Contracts 13: "A date override may select a different routine, explicit rest,
 * or return to weekly default."
 *
 * The third option is expressed by the *absence* of an override for that date,
 * which is why clearing one is a removal rather than a third variant.
 */
data class DateOverride(
    val date: LocalDate,
    val day: ScheduledDay,
) {
    /** Derived from [date], so the two can never disagree. */
    val weekday: Weekday get() = Weekday.of(date)
}
