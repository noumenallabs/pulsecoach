package com.example.pulsecoach.coreengine.progression

import com.example.pulsecoach.coremodel.DeloadCalculator
import com.example.pulsecoach.coremodel.IncrementDefaults
import com.example.pulsecoach.coremodel.IncrementUnit
import com.example.pulsecoach.coremodel.ProgressionKind
import com.example.pulsecoach.coremodel.ProgressionPolicy
import com.example.pulsecoach.coremodel.ProgressionProposal
import com.example.pulsecoach.coremodel.ProgressionReasonCode
import com.example.pulsecoach.coremodel.SetMode
import com.example.pulsecoach.coremodel.roundToIncrement

/**
 * Spec 11.3, spec 25, and contracts 7: deterministic strength progression.
 *
 * "Strength progression is a pure function of versioned plan configuration and
 * completed history. It must not mutate prior sessions or depend on counters
 * that can drift from the log." Every decision is therefore recomputed from the
 * history on every call; nothing is cached, and nothing is written back into a
 * record.
 *
 * The engine is intentionally conservative. Anything it cannot judge — a legacy
 * record with no target, an ambiguous policy, a mode mismatch — produces a
 * reason code rather than a load change.
 */
class ProgressionPolicyEngine {
    /** Spec 25.1 / contracts 7.4: three consecutive misses trigger a deload. */
    private val deloadAfterMisses = 3

    // -----------------------------------------------------------------
    // Session evaluation (contracts 7.2)
    // -----------------------------------------------------------------

    /** Contracts 7.2: "History from another mode is ignored." */
    fun sessionsForMode(
        history: List<ExerciseSessionRecord>,
        mode: SetMode,
    ): List<ExerciseSessionRecord> = history.filter { it.mode == mode }

    /**
     * Contracts 7.2: "A reps session is successful only when target reps are
     * positive, at least the prescribed set count exists, and every set is
     * completed at or above target."
     *
     * A record with no usable target is not a miss — it is unjudgeable, and is
     * excluded from the stall count by [consecutiveMisses].
     */
    fun evaluateSession(session: ExerciseSessionRecord): Boolean =
        when (session.mode) {
            SetMode.REPS -> evaluateRepsSession(session)

            SetMode.TIMED -> evaluateTimedSession(session)

            // Contracts 7.1: cardio accepts no progression policy, so it has no
            // notion of success.
            SetMode.CARDIO -> false
        }

    private fun evaluateRepsSession(session: ExerciseSessionRecord): Boolean {
        val target = session.targetReps ?: return false
        if (target <= 0) return false
        // Contracts 7.2: "A checked short set, unchecked set, or too few sets is a miss."
        if (session.completedSetCount < session.prescribedSetCount) return false
        if (session.completedSetCount == 0) return false
        if (session.completedReps.size < session.prescribedSetCount) return false
        return session.completedReps.all { it >= target }
    }

    private fun evaluateTimedSession(session: ExerciseSessionRecord): Boolean {
        val target = session.targetSeconds ?: return false
        if (target <= 0) return false
        if (session.completedSetCount < session.prescribedSetCount) return false
        if (session.completedSetCount == 0) return false
        if (session.completedHoldSeconds.size < session.prescribedSetCount) return false
        return session.completedHoldSeconds.all { it >= target }
    }

    /**
     * Contracts 7.2: "Stall count is consecutive misses walking backward from
     * the newest session; a success resets it."
     *
     * Unjudgeable legacy sessions are skipped rather than counted, because
     * contracts 7 requires that "Legacy targetless history never manufactures a
     * stall."
     */
    fun consecutiveMisses(history: List<ExerciseSessionRecord>): Int {
        val ordered = history.sortedByDescending { it.at }
        var misses = 0
        for (session in ordered) {
            if (!session.hasUsableTarget) continue
            if (evaluateSession(session)) break
            misses += 1
        }
        return misses
    }

    // -----------------------------------------------------------------
    // Decision (contracts 7.3 - 7.8)
    // -----------------------------------------------------------------

