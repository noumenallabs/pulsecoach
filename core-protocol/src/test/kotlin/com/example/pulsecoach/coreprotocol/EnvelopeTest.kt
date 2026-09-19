package com.example.pulsecoach.coreprotocol

import com.example.pulsecoach.coremodel.CueKind
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Spec 9.2: the versioned phone-watch envelope.
 */
class EnvelopeTest {
    private val codec = ProtocolCodec()
    private val now: Instant = Instant.parse("2026-09-15T10:30:00Z")

    private fun envelope(
        protocolVersion: Int = ProtocolVersion.CURRENT,
        messageType: MessageType = MessageType.CUE_EVENT,
        sequence: Long? = 42L,
        payload: MessagePayload =
            MessagePayload.Cue(
                kind = CueKind.SET_COMPLETED,
                priorityRank = 3,
                localizedTextKey = "cue.set_completed",
            ),
    ) = Envelope(
        protocolVersion = protocolVersion,
        messageId = "01J0000000000000000000001",
        messageType = messageType,
        sentAtEpochMillis = now.toEpochMilli(),
        sourceNodeId = "watch-node-1",
        sessionId = "01J0000000000000000000002",
        sequence = sequence,
        payload = payload,
    )

    /** S 9.2: "JSON with Kotlin serialization for protocol version 1." */
    @Test
    fun `an envelope round trips through json for protocol version one`() {
        val original = envelope()
        val decoded = codec.decode(codec.encode(original))
        assertNotNull(decoded)
        assertEquals(original.messageId, decoded.messageId)
        assertEquals(original.messageType, decoded.messageType)
        assertEquals(original.sentAtEpochMillis, decoded.sentAtEpochMillis)
        assertEquals(original.sourceNodeId, decoded.sourceNodeId)
        assertEquals(original.sessionId, decoded.sessionId)
        assertEquals(original.sequence, decoded.sequence)
    }

    /** S 9.2: the version is part of the wire format, not implied. */
    @Test
    fun `the encoded envelope carries its protocol version`() {
        val json = codec.encode(envelope(protocolVersion = 1))
        assertTrue(json.contains("\"protocolVersion\""), json)
        assertTrue(json.contains("1"), json)
    }

    /** S 9.2: "maximum message payload of 32 KB." */
    @Test
    fun `a payload above thirty two kilobytes is rejected before send`() {
        val enormous =
            MessagePayload.Cue(
                kind = CueKind.ZONE_MAINTAIN,
                priorityRank = 5,
                localizedTextKey = "cue.zone_maintain",
                arguments = mapOf("padding" to "x".repeat(ProtocolLimits.MAX_PAYLOAD_BYTES + 1024)),
            )
        val result = codec.encodeChecked(envelope(payload = enormous))
        assertTrue(result is EncodeResult.Rejected)
        assertEquals(ProtocolError.PAYLOAD_TOO_LARGE, (result as EncodeResult.Rejected).error)
    }

    /** S 9.2: a payload at the limit is still accepted. */
    @Test
    fun `a payload within the limit is accepted`() {
        val result = codec.encodeChecked(envelope())
        assertTrue(result is EncodeResult.Encoded, "got $result")
    }

    /** S 9.2: "reject unknown protocol versions." */
    @Test
    fun `an unknown protocol version is rejected`() {
        val json = codec.encode(envelope()).replace("\"protocolVersion\":1", "\"protocolVersion\":99")
        val decoded = codec.decode(json)
        assertNull(decoded, "A future protocol version must not be silently accepted")
    }

    /** S 9.2: a version below the supported floor is also rejected. */
    @Test
    fun `a version below one is rejected`() {
        val json = codec.encode(envelope()).replace("\"protocolVersion\":1", "\"protocolVersion\":0")
        assertNull(codec.decode(json))
    }

