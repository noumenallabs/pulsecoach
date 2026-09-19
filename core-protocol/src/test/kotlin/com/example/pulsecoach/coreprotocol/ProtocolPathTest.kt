package com.example.pulsecoach.coreprotocol

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Spec 9.3: Data Layer paths.
 */
class ProtocolPathTest {
    /** S 9.3: "Paths match the documented constants exactly." */
    @Test
    fun `the fixed command path matches the documented constant`() {
        assertEquals("/pulsecoach/v1/command", ProtocolPaths.COMMAND)
    }

    /** S 9.3: the acknowledgement path. */
    @Test
    fun `the acknowledgement path matches the documented constant`() {
        assertEquals("/pulsecoach/v1/ack", ProtocolPaths.ACK)
    }

    /** S 9.3: the live cue path. */
    @Test
    fun `the cue path matches the documented constant`() {
        assertEquals("/pulsecoach/v1/cue", ProtocolPaths.CUE)
    }

    /** S 9.3: the two state paths. */
    @Test
    fun `the state paths match the documented constants`() {
        assertEquals("/pulsecoach/v1/state/request", ProtocolPaths.STATE_REQUEST)
        assertEquals("/pulsecoach/v1/state/current", ProtocolPaths.STATE_CURRENT)
    }

    /** S 9.3: the templated plan path. */
    @Test
    fun `the plan path interpolates the plan id`() {
        assertEquals("/pulsecoach/v1/plan/01JABC", ProtocolPaths.plan("01JABC"))
    }

    /** S 9.3: the templated session path. */
    @Test
    fun `the session path interpolates the session id`() {
        assertEquals("/pulsecoach/v1/session/01JXYZ", ProtocolPaths.session("01JXYZ"))
    }

    /** S 9.2: "no personally identifying information in Data Layer paths." */
    @Test
    fun `no static path contains anything personally identifying`() {
        val staticPaths =
            listOf(
                ProtocolPaths.COMMAND,
                ProtocolPaths.ACK,
                ProtocolPaths.CUE,
                ProtocolPaths.STATE_REQUEST,
                ProtocolPaths.STATE_CURRENT,
            )
        staticPaths.forEach { path ->
            assertTrue(path.startsWith("/pulsecoach/v1/"), "Unexpected prefix: $path")
            // Only a fixed vocabulary may appear; nothing user-supplied.
            val segments = path.removePrefix("/").split("/")
            assertEquals(listOf("pulsecoach", "v1"), segments.take(2))
            assertTrue(
                segments.drop(2).all { it.all { c -> c.isLetter() || c == '_' || c == '-' } },
                "A dynamic or identifying segment appeared in $path",
            )
        }
    }

    /** S 9.2: a plan id is validated before it is interpolated into a path. */
    @Test
    fun `an unsafe plan id is rejected rather than interpolated`() {
        val path = ProtocolPaths.planOrNull("../../etc/passwd")
        assertEquals(null, path, "A traversal id must not build a path")
    }

    /** S 9.2: a valid ULID-shaped id is accepted. */
    @Test
    fun `a valid plan id builds a path`() {
        assertEquals(
            "/pulsecoach/v1/plan/01J0000000000000000000001",
            ProtocolPaths.planOrNull("01J0000000000000000000001"),
        )
    }

    /** S 9.2: an identifier with illegal characters is rejected. */
    @Test
    fun `an identifier containing a slash is rejected`() {
        assertEquals(null, ProtocolPaths.sessionOrNull("abc/def"))
    }

    /** S 9.2: an empty identifier is rejected. */
    @Test
    fun `an empty identifier is rejected`() {
        assertEquals(null, ProtocolPaths.planOrNull(""))
        assertEquals(null, ProtocolPaths.sessionOrNull(""))
    }

    /** S 9.2: an identifier longer than the ULID length is rejected. */
    @Test
    fun `an over-long identifier is rejected`() {
        assertEquals(null, ProtocolPaths.planOrNull("A".repeat(64)))
    }

    /** S 9.2: free text must never become a path. */
    @Test
    fun `no path is built from free text`() {
        assertTrue(ProtocolPaths.planOrNull("hello world") == null, "Free text became a plan path")
        assertTrue(ProtocolPaths.sessionOrNull("hello world") == null, "Free text became a session path")
    }
}
