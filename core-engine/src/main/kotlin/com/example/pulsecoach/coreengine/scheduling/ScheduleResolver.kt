package com.example.pulsecoach.coreengine.scheduling

import com.example.pulsecoach.coremodel.DateOverride
import com.example.pulsecoach.coremodel.RoutineId
import com.example.pulsecoach.coremodel.ScheduledDay
import com.example.pulsecoach.coremodel.Weekday
import com.example.pulsecoach.coremodel.WeeklySchedule
import java.time.LocalDate

/*
 * Contracts 13: the effective routine for a date.
 *
 * The contract's resolution rules:
 *
 * - "Date override wins; invalid/missing routine references fall back to weekly
 *   default only when no explicit rest override exists."
 * - "A date override may select a different routine, explicit rest, or return
 *   to weekly default."
 *
 * Destination per the contract: `core-engine` owns the daily-plan resolver.
 * A plain block comment rather than KDoc: this describes the file, and KDoc attaches
 * to a declaration. As KDoc it would be a dangling comment that reads as
 * documentation of the declaration below it.
 */

/** Contracts 13: why a date resolved the way it did. */
enum class ScheduleSource {
    /** A date override named a routine that exists. */
    DATE_OVERRIDE,

    /** The weekly schedule decided. */
    WEEKLY_DEFAULT,

    /** A date override explicitly selected rest. */
    EXPLICIT_REST,

    /** Nothing is scheduled, or the only reference was dangling. */
    NO_SCHEDULE,
}

/**
 * Contracts 13: the resolved day.
 *
 * [routineId] is null exactly when the day is rest, so [isRest] and the routine
 * can never contradict each other.
 *
 * [overrideWasDangling] reports that a date override referenced a routine that
 * no longer exists. The fallback still happens, but the caller can tell the user
 * their override is stale instead of silently showing a different workout.
 */
data class ResolvedDay(
    val date: LocalDate,
    val weekday: Weekday,
    val routineId: RoutineId?,
    val source: ScheduleSource,
    val overrideWasDangling: Boolean = false,
) {
    val isRest: Boolean get() = routineId == null
}

object ScheduleResolver {
    /**
     * Resolves the routine preferred for [date].
     *
     * This is deliberately a pure function of the schedule, the overrides, and
     * the set of routines that still exist. It takes no session state, which is
     * what makes the contract's "schedule is preference, not authority over an
     * accepted active watch session" a structural property rather than a rule
     * somebody has to remember: the resolver has no way to consult a session.
     *
     * @param knownRoutineIds the routines that currently exist. A reference
     *   outside this set is dangling — contract 13 treats a missing reference as
     *   invalid, and spec 10.3 forbids a deleted definition being resurrected by
     *   a replayed plan, so a dangling reference resolves to nothing rather than
     *   being taken on trust.
     */
    fun resolve(
        date: LocalDate,
        schedule: WeeklySchedule,
        overrides: Map<LocalDate, DateOverride> = emptyMap(),
        knownRoutineIds: Set<RoutineId> = emptySet(),
    ): ResolvedDay {
        val weekday = Weekday.of(date)

        when (val override = overrides[date]?.day) {
            // Contracts 13: an explicit rest is honoured absolutely. It is the
            // one override that never falls back.
            is ScheduledDay.Rest -> {
                return ResolvedDay(
                    date = date,
                    weekday = weekday,
                    routineId = null,
                    source = ScheduleSource.EXPLICIT_REST,
                )
            }

            is ScheduledDay.Routine -> {
                if (override.routineId in knownRoutineIds) {
                    return ResolvedDay(
                        date = date,
                        weekday = weekday,
                        routineId = override.routineId,
                        source = ScheduleSource.DATE_OVERRIDE,
                    )
                }
                // Contracts 13: a dangling reference falls back to the weekly
                // default — but the caller is told the override is stale.
                return weeklyDefault(date, weekday, schedule, knownRoutineIds)
                    .copy(overrideWasDangling = true)
            }

            null -> {
                Unit
            }
        }

        return weeklyDefault(date, weekday, schedule, knownRoutineIds)
    }

    /** Resolves many dates at once, which is what a calendar view needs. */
    fun resolveRange(
        from: LocalDate,
        untilExclusive: LocalDate,
        schedule: WeeklySchedule,
        overrides: Map<LocalDate, DateOverride> = emptyMap(),
        knownRoutineIds: Set<RoutineId> = emptySet(),
    ): List<ResolvedDay> {
        require(!untilExclusive.isBefore(from)) {
            "The range end must not precede its start, was $from..$untilExclusive"
        }
        return generateSequence(from) { it.plusDays(1) }
            .takeWhile { it.isBefore(untilExclusive) }
            .map { resolve(it, schedule, overrides, knownRoutineIds) }
            .toList()
    }

    /**
     * The weekly default, which also has to survive a dangling reference of its
     * own: a weekday assigned to a routine that has since been deleted resolves
     * to nothing rather than to a routine that no longer exists.
     */
    private fun weeklyDefault(
        date: LocalDate,
        weekday: Weekday,
        schedule: WeeklySchedule,
        knownRoutineIds: Set<RoutineId>,
    ): ResolvedDay {
        val scheduled = schedule.on(weekday)

        return if (scheduled is ScheduledDay.Routine && scheduled.routineId in knownRoutineIds) {
            ResolvedDay(
                date = date,
                weekday = weekday,
                routineId = scheduled.routineId,
                source = ScheduleSource.WEEKLY_DEFAULT,
            )
        } else {
            ResolvedDay(
                date = date,
                weekday = weekday,
                routineId = null,
                source = ScheduleSource.NO_SCHEDULE,
            )
        }
    }
}
