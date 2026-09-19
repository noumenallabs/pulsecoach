package com.example.pulsecoach.coreprotocol

/**
 * Spec 9.3: the Data Layer paths.
 *
 * Only these two templated paths take a value, and both validate it first.
 * Spec 9.2 forbids personally identifying information in a path, and a path is
 * the one place where an unvalidated string can escape its intended scope, so
 * [plan] and [session] are the only functions that build a path at runtime.
 */
object ProtocolPaths {
    const val COMMAND = "/pulsecoach/v1/command"
    const val ACK = "/pulsecoach/v1/ack"
    const val CUE = "/pulsecoach/v1/cue"
    const val STATE_REQUEST = "/pulsecoach/v1/state/request"
    const val STATE_CURRENT = "/pulsecoach/v1/state/current"

    private const val PLAN_PREFIX = "/pulsecoach/v1/plan/"
    private const val SESSION_PREFIX = "/pulsecoach/v1/session/"

    /**
     * Spec 9.2: identifiers are ULID or UUIDv7 — Crockford base32 or a UUID's
     * hex-and-hyphen alphabet. Anything else is refused rather than escaped.
     */
    private val SAFE_ID = Regex("^[0-9A-HJKMNP-TV-Za-hjkmnp-tv-z-]{1,48}$")

    fun plan(planId: String): String = PLAN_PREFIX + requireSafe(planId)

    fun session(sessionId: String): String = SESSION_PREFIX + requireSafe(sessionId)

    /** Returns null instead of throwing, for callers decoding untrusted input. */
    fun planOrNull(planId: String): String? = if (isSafe(planId)) PLAN_PREFIX + planId else null

    fun sessionOrNull(sessionId: String): String? = if (isSafe(sessionId)) SESSION_PREFIX + sessionId else null

    private fun requireSafe(id: String): String {
        require(isSafe(id)) { "Unsafe identifier for a Data Layer path: $id" }
        return id
    }

    private fun isSafe(id: String): Boolean = SAFE_ID.matches(id)
}
