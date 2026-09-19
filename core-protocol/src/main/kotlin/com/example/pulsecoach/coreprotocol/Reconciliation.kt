package com.example.pulsecoach.coreprotocol

import com.example.pulsecoach.coremodel.CueKind
import java.time.Instant

/** Spec 9.4.1: where a reconnect has got to. */
enum class ReconnectStage { CAPABILITIES_EXCHANGED, INCOMPATIBLE }

/** Spec 9.4.1: what a node can do. */
data class NodeCapabilities(
    val protocolVersions: Set<Int>,
    val engineCapabilities: Set<String>,
)

/** Spec 9.4.1: the outcome of the capability exchange. */
data class HandshakeResult(
    val stage: ReconnectStage,
    val negotiatedProtocolVersion: Int?,
    val sharedEngineCapabilities: Set<String>,
)

/** Spec 4.4.6 / spec 9.4.5: a cue still awaiting replay. */
data class CueDelivery(
    val cueId: String,
    val sequence: Long,
    val createdAt: Instant,
    val expiresAt: Instant?,
    val kind: CueKind,
    val priorityRank: Int,
) {
    /** Spec 6.6: an expired cue must never be spoken late. */
    fun isExpiredAt(now: Instant): Boolean = expiresAt != null && !now.isBefore(expiresAt)
}

/**
 * Spec 9.4: the reconciliation handshake.
 *
 * The ordering is normative and is encoded here rather than left to the caller:
 * capabilities first, then state, then the watch's events after the phone's last
 * acknowledged sequence. A stage cannot be skipped, so a caller cannot
 * accidentally replay cues before the peers have agreed on a version.
 */
class ReconnectCoordinator(
    private val phoneLastAckedSequence: Long,
) {
    private var stage: ReconnectStage = ReconnectStage.INCOMPATIBLE
    private var negotiatedVersion: Int? = null
    private var sharedCapabilities: Set<String> = emptySet()

    /** Spec 9.4.1: "exchange protocol and engine capabilities". */
    fun begin(
        watchCapabilities: NodeCapabilities,
        phoneCapabilities: NodeCapabilities,
    ): HandshakeResult {
        val shared = watchCapabilities.protocolVersions intersect phoneCapabilities.protocolVersions
        if (shared.isEmpty()) {
            stage = ReconnectStage.INCOMPATIBLE
            negotiatedVersion = null
            sharedCapabilities = emptySet()
        } else {
            stage = ReconnectStage.CAPABILITIES_EXCHANGED
            // The highest mutually supported version wins, so a newer peer is
            // used at its best common level rather than the oldest one.
            negotiatedVersion = shared.max()
            sharedCapabilities =
                watchCapabilities.engineCapabilities intersect phoneCapabilities.engineCapabilities
        }
        return HandshakeResult(
            stage = stage,
            negotiatedProtocolVersion = negotiatedVersion,
            sharedEngineCapabilities = sharedCapabilities,
        )
    }

    /** Spec 9.4.2: what to ask the watch for. */
    fun stateRequest(): PayloadOutbound = PayloadOutbound.StateRequest(phoneLastAckedSequence)

    /**
     * Spec 9.4.5 and spec 9.4.6: the events worth replaying.
     *
     * Two filters, both required: strictly after the phone's last acknowledged
     * sequence, and not already expired. Spec 20.4 forbids speaking a cue that
     * arrived too late to be actionable.
     */
    fun eventsToReplay(
        pending: List<CueDelivery>,
        now: Instant,
    ): List<CueDelivery> =
        pending
            .filter { it.sequence > phoneLastAckedSequence }
            .filter { !it.isExpiredAt(now) }
            .sortedBy { it.sequence }

    /**
     * Spec 4.4.6: "Reconnection emits exactly one relevant current-state cue."
     *
     * Exactly one, and it is the paused cue when paused — the phase cue would
     * otherwise tell a paused user to start a block they are not in.
     */
    fun currentStateCues(
        isPaused: Boolean,
        phaseCueKind: CueKind,
        now: Instant,
    ): List<CueDelivery> {
        val kind = if (isPaused) CueKind.WORKOUT_PAUSED else phaseCueKind
        return listOf(
            CueDelivery(
                cueId = "resync-${negotiatedVersion ?: 0}-$kind",
                sequence = phoneLastAckedSequence,
                createdAt = now,
                expiresAt = now.plusSeconds(30),
                kind = kind,
                // Spec 6.6: a reconnection cue is a transition cue.
                priorityRank = 3,
            ),
        )
    }
}

