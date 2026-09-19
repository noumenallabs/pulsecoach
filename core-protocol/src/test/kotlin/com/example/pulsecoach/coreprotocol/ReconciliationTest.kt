package com.example.pulsecoach.coreprotocol

import com.example.pulsecoach.coremodel.CueKind
import com.example.pulsecoach.coremodel.DeletionTombstone
import com.example.pulsecoach.coremodel.TombstoneEntityType
import com.example.pulsecoach.coremodel.TombstoneRegistry
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Spec 9.4 reconciliation, spec 18.2/18.3 delivery guarantees, and spec 10.3
 * deletion propagation.
 */
class ReconciliationTest {
    private val now: Instant = Instant.parse("2026-09-15T10:30:00Z")

    private fun cue(
        id: String,
        sequence: Long,
        createdAt: Instant = now,
        expiresAt: Instant? = null,
        kind: CueKind = CueKind.SET_COMPLETED,
    ) = CueDelivery(
        cueId = id,
        sequence = sequence,
        createdAt = createdAt,
        expiresAt = expiresAt,
        kind = kind,
        priorityRank = 3,
    )

    // =================================================================
    // 9.4.1 Capability exchange
    // =================================================================

    /** S 9.4.1: "exchange protocol and engine capabilities" comes first. */
    @Test
    fun `on connect protocol and engine capabilities are exchanged first`() {
        val session = ReconnectCoordinator(phoneLastAckedSequence = 0L)
        val handshake =
            session.begin(
                watchCapabilities =
                    NodeCapabilities(
                        protocolVersions = setOf(1),
                        engineCapabilities = setOf("SUPERSETS", "ZONE_COACHING"),
                    ),
                phoneCapabilities =
                    NodeCapabilities(
                        protocolVersions = setOf(1),
                        engineCapabilities = setOf("SUPERSETS"),
                    ),
            )
        assertEquals(ReconnectStage.CAPABILITIES_EXCHANGED, handshake.stage)
    }

    /** S 9.4.1: a peer with no shared protocol version cannot proceed. */
    @Test
    fun `a peer with no shared protocol version cannot reconcile`() {
        val session = ReconnectCoordinator(phoneLastAckedSequence = 0L)
        val handshake =
            session.begin(
                watchCapabilities = NodeCapabilities(protocolVersions = setOf(2), engineCapabilities = emptySet()),
                phoneCapabilities = NodeCapabilities(protocolVersions = setOf(1), engineCapabilities = emptySet()),
            )
        assertEquals(ReconnectStage.INCOMPATIBLE, handshake.stage)
    }

    /** S 9.4.1: the shared engine capabilities are reported so the UI can adapt. */
    @Test
    fun `the handshake reports the intersected engine capabilities`() {
        val session = ReconnectCoordinator(phoneLastAckedSequence = 0L)
        val handshake =
            session.begin(
                watchCapabilities =
                    NodeCapabilities(
                        protocolVersions = setOf(1),
                        engineCapabilities = setOf("SUPERSETS", "ZONE_COACHING"),
                    ),
                phoneCapabilities =
                    NodeCapabilities(
                        protocolVersions = setOf(1),
                        engineCapabilities = setOf("SUPERSETS"),
                    ),
            )
        assertEquals(setOf("SUPERSETS"), handshake.sharedEngineCapabilities)
    }

    // =================================================================
    // 9.4.3 / 9.4.4 The watch session wins
    // =================================================================

    /** S 9.4.3 / S 20.2: "if a watch session is active, watch state always wins". */
    @Test
    fun `an active watch session always wins over a conflicting phone mirror`() {
        val resolution =
            MirrorResolution.resolve(
                watchHasActiveSession = true,
                watchSessionId = "watch-session",
                phoneMirrorSessionId = "phone-mirror",
                phoneMirrorSequence = 99L,
                watchSequence = 10L,
            )
        assertTrue(resolution.acceptedWatchState)
        assertFalse(resolution.phoneMirrorRetained)
    }

