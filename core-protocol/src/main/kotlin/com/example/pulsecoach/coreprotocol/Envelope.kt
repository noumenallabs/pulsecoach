package com.example.pulsecoach.coreprotocol

import com.example.pulsecoach.coremodel.CueKind
import com.example.pulsecoach.coremodel.TombstoneEntityType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant

/**
 * Spec 9.2: the protocol version.
 *
 * A single supported version today, but the check is written as a set so
 * widening it later is a data change rather than a logic change.
 */
object ProtocolVersion {
    const val CURRENT = 1
    val SUPPORTED = setOf(1)
}

/** Spec 9.2: the message kinds that may travel over the Data Layer. */
enum class MessageType {
    COMMAND,
    ACK,
    CUE_EVENT,
    STATE_REQUEST,
    STATE_CURRENT,
    PLAN_SNAPSHOT,
    SESSION_SNAPSHOT,
    SESSION_COMPLETED,
    TOMBSTONE,
    CAPABILITIES,
}

/** Spec 9.2: "maximum message payload of 32 KB." */
object ProtocolLimits {
    const val MAX_PAYLOAD_BYTES = 32 * 1024
}

/**
 * Spec 9.2: protocol-level failures, as stable codes the caller can switch on.
 */
enum class ProtocolError {
    PAYLOAD_TOO_LARGE,
    UNSUPPORTED_VERSION,
    MALFORMED,
    MISSING_REQUIRED_FIELD,
}

/** The result of an encode attempt. */
sealed interface EncodeResult {
    data class Encoded(
        val json: String,
    ) : EncodeResult

    data class Rejected(
        val error: ProtocolError,
    ) : EncodeResult
}

/** Spec 9.4.2: the commands a phone may send to a watch. */
enum class RemoteCommand { Start, Pause, Resume, SkipRest, End, Abort, Acknowledge }

/** Spec 9.2: the outcome of an acknowledgement. */
enum class AckOutcome { ACCEPTED, REJECTED, ALREADY_APPLIED }

/**
 * Spec 9.2: the envelope payload.
 *
 * Sealed, so a new message kind forces every consumer to handle it rather than
 * silently ignoring an unfamiliar shape.
 */
@Serializable
sealed interface MessagePayload {
    @Serializable
    @SerialName("cue")
    data class Cue(
        val kind: CueKind,
        val priorityRank: Int,
        val localizedTextKey: String,
        val arguments: Map<String, String> = emptyMap(),
        /** S 6.6: the phone drops a cue that expired in transit. */
        val expiresAtEpochMillis: Long? = null,
    ) : MessagePayload

    @Serializable
    @SerialName("command")
    data class Command(
        val commandId: String,
        val command: RemoteCommand,
    ) : MessagePayload

    @Serializable
    @SerialName("ack")
    data class Ack(
        val acknowledgedMessageId: String,
        val outcome: AckOutcome,
    ) : MessagePayload

    @Serializable
    @SerialName("stateRequest")
    data class StateRequest(
        val lastAckedSequence: Long,
    ) : MessagePayload

    @Serializable
    @SerialName("tombstone")
    data class TombstonePayload(
        val targetId: String,
        val targetKind: TombstoneEntityType,
        val version: Int,
    ) : MessagePayload

    /** Spec 9.4.1: the capability exchange that opens every connection. */
    @Serializable
    @SerialName("capabilities")
    data class Capabilities(
        val protocolVersions: Set<Int>,
        val engineCapabilities: Set<String>,
    ) : MessagePayload

    @Serializable
    @SerialName("empty")
    data object Empty : MessagePayload
}

/**
 * Spec 9.2: the wire envelope.
 *
 * `sequence` is nullable because not every message participates in the
 * per-session ordering: an acknowledgement or a capability exchange has no
 * place in the cue stream.
 */
@Serializable
data class Envelope(
    val protocolVersion: Int,
    val messageId: String,
    val messageType: MessageType,
    val sentAtEpochMillis: Long,
    val sourceNodeId: String,
    val sessionId: String? = null,
    val sequence: Long? = null,
    val payload: MessagePayload = MessagePayload.Empty,
) {
    /** The decoded instant, kept out of the wire format to avoid a custom serializer. */
    val sentAt: Instant get() = Instant.ofEpochMilli(sentAtEpochMillis)
}

/**
 * Spec 9.2: JSON encoding for protocol version 1.
 *
 * Decoding deliberately ignores unknown keys, which is what "tolerate unknown
 * additive fields within a known version" requires, while a missing required
 * field still fails.
 */
class ProtocolCodec(
    private val json: Json =
        Json {
            encodeDefaults = true
            ignoreUnknownKeys = true
            explicitNulls = false
        },
) {
    /** Unchecked encode, for callers that have already validated size. */
    fun encode(envelope: Envelope): String = json.encodeToString(serializer(), envelope)

    /**
     * Spec 9.2: encodes only if the payload fits. Size is checked before send so
     * the Data Layer never rejects the message after it has left the app.
     */
    fun encodeChecked(envelope: Envelope): EncodeResult {
        if (envelope.protocolVersion !in ProtocolVersion.SUPPORTED) {
            return EncodeResult.Rejected(ProtocolError.UNSUPPORTED_VERSION)
        }
        val encoded = encode(envelope)
        // Measured on the payload alone: spec 9.2 bounds the payload, and the
        // envelope's own overhead is small and fixed.
        val payloadBytes =
            json
                .encodeToString(MessagePayload.serializer(), envelope.payload)
                .toByteArray(Charsets.UTF_8)
                .size
        if (payloadBytes > ProtocolLimits.MAX_PAYLOAD_BYTES) {
            return EncodeResult.Rejected(ProtocolError.PAYLOAD_TOO_LARGE)
        }
        return EncodeResult.Encoded(encoded)
    }

    /**
     * Spec 9.2: decodes, rejecting an unsupported version and any malformed
     * input. Returns null rather than throwing, because every caller is a
     * network boundary and none of them can do anything useful with an
     * exception.
     */
    fun decode(raw: String): Envelope? {
        val envelope =
            try {
                json.decodeFromString(serializer(), raw)
            } catch (_: Exception) {
                return null
            }
        // A version outside the supported set is refused even when the rest of
        // the message parses, so a newer peer cannot be half-understood.
        if (envelope.protocolVersion !in ProtocolVersion.SUPPORTED) return null
        if (envelope.messageId.isBlank()) return null
        return envelope
    }

    /**
     * Spec 9.2 / spec 15 / spec 20.10: "logs record IDs and state transitions,
     * not raw health values."
     *
     * The summary deliberately omits the source node and the payload, so a
     * heart rate or a free-text argument cannot reach a log through this path.
     */
    fun redactedSummary(envelope: Envelope): String =
        buildString {
            append("messageId=").append(envelope.messageId)
            append(" type=").append(envelope.messageType.name)
            append(" version=").append(envelope.protocolVersion)
            envelope.sessionId?.let { append(" sessionId=").append(it) }
            envelope.sequence?.let { append(" sequence=").append(it) }
        }

    private fun serializer() = Envelope.serializer()
}