    /**
     * Computes the next prescription.
     *
     * @param history every logged session for this exercise, in any order; the
     *   engine sorts by time itself so a caller cannot influence the result.
     */
    fun decide(
        request: ProgressionRequest,
        history: List<ExerciseSessionRecord>,
    ): ProgressionProposal {
        val relevant = sessionsForMode(history, request.mode).sortedBy { it.at }
        val latest = relevant.lastOrNull()
        val misses = consecutiveMisses(relevant)

        // Contracts 7.9: "OFF and FIRST return base targets unchanged."
        if (request.policy == ProgressionPolicy.OFF) {
            return base(
                request = request,
                kind = ProgressionKind.OFF,
                reason = ProgressionReasonCode.PROGRESSION_OFF,
                sourceSessionId = latest?.sessionId,
            )
        }

        // Contracts 7: legacy targetless history cannot be judged.
        if (relevant.isNotEmpty() && relevant.none { it.hasUsableTarget }) {
            return base(
                request = request,
                kind = ProgressionKind.FIRST,
                reason = ProgressionReasonCode.LEGACY_NO_TARGET,
                sourceSessionId = latest?.sessionId,
            )
        }

        if (latest == null) {
            // Contracts 7.4: "First session: no target override; establish baseline."
            return base(
                request = request,
                kind = ProgressionKind.FIRST,
                reason = ProgressionReasonCode.FIRST_SESSION_BASELINE,
                sourceSessionId = null,
            )
        }

        // Contracts 7.7: the unloaded override applies before named policies and
        // is triggered by a zero working weight, not only by a flag.
        val effectiveLoad = latest.targetLoadKg ?: request.targetLoadKg
        val isUnloaded = effectiveLoad == null || effectiveLoad <= 0.0
        if (request.mode == SetMode.REPS && isUnloaded) {
            return unloadedBodyweight(request, relevant, latest, misses)
        }

        // Contracts 7.7: "Once added load is logged, normal load progression
        // applies." A stored UNLOADED_BODYWEIGHT policy therefore defers to the
        // load policy rather than following the bodyweight rules forever.
        val resolvedPolicy =
            if (request.policy == ProgressionPolicy.UNLOADED_BODYWEIGHT) {
                ProgressionPolicy.LINEAR
            } else {
                request.policy
            }
        val requestForPolicy = request.copy(policy = resolvedPolicy)

        return when (resolvedPolicy) {
            ProgressionPolicy.LINEAR -> {
                linear(
                    request = requestForPolicy,
                    relevant = relevant,
                    latest = latest,
                    misses = misses,
                    // Contracts 7.7: record that the unloaded rules were left behind
                    // because load now exists on the exercise.
                    successReason =
                        if (request.policy == ProgressionPolicy.UNLOADED_BODYWEIGHT) {
                            ProgressionReasonCode.ADDED_LOAD_DETECTED
                        } else {
                            ProgressionReasonCode.SUCCESS_ADD_INCREMENT
                        },
                )
            }

            ProgressionPolicy.GREYSKULL -> {
                greyskull(requestForPolicy, relevant, latest)
            }

            ProgressionPolicy.DOUBLE_PROGRESSION -> {
                doubleProgression(requestForPolicy, relevant, latest, misses)
            }

            ProgressionPolicy.UNLOADED_BODYWEIGHT -> {
                unloadedBodyweight(requestForPolicy, relevant, latest, misses)
            }

            ProgressionPolicy.TIMED -> {
                timed(requestForPolicy, relevant, latest, misses)
            }

            ProgressionPolicy.OFF -> {
                base(
                    request = requestForPolicy,
                    kind = ProgressionKind.OFF,
                    reason = ProgressionReasonCode.PROGRESSION_OFF,
                    sourceSessionId = latest.sessionId,
                )
            }
        }
    }

    // -----------------------------------------------------------------
    // 7.4 Linear
    // -----------------------------------------------------------------

    private fun linear(
        request: ProgressionRequest,
        relevant: List<ExerciseSessionRecord>,
        latest: ExerciseSessionRecord,
        misses: Int,
        successReason: ProgressionReasonCode = ProgressionReasonCode.SUCCESS_ADD_INCREMENT,
    ): ProgressionProposal {
        val increment = loadIncrement(request)
        val current = latest.targetLoadKg ?: request.targetLoadKg

        if (misses >= deloadAfterMisses) {
            val reduced = current?.let { DeloadCalculator.deload(it, increment) }
            return proposal(
                request = request,
                kind = ProgressionKind.DELOAD,
                reason = ProgressionReasonCode.MISSES_DELOAD,
                loadKg = reduced,
                sourceSessionId = latest.sessionId,
                previousLoadKg = current,
                arguments =
                    mapOf(
                        "misses" to misses.toString(),
                        "increment" to increment.toString(),
                    ),
            )
        }

        if (evaluateSession(latest)) {
            val next = current?.plus(increment)
            return proposal(
                request = request,
                kind = ProgressionKind.UP,
                reason = successReason,
                loadKg = next,
                sourceSessionId = latest.sessionId,
                previousLoadKg = current,
                arguments = mapOf("increment" to increment.toString()),
            )
        }

        // Contracts 7.4: "Miss: hold current working weight."
        return proposal(
            request = request,
            kind = ProgressionKind.HOLD,
            reason = ProgressionReasonCode.MISS_HOLD,
            loadKg = current,
            sourceSessionId = latest.sessionId,
            previousLoadKg = current,
        )
    }