    /** S 9.4.4: "phone marks any conflicting local mirror as superseded." */
    @Test
    fun `a conflicting local mirror is marked superseded`() {
        val resolution =
            MirrorResolution.resolve(
                watchHasActiveSession = true,
                watchSessionId = "watch-session",
                phoneMirrorSessionId = "phone-mirror",
                phoneMirrorSequence = 99L,
                watchSequence = 10L,
            )
        assertEquals("phone-mirror", resolution.supersededMirrorSessionId)
    }

    /** S 9.4.3: a mirror for the same session is not "conflicting". */
    @Test
    fun `a mirror of the same session is not superseded`() {
        val resolution =
            MirrorResolution.resolve(
                watchHasActiveSession = true,
                watchSessionId = "same-session",
                phoneMirrorSessionId = "same-session",
                phoneMirrorSequence = 5L,
                watchSequence = 10L,
            )
        assertEquals(null, resolution.supersededMirrorSessionId)
    }

    /** S 9.4.3: with no watch session the phone mirror stands. */
    @Test
    fun `with no watch session the phone mirror is retained`() {
        val resolution =
            MirrorResolution.resolve(
                watchHasActiveSession = false,
                watchSessionId = null,
                phoneMirrorSessionId = "phone-mirror",
                phoneMirrorSequence = 5L,
                watchSequence = null,
            )
        assertFalse(resolution.acceptedWatchState)
        assertTrue(resolution.phoneMirrorRetained)
    }

    // =================================================================
    // 9.4.5 Replay from the last acknowledged sequence
    // =================================================================

    /** S 9.4.5: "watch sends events after the phone's last acknowledged sequence". */
    @Test
    fun `the watch sends events after the phone's last acknowledged sequence`() {
        val session = ReconnectCoordinator(phoneLastAckedSequence = 10L)
        session.begin(
            watchCapabilities = NodeCapabilities(setOf(1), emptySet()),
            phoneCapabilities = NodeCapabilities(setOf(1), emptySet()),
        )
        val pending = listOf(cue("c8", 8), cue("c11", 11), cue("c12", 12))
        val toSend = session.eventsToReplay(pending, now)
        assertEquals(listOf("c11", "c12"), toSend.map { it.cueId })
    }

    /** S 9.4.5: the acknowledged event itself is not resent. */
    @Test
    fun `the last acknowledged event is not resent`() {
        val session = ReconnectCoordinator(phoneLastAckedSequence = 11L)
        session.begin(
            watchCapabilities = NodeCapabilities(setOf(1), emptySet()),
            phoneCapabilities = NodeCapabilities(setOf(1), emptySet()),
        )
        val pending = listOf(cue("c11", 11), cue("c12", 12))
        assertEquals(listOf("c12"), session.eventsToReplay(pending, now).map { it.cueId })
    }

    /** S 9.4.6 / S 20.4: "expired speech events are not replayed". */
    @Test
    fun `expired speech events are never replayed`() {
        val session = ReconnectCoordinator(phoneLastAckedSequence = 0L)
        session.begin(
            watchCapabilities = NodeCapabilities(setOf(1), emptySet()),
            phoneCapabilities = NodeCapabilities(setOf(1), emptySet()),
        )
        val pending =
            listOf(
                // Expired before the reconnect instant.
                cue("stale", 11, createdAt = now.minusSeconds(60), expiresAt = now.minusSeconds(10)),
                cue("fresh", 12, createdAt = now.minusSeconds(5), expiresAt = now.plusSeconds(25)),
            )
        assertEquals(listOf("fresh"), session.eventsToReplay(pending, now).map { it.cueId })
    }