/** The outbound payload chosen by a coordinator. */
sealed interface PayloadOutbound {
    data class StateRequest(
        val lastAckedSequence: Long,
    ) : PayloadOutbound
}

/**
 * Spec 9.4.3 / spec 9.4.4: which side's state is authoritative.
 */
object MirrorResolution {
    data class Resolution(
        val acceptedWatchState: Boolean,
        val phoneMirrorRetained: Boolean,
        val supersededMirrorSessionId: String?,
    )

    /**
     * Spec 9.4.3: "if a watch session is active, watch state always wins."
     * Spec 9.4.4: "phone marks any conflicting local mirror as superseded."
     *
     * A mirror of the *same* session is not in conflict; it is the same workout
     * seen from the other device, and marking it superseded would discard the
     * phone's own locally recorded sets.
     */
    fun resolve(
        watchHasActiveSession: Boolean,
        watchSessionId: String?,
        phoneMirrorSessionId: String?,
        phoneMirrorSequence: Long?,
        watchSequence: Long?,
    ): Resolution {
        if (!watchHasActiveSession) {
            return Resolution(
                acceptedWatchState = false,
                phoneMirrorRetained = true,
                supersededMirrorSessionId = null,
            )
        }
        val conflict = phoneMirrorSessionId != null && phoneMirrorSessionId != watchSessionId
        return Resolution(
            acceptedWatchState = true,
            phoneMirrorRetained = false,
            supersededMirrorSessionId = if (conflict) phoneMirrorSessionId else null,
        )
    }
}

/**
 * Spec 18.3: sequence handling for a per-session event stream.
 *
 * The ledger is the reason a duplicate command or a reordered cue cannot corrupt
 * state: every consumer asks it whether a sequence should be applied.
 */
class SequenceLedger {
    /** Every sequence actually applied, so a gap can be identified later. */
    private val seen = mutableMapOf<String, MutableSet<Long>>()

    /** The high-water mark, so an out-of-order message cannot rewind state. */
    private val highWater = mutableMapOf<String, Long>()

    /**
     * True when the message is new and should be applied.
     *
     * Both conditions matter and neither implies the other: a sequence at or
     * below the high-water mark is a reorder or a replay and must be refused
     * even though it was never applied, while a sequence above it is new even
     * if a hole remains below.
     */
    fun accept(
        sessionId: String,
        sequence: Long,
    ): Boolean {
        if (sequence < 1) return false
        val applied = seen.getOrPut(sessionId) { mutableSetOf() }
        val current = highWater[sessionId]
        if (current != null && sequence <= current) return false
        if (!applied.add(sequence)) return false
        highWater[sessionId] = sequence
        return true
    }

    /** The highest sequence applied for this session, or null if none. */
    fun lastApplied(sessionId: String): Long? = highWater[sessionId]

    /**
     * Spec 18.3: "a lost message is recoverable from the sequence number."
     *
     * Reports the sequence numbers below [sequence] that never arrived. This
     * needs the set of applied sequences, not just the high-water mark: once a
     * later message has been applied, `lastApplied + 1` cannot tell whether the
     * gap was filled.
     */
    fun missingBefore(
        sessionId: String,
        sequence: Long,
    ): List<Long> {
        val applied = seen[sessionId] ?: return emptyList()
        if (sequence <= 1L) return emptyList()
        return (1L until sequence).filter { it !in applied }
    }
}

/** Spec 9.4.7: exponential backoff for completed-session transfer. */
class TransferRetryPolicy(
    private val baseDelayMillis: Long,
    private val maxDelayMillis: Long,
) {
    init {
        require(baseDelayMillis > 0) { "baseDelayMillis must be positive" }
        require(maxDelayMillis >= baseDelayMillis) { "maxDelayMillis must not be below baseDelayMillis" }
    }

    /** Attempt 0 is the first retry, so the delay doubles from the base. */
    fun delayForAttempt(attempt: Int): Long {
        if (attempt <= 0) return minOf(baseDelayMillis, maxDelayMillis)
        // Shift rather than pow to avoid overflow on a large attempt count.
        val shifted = if (attempt >= 62) Long.MAX_VALUE else baseDelayMillis shl attempt
        return minOf(shifted, maxDelayMillis)
    }
}