    // -----------------------------------------------------------------
    // 7.5 Greyskull
    // -----------------------------------------------------------------

    private fun greyskull(
        request: ProgressionRequest,
        relevant: List<ExerciseSessionRecord>,
        latest: ExerciseSessionRecord,
    ): ProgressionProposal {
        val increment = loadIncrement(request)
        val current = latest.targetLoadKg ?: request.targetLoadKg

        if (evaluateSession(latest)) {
            val target = latest.targetReps
            val finalSet = latest.finalSetReps
            // Contracts 7.5: "If final set reps are at least twice the target, add two increments."
            val double = target != null && finalSet != null && target > 0 && finalSet >= target * 2
            val added = if (double) increment * 2 else increment
            return proposal(
                request = request,
                kind = ProgressionKind.UP,
                reason =
                    if (double) {
                        ProgressionReasonCode.SUCCESS_DOUBLE_INCREMENT
                    } else {
                        ProgressionReasonCode.SUCCESS_ADD_INCREMENT
                    },
                loadKg = current?.plus(added),
                sourceSessionId = latest.sessionId,
                previousLoadKg = current,
                arguments = mapOf("increment" to added.toString()),
            )
        }

        // Contracts 7.5: "First miss: 10% deload using the snap rule." Repeated
        // failures deload from the newly reduced load, which is simply the load
        // on the latest session.
        val reduced = current?.let { DeloadCalculator.deload(it, increment) }
        return proposal(
            request = request,
            kind = ProgressionKind.DELOAD,
            reason = ProgressionReasonCode.MISSES_DELOAD,
            loadKg = reduced,
            sourceSessionId = latest.sessionId,
            previousLoadKg = current,
        )
    }

    // -----------------------------------------------------------------
    // 7.6 Double progression
    // -----------------------------------------------------------------

    private fun doubleProgression(
        request: ProgressionRequest,
        relevant: List<ExerciseSessionRecord>,
        latest: ExerciseSessionRecord,
        misses: Int,
    ): ProgressionProposal {
        val increment = loadIncrement(request)
        val top =
            latest.targetReps ?: request.targetReps ?: return base(
                request = request,
                kind = ProgressionKind.HOLD,
                reason = ProgressionReasonCode.INSUFFICIENT_HISTORY,
                sourceSessionId = latest.sessionId,
            )
        val bottom = DoubleProgression.bottom(top, request.minimumReps)
        val current = latest.targetLoadKg ?: request.targetLoadKg

        if (misses >= deloadAfterMisses) {
            val reduced = current?.let { DeloadCalculator.deload(it, increment) }
            return proposal(
                request = request,
                kind = ProgressionKind.DELOAD,
                reason = ProgressionReasonCode.MISSES_DELOAD,
                loadKg = reduced,
                reps = bottom,
                sourceSessionId = latest.sessionId,
                previousLoadKg = current,
            )
        }

        if (evaluateSession(latest)) {
            // Contracts 7.6: "Success at top: add load and reset reps to bottom."
            return proposal(
                request = request,
                kind = ProgressionKind.UP,
                reason = ProgressionReasonCode.SUCCESS_AT_TOP_RESET_REPS,
                loadKg = current?.plus(increment),
                reps = bottom,
                sourceSessionId = latest.sessionId,
                previousLoadKg = current,
            )
        }

        // Contracts 7.6: "Miss before stall threshold: hold load and target
        // min(top, max(bottom, lowestCompletedReps + perSideStep))."
        val lowest = latest.lowestCompletedReps
        val step = if (request.isPerSide) 2 else 1
        val nextReps =
            if (lowest == null) {
                bottom
            } else {
                minOf(top, maxOf(bottom, lowest + step))
            }
        return proposal(
            request = request,
            kind = ProgressionKind.HOLD,
            reason = ProgressionReasonCode.MISS_HOLD_REDUCE_REPS,
            loadKg = current,
            reps = nextReps,
            sourceSessionId = latest.sessionId,
            previousLoadKg = current,
        )
    }