    /** S 9.4.6: an event with no expiry is not treated as expired. */
    @Test
    fun `an event without an expiry is replayed`() {
        val session = ReconnectCoordinator(phoneLastAckedSequence = 0L)
        session.begin(
            watchCapabilities = NodeCapabilities(setOf(1), emptySet()),
            phoneCapabilities = NodeCapabilities(setOf(1), emptySet()),
        )
        val pending = listOf(cue("no-expiry", 11, expiresAt = null))
        assertEquals(listOf("no-expiry"), session.eventsToReplay(pending, now).map { it.cueId })
    }

    /** S 4.4.6: "reconnection emits exactly one relevant current-state cue". */
    @Test
    fun `reconnection emits exactly one relevant current-state cue`() {
        val session = ReconnectCoordinator(phoneLastAckedSequence = 0L)
        session.begin(
            watchCapabilities = NodeCapabilities(setOf(1), emptySet()),
            phoneCapabilities = NodeCapabilities(setOf(1), emptySet()),
        )
        val cues =
            session.currentStateCues(
                isPaused = false,
                phaseCueKind = CueKind.BLOCK_STARTED,
                now = now,
            )
        assertEquals(1, cues.size, "Expected exactly one cue, got ${cues.map { it.cueId }}")
    }

    /** S 4.4.6: a paused session resumes with the paused cue, not the phase cue. */
    @Test
    fun `a paused session reconnects with a paused cue`() {
        val session = ReconnectCoordinator(phoneLastAckedSequence = 0L)
        session.begin(
            watchCapabilities = NodeCapabilities(setOf(1), emptySet()),
            phoneCapabilities = NodeCapabilities(setOf(1), emptySet()),
        )
        val cues =
            session.currentStateCues(
                isPaused = true,
                phaseCueKind = CueKind.BLOCK_STARTED,
                now = now,
            )
        assertEquals(CueKind.WORKOUT_PAUSED, cues.single().kind)
    }

    // =================================================================
    // 18.3 Sequence handling
    // =================================================================

    /** S 18.3: "a duplicated message is applied once." */
    @Test
    fun `a duplicated message is applied once`() {
        val ledger = SequenceLedger()
        assertTrue(ledger.accept(sessionId = "s1", sequence = 5))
        assertFalse(ledger.accept(sessionId = "s1", sequence = 5), "A duplicate was applied twice")
    }

    /** S 18.3: "a reordered message never rewinds state." */
    @Test
    fun `a reordered message never rewinds state`() {
        val ledger = SequenceLedger()
        assertTrue(ledger.accept("s1", 5))
        assertFalse(ledger.accept("s1", 3), "An older message rewound the sequence")
        assertEquals(5L, ledger.lastApplied("s1"))
    }

    /** S 18.3: "a lost message is recoverable from the sequence number." */
    @Test
    fun `a lost message is recoverable from the sequence number`() {
        val ledger = SequenceLedger()
        // A contiguous run 1..5, then a jump to 9: 6, 7 and 8 were lost.
        (1L..5L).forEach { ledger.accept("s1", it) }
        ledger.accept("s1", 9)
        assertEquals(listOf(6L, 7L, 8L), ledger.missingBefore("s1", 9))
    }

    /** S 18.3: a gap at the very start is reported too. */
    @Test
    fun `a gap at the start of a stream is reported`() {
        val ledger = SequenceLedger()
        ledger.accept("s1", 4)
        assertEquals(listOf(1L, 2L, 3L), ledger.missingBefore("s1", 4))
    }

    /** S 18.3: a stream with no messages yet reports no gap. */
    @Test
    fun `unknown session reports no gap`() {
        val ledger = SequenceLedger()
        assertEquals(emptyList(), ledger.missingBefore("never-seen", 5))
    }

    /** S 18.3: a contiguous stream reports no gaps. */
    @Test
    fun `a contiguous stream reports no gaps`() {
        val ledger = SequenceLedger()
        (1L..5L).forEach { ledger.accept("s1", it) }
        assertTrue(ledger.missingBefore("s1", 5).isEmpty())
    }