    /** S 9.2: "tolerate unknown additive fields within a known version." */
    @Test
    fun `unknown additive fields inside a known version are tolerated`() {
        val json =
            codec.encode(envelope()).let { raw ->
                // Splice in a field this version knows nothing about, exactly as a
                // newer peer would.
                raw.dropLast(1) + ",\"futureField\":{\"nested\":true}}"
            }
        val decoded = codec.decode(json)
        assertNotNull(decoded, "An additive field must not break decoding")
        assertEquals(MessageType.CUE_EVENT, decoded.messageType)
    }

    /** S 9.2: malformed JSON is a failed decode, never an exception at the call site. */
    @Test
    fun `malformed json decodes to null`() {
        assertNull(codec.decode("{not json at all"))
    }

    /** S 9.2: an envelope missing a required field is not silently accepted. */
    @Test
    fun `an envelope missing its message id decodes to null`() {
        val json = codec.encode(envelope()).replace("\"messageId\":\"01J0000000000000000000001\",", "")
        assertNull(codec.decode(json))
    }

    /** S 9.2: "all commands contain `commandId` and receive an acknowledgement." */
    @Test
    fun `every command payload carries a command id`() {
        val payload =
            MessagePayload.Command(
                commandId = "01J0000000000000000000003",
                command = RemoteCommand.Pause,
            )
        val json = codec.encode(envelope(messageType = MessageType.COMMAND, payload = payload))
        assertTrue(json.contains("01J0000000000000000000003"), json)
    }

    /** S 9.2: an acknowledgement names the command it answers. */
    @Test
    fun `an acknowledgement names the command it answers`() {
        val payload =
            MessagePayload.Ack(
                acknowledgedMessageId = "01J0000000000000000000003",
                outcome = AckOutcome.ACCEPTED,
            )
        val decoded =
            codec.decode(
                codec.encode(envelope(messageType = MessageType.ACK, sequence = null, payload = payload)),
            )
        assertNotNull(decoded)
        val ack = decoded.payload as MessagePayload.Ack
        assertEquals("01J0000000000000000000003", ack.acknowledgedMessageId)
        assertEquals(AckOutcome.ACCEPTED, ack.outcome)
    }

    /** S 9.2: "UUIDv7 or ULID identifiers." */
    @Test
    fun `the id generator produces ulid shaped identifiers`() {
        val ids = UlidMessageIds(clockMillis = { now.toEpochMilli() }, randomBits = { 0x0123456789ABCDEFL })
        val first = ids.next()
        assertEquals(UlidMessageIds.LENGTH, first.length)
        assertTrue(first.all { it in UlidMessageIds.ALPHABET }, "Not Crockford base32: $first")
    }

    /** S 9.2: identifier generation must not repeat within a millisecond. */
    @Test
    fun `the id generator is monotonic within a millisecond`() {
        val ids = UlidMessageIds(clockMillis = { now.toEpochMilli() }, randomBits = { 0L })
        val generated = List(5) { ids.next() }
        assertEquals(generated.size, generated.toSet().size, "IDs repeated: $generated")
        assertEquals(generated.sorted(), generated, "IDs must be time-ordered")
    }

    /** S 9.2 / S 15 / S 20.10: "logs record IDs and state transitions, not raw health values." */
    @Test
    fun `the redacted form contains no payload values`() {
        val withHealth =
            envelope(
                payload =
                    MessagePayload.Cue(
                        kind = CueKind.ZONE_REDUCE,
                        priorityRank = 5,
                        localizedTextKey = "cue.zone_reduce",
                        arguments = mapOf("medianBpm" to "172"),
                    ),
            )
        val redacted = codec.redactedSummary(withHealth)
        assertTrue(!redacted.contains("172"), "A raw heart rate leaked into the log line: $redacted")
        assertTrue(redacted.contains(withHealth.messageId), redacted)
        assertTrue(redacted.contains(MessageType.CUE_EVENT.name), redacted)
    }

    /** S 9.2: the redacted form must not include the source node either. */
    @Test
    fun `the redacted form omits the source node id`() {
        val redacted = codec.redactedSummary(envelope())
        assertTrue(!redacted.contains("watch-node-1"), redacted)
    }
}