    // -----------------------------------------------------------------
    // 7.7 Unloaded bodyweight
    // -----------------------------------------------------------------

    private fun unloadedBodyweight(
        request: ProgressionRequest,
        relevant: List<ExerciseSessionRecord>,
        latest: ExerciseSessionRecord,
        misses: Int,
    ): ProgressionProposal {
        val currentReps = latest.targetReps ?: request.targetReps
        val currentSets = latest.prescribedSetCount

        // Contracts 7.7: "Miss: hold zero load and same reps."
        if (!evaluateSession(latest)) {
            return proposal(
                request = request,
                kind = ProgressionKind.HOLD,
                reason = ProgressionReasonCode.MISS_HOLD,
                loadKg = 0.0,
                reps = currentReps,
                sourceSessionId = latest.sessionId,
            )
        }

        val maximum = request.maximumBodyweightReps
        val atMaximum = maximum != null && currentReps != null && currentReps >= maximum

        if (atMaximum) {
            // Contracts 7.7: at the six-set cap, hold and recommend added load.
            if (currentSets >= MAX_BODYWEIGHT_SETS) {
                return proposal(
                    request = request,
                    kind = ProgressionKind.HOLD,
                    reason = ProgressionReasonCode.AT_SET_CAP_HOLD,
                    loadKg = 0.0,
                    reps = currentReps,
                    setCount = currentSets,
                    sourceSessionId = latest.sessionId,
                )
            }
            // Contracts 7.7: "add one set and reset reps to the prescription bottom."
            val bottom = DoubleProgression.bottom(currentReps, request.minimumReps)
            return proposal(
                request = request,
                kind = ProgressionKind.UP,
                reason = ProgressionReasonCode.SUCCESS_AT_MAX_REPS_ADD_SET,
                loadKg = 0.0,
                reps = bottom,
                setCount = currentSets + 1,
                sourceSessionId = latest.sessionId,
            )
        }

        // Contracts 7.7: "add one rep, or two total reps when per-side."
        val step = if (request.isPerSide) 2 else 1
        val next = currentReps?.plus(step)
        return proposal(
            request = request,
            kind = ProgressionKind.UP,
            reason = ProgressionReasonCode.SUCCESS_ADD_INCREMENT,
            loadKg = 0.0,
            reps = next,
            sourceSessionId = latest.sessionId,
        )
    }

    // -----------------------------------------------------------------
    // 7.8 Timed
    // -----------------------------------------------------------------

    private fun timed(
        request: ProgressionRequest,
        relevant: List<ExerciseSessionRecord>,
        latest: ExerciseSessionRecord,
        misses: Int,
    ): ProgressionProposal {
        val current = latest.targetSeconds ?: request.targetSeconds
        val increment = IncrementDefaults.TIMED_SECONDS

        if (misses >= deloadAfterMisses) {
            val reduced = current?.let { DeloadCalculator.deloadSeconds(it, increment) }
            return proposal(
                request = request,
                kind = ProgressionKind.DELOAD,
                reason = ProgressionReasonCode.MISSES_DELOAD,
                seconds = reduced,
                sourceSessionId = latest.sessionId,
                previousSeconds = current,
            )
        }

        if (evaluateSession(latest)) {
            return proposal(
                request = request,
                kind = ProgressionKind.UP,
                reason = ProgressionReasonCode.SUCCESS_ADD_INCREMENT,
                seconds = current?.plus(increment),
                sourceSessionId = latest.sessionId,
                previousSeconds = current,
            )
        }

        // Contracts 7.8: "Miss: hold target."
        return proposal(
            request = request,
            kind = ProgressionKind.HOLD,
            reason = ProgressionReasonCode.MISS_HOLD,
            seconds = current,
            sourceSessionId = latest.sessionId,
            previousSeconds = current,
        )
    }

    // -----------------------------------------------------------------
    // 7.3 Increment
    // -----------------------------------------------------------------