    /** S 18.3: sequences are tracked per session, not globally. */
    @Test
    fun `sequences are tracked per session`() {
        val ledger = SequenceLedger()
        assertTrue(ledger.accept("s1", 5))
        assertTrue(ledger.accept("s2", 5), "A different session must not be treated as a duplicate")
    }

    /** S 18.3: the first message of a session establishes sequence 1. */
    @Test
    fun `the first message of a session establishes sequence one`() {
        val ledger = SequenceLedger()
        assertEquals(emptyList(), ledger.missingBefore("fresh", 1))
        assertTrue(ledger.accept("fresh", 1))
        assertEquals(1L, ledger.lastApplied("fresh"))
    }

    // =================================================================
    // 9.4.7 Completed-session transfer
    // =================================================================

    /** S 9.4.7: "completed session transfer is retried with exponential backoff until acknowledged." */
    @Test
    fun `completed session transfer retries with exponential backoff`() {
        val policy = TransferRetryPolicy(baseDelayMillis = 1_000, maxDelayMillis = 60_000)
        val delays = (0 until 6).map { policy.delayForAttempt(it) }
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 32_000L), delays)
    }

    /** S 9.4.7: the backoff is bounded. */
    @Test
    fun `the transfer backoff is capped`() {
        val policy = TransferRetryPolicy(baseDelayMillis = 1_000, maxDelayMillis = 5_000)
        assertEquals(5_000L, policy.delayForAttempt(10))
    }

    /** S 9.4.7: an acknowledgement ends the retry. */
    @Test
    fun `an acknowledged transfer stops retrying`() {
        val queue = CompletedSessionTransferQueue()
        queue.enqueue(TransferEnvelope(sessionId = "s1", checksum = "abc", blob = byteArrayOf(1)))
        queue.acknowledge("s1")
        assertTrue(queue.pending().isEmpty())
    }

    /** S 18.2: "ingest of the same completed session twice is idempotent." */
    @Test
    fun `ingesting the same completed session twice is idempotent`() {
        val ingest = CompletedSessionIngest()
        val transfer = TransferEnvelope(sessionId = "s1", checksum = "abc", blob = byteArrayOf(1, 2, 3))
        assertEquals(IngestOutcome.APPLIED, ingest.apply(transfer))
        assertEquals(IngestOutcome.ALREADY_PRESENT, ingest.apply(transfer))
        assertEquals(1, ingest.appliedCount)
    }

    /** S 18.2: a different payload for the same session is a conflict, not a silent overwrite. */
    @Test
    fun `a conflicting payload for the same session is reported`() {
        val ingest = CompletedSessionIngest()
        ingest.apply(TransferEnvelope(sessionId = "s1", checksum = "abc", blob = byteArrayOf(1)))
        val outcome = ingest.apply(TransferEnvelope(sessionId = "s1", checksum = "xyz", blob = byteArrayOf(9)))
        assertEquals(IngestOutcome.CONFLICT, outcome)
        assertEquals(1, ingest.appliedCount, "A conflicting transfer must not be applied")
    }

    /** S 18.2: an unacknowledged transfer stays pending. */
    @Test
    fun `an unacknowledged transfer stays pending`() {
        val queue = CompletedSessionTransferQueue()
        queue.enqueue(TransferEnvelope(sessionId = "s1", checksum = "abc", blob = byteArrayOf(1)))
        queue.enqueue(TransferEnvelope(sessionId = "s2", checksum = "def", blob = byteArrayOf(2)))
        queue.acknowledge("s1")
        assertEquals(listOf("s2"), queue.pending().map { it.sessionId })
    }

    // =================================================================
    // =================================================================
    // 10.3 Tombstones
    //
    // The registry itself is core-model's `TombstoneRegistry`, already covered
    // by Phase 1. These tests assert the *protocol* obligations around it: that
    // a tombstone survives the wire, that it is idempotent under replay, and
    // that it cannot be released while a paired node is unacknowledged.
    // =================================================================

    private fun tombstone(sequence: Long = 3L) =
        DeletionTombstone(
            entityType = TombstoneEntityType.ROUTINE,
            entityId = "routine-1",
            deletedAt = now,
            originDeviceId = "phone-node-1",
            sequence = sequence,
        )

    /** S 10.3: "a deletion tombstone is idempotent under replay." */
    @Test
    fun `a deletion tombstone is idempotent under replay`() {
        val registry = TombstoneRegistry()
        assertTrue(registry.register(tombstone()))
        assertFalse(registry.register(tombstone()), "A replayed tombstone was applied twice")
        assertEquals(1, registry.size)
    }

    /** S 10.3: a genuinely newer tombstone for the same entity does apply. */
    @Test
    fun `a newer tombstone for the same entity replaces the old one`() {
        val registry = TombstoneRegistry()
        registry.register(tombstone(sequence = 3L))
        assertTrue(registry.register(tombstone(sequence = 4L)))
        assertEquals(4L, registry.tombstoneFor(TombstoneEntityType.ROUTINE, "routine-1")!!.sequence)
    }

    /** S 10.3 / S 20.21: "replayed plans older than the tombstone cannot resurrect a deleted routine." */
    @Test
    fun `a replayed plan older than the tombstone cannot resurrect a deleted routine`() {
        val registry = TombstoneRegistry(listOf(tombstone()))
        // The replayed routine was created before the deletion.
        assertTrue(registry.blocksReplay(TombstoneEntityType.ROUTINE, "routine-1", now.minusSeconds(3600)))
    }

    /** S 10.3: an entity created after the deletion is not blocked. */
    @Test
    fun `an entity created after the tombstone is accepted`() {
        val registry = TombstoneRegistry(listOf(tombstone()))
        assertFalse(registry.blocksReplay(TombstoneEntityType.ROUTINE, "routine-1", now.plusSeconds(3600)))
    }

    /** S 10.3: an untombstoned entity is never blocked. */
    @Test
    fun `an untombstoned entity is never blocked`() {
        val registry = TombstoneRegistry()
        assertFalse(registry.blocksReplay(TombstoneEntityType.ROUTINE, "routine-9", now))
    }

    /** S 10.3: "the tombstone remains until every paired node acknowledges its version." */
    @Test
    fun `the tombstone is retained until every paired node acknowledges`() {
        val registry = TombstoneRegistry(listOf(tombstone()))
        val paired = setOf("watch-node-1", "phone-node-1")

        registry.acknowledge(tombstone(), "watch-node-1")
        assertFalse(
            registry.isFullyAcknowledged(TombstoneEntityType.ROUTINE, "routine-1", paired),
            "Released while a paired node is still unacknowledged",
        )

        registry.acknowledge(tombstone(), "phone-node-1")
        assertTrue(registry.isFullyAcknowledged(TombstoneEntityType.ROUTINE, "routine-1", paired))
    }

    /** S 10.3: an acknowledgement for a different version does not release it. */
    @Test
    fun `an acknowledgement for a stale version does not release the tombstone`() {
        val registry = TombstoneRegistry(listOf(tombstone(sequence = 3L)))
        registry.acknowledge(tombstone(sequence = 2L), "watch-node-1")
        assertFalse(
            registry.isFullyAcknowledged(
                TombstoneEntityType.ROUTINE,
                "routine-1",
                setOf("watch-node-1"),
            ),
        )
    }

    /** S 18.3: "a plan must be acknowledged before it can be started." */
    @Test
    fun `a plan must be acknowledged before it can be started`() {
        val plans = AcceptedPlanRegistry()
        plans.offer(planId = "plan-1", version = 1)
        assertFalse(plans.canStart("plan-1"), "An unacknowledged plan was startable")

        plans.acknowledge("plan-1")
        assertTrue(plans.canStart("plan-1"))
    }

    /** S 18.3: an unknown plan is never startable. */
    @Test
    fun `an unknown plan is never startable`() {
        val plans = AcceptedPlanRegistry()
        assertFalse(plans.canStart("never-offered"))
    }
}