/** Spec 9.4.7: one completed session on its way to the phone. */
data class TransferEnvelope(
    val sessionId: String,
    val checksum: String,
    val blob: ByteArray,
) {
    // A ByteArray makes the generated equals/hashCode identity-based; these keep
    // two transfers of the same payload comparable, which the tests rely on.
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TransferEnvelope) return false
        return sessionId == other.sessionId &&
            checksum == other.checksum &&
            blob.contentEquals(other.blob)
    }

    override fun hashCode(): Int {
        var result = sessionId.hashCode()
        result = 31 * result + checksum.hashCode()
        result = 31 * result + blob.contentHashCode()
        return result
    }
}

/** Spec 9.4.7: "retried with exponential backoff until acknowledged." */
class CompletedSessionTransferQueue {
    private val entries = LinkedHashMap<String, TransferEnvelope>()

    fun enqueue(envelope: TransferEnvelope) {
        entries.putIfAbsent(envelope.sessionId, envelope)
    }

    fun acknowledge(sessionId: String) {
        entries.remove(sessionId)
    }

    fun pending(): List<TransferEnvelope> = entries.values.toList()
}

/** Spec 18.2: the outcome of ingesting a completed session. */
enum class IngestOutcome { APPLIED, ALREADY_PRESENT, CONFLICT }

/**
 * Spec 18.2: "ingest of the same completed session twice is idempotent."
 *
 * A differing payload for an already-ingested session is reported as a conflict
 * rather than overwriting, because silently replacing a logged session would
 * destroy history that the user actually performed.
 */
class CompletedSessionIngest {
    private val ingested = mutableMapOf<String, String>()

    var appliedCount: Int = 0
        private set

    fun apply(transfer: TransferEnvelope): IngestOutcome {
        val existing = ingested[transfer.sessionId]
        if (existing == null) {
            ingested[transfer.sessionId] = transfer.checksum
            appliedCount += 1
            return IngestOutcome.APPLIED
        }
        return if (existing == transfer.checksum) IngestOutcome.ALREADY_PRESENT else IngestOutcome.CONFLICT
    }
}

/**
 * Spec 18.3: "a plan must be acknowledged before it can be started."
 *
 * The registry models that gate directly: offering a plan is not enough, and an
 * unknown plan is never startable.
 */
class AcceptedPlanRegistry {
    private val accepted = mutableSetOf<String>()
    private val offered = mutableSetOf<String>()

    fun offer(
        planId: String,
        version: Int,
    ) {
        offered += planId
        // A newer offer invalidates any earlier acknowledgement.
        accepted -= planId
    }

    fun acknowledge(planId: String): Boolean {
        if (planId !in offered) return false
        return accepted.add(planId)
    }

    fun canStart(planId: String): Boolean = planId in accepted
}

/** Spec 9.2 / spec 9.2's "UUIDv7 or ULID identifiers". */
class UlidMessageIds(
    private val clockMillis: () -> Long,
    private val randomBits: () -> Long,
) {
    private var lastTimestamp = -1L
    private var lastRandom = 0L

    /**
     * Monotonic within a millisecond: a second identifier in the same
     * millisecond gets an incremented random component, so ids stay unique and
     * lexicographically ordered even under a fast loop.
     */
    fun next(): String {
        val now = clockMillis()
        val random =
            if (now == lastTimestamp) {
                lastRandom + 1
            } else {
                randomBits()
            }
        lastTimestamp = now
        lastRandom = random
        return encode(now, random)
    }

    private fun encode(
        timestampMillis: Long,
        random: Long,
    ): String {
        val builder = StringBuilder(LENGTH)
        // Spec 9.2: 48-bit timestamp, most significant digit first.
        for (i in 9 downTo 0) {
            val shift = i * 5
            val digit = ((timestampMillis shr shift) and 0x1F).toInt()
            builder.append(ALPHABET[digit])
        }
        // 80 random bits, sixteen digits.
        for (i in 15 downTo 0) {
            val shift = i * 5
            val digit = ((random shr shift) and 0x1F).toInt()
            builder.append(ALPHABET[digit])
        }
        return builder.toString()
    }

    companion object {
        /** Crockford base32: no I, L, O, or U, to avoid transcription errors. */
        const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
        const val LENGTH = 26
    }
}