    /**
     * Contracts 7.3: the exercise override wins, then the body-part group, then
     * the standard increment. Spec 25.2: "Default increments are
     * equipment/profile configuration, never inferred from display units" — the
     * unit comes from the request, not from the load's magnitude.
     */
    fun loadIncrement(request: ProgressionRequest): Double =
        when (request.incrementUnit) {
            IncrementUnit.KILOGRAMS -> {
                IncrementDefaults.loadIncrementKg(
                    bodyPart = request.bodyPart,
                    exerciseIncrementOverrideKg = request.exerciseIncrementOverrideKg,
                )
            }

            IncrementUnit.POUNDS -> {
                IncrementDefaults.loadIncrementPounds(request.bodyPart)
            }
        }

    // -----------------------------------------------------------------
    // 7.9 Application
    // -----------------------------------------------------------------

    /**
     * Contracts 7.9: "Apply only fields the decision controls" and "Progression
     * never shrinks an already created session."
     *
     * The result is a new list; the input is never modified, because contracts 7
     * forbids rewriting completed history.
     */
    fun apply(
        existing: List<TargetSnapshot>,
        proposal: TargetSnapshot,
        controlledFields: ProgressionFields,
    ): List<TargetSnapshot> {
        if (existing.isEmpty()) return existing
        val current = existing.first()
        val merged =
            TargetSnapshot(
                loadKg =
                    if (controlledFields.load) {
                        nonShrinking(current.loadKg, proposal.loadKg)
                    } else {
                        current.loadKg
                    },
                reps =
                    if (controlledFields.reps) {
                        nonShrinking(current.reps, proposal.reps)
                    } else {
                        current.reps
                    },
                seconds =
                    if (controlledFields.seconds) {
                        nonShrinking(current.seconds, proposal.seconds)
                    } else {
                        current.seconds
                    },
                setCount =
                    if (controlledFields.setCount) {
                        maxOf(current.setCount, proposal.setCount)
                    } else {
                        current.setCount
                    },
            )
        return listOf(merged) + existing.drop(1)
    }

    private fun nonShrinking(
        current: Double?,
        proposed: Double?,
    ): Double? {
        if (proposed == null) return current
        if (current == null) return proposed
        return maxOf(current, proposed)
    }

    private fun nonShrinking(
        current: Int?,
        proposed: Int?,
    ): Int? {
        if (proposed == null) return current
        if (current == null) return proposed
        return maxOf(current, proposed)
    }

    // -----------------------------------------------------------------
    // Proposal construction
    // -----------------------------------------------------------------

    private fun base(
        request: ProgressionRequest,
        kind: ProgressionKind,
        reason: ProgressionReasonCode,
        sourceSessionId: String?,
    ): ProgressionProposal =
        ProgressionProposal(
            policy = request.policy,
            kind = kind,
            // Spec 25 / contracts 7.9: no override, so the caller keeps its targets.
            targetLoadKg = null,
            targetReps = null,
            targetSeconds = null,
            targetSetCount = null,
            reasonCode = reason,
            sourceSessionId = sourceSessionId,
        )

    private fun proposal(
        request: ProgressionRequest,
        kind: ProgressionKind,
        reason: ProgressionReasonCode,
        loadKg: Double? = null,
        reps: Int? = null,
        seconds: Int? = null,
        setCount: Int? = null,
        sourceSessionId: String? = null,
        previousLoadKg: Double? = null,
        previousSeconds: Int? = null,
        arguments: Map<String, String> = emptyMap(),
    ): ProgressionProposal =
        ProgressionProposal(
            policy = request.policy,
            kind = kind,
            targetLoadKg = loadKg,
            targetReps = reps,
            targetSeconds = seconds,
            targetSetCount = setCount,
            reasonCode = reason,
            reasonArguments = arguments,
            sourceSessionId = sourceSessionId,
            previousTargetLoadKg = previousLoadKg,
            previousTargetSeconds = previousSeconds,
        )

    companion object {
        /** Contracts 7.7: "Maximum six sets." */
        const val MAX_BODYWEIGHT_SETS: Int = 6
    }
}

/**
 * Contracts 7.6: the double-progression repetition range.
 */
object DoubleProgression {
    /**
     * Contracts 7.6: "Bottom defaults to `max(1, top - 2)` unless `minimumReps`
     * is supplied, capped at top."
     */
    fun bottom(
        top: Int,
        minimumReps: Int?,
    ): Int {
        val configured = minimumReps
        val candidate = if (configured != null) maxOf(1, configured) else maxOf(1, top - 2)
        return minOf(candidate, top)
    }
}
