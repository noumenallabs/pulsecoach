package com.example.pulsecoach.coremodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Identifiers.
 *
 * Spec 6.1: "IDs, not names, link definitions, routines, plans, and history."
 * Spec 9.2: "UUIDv7 or ULID identifiers".
 */
class IdentifierTest {
    @Test
    fun `generated identifiers are valid ULIDs`() {
        val generator = UlidGenerator(clock = { 1_760_000_000_000L }, random = { 42L })
        val id = generator.next()

        assertEquals("A ULID is 26 Crockford base32 characters", 26, id.length)
        assertTrue("Generated id must be syntactically valid: $id", UlidGenerator.isValid(id))
    }

    @Test
    fun `two generated identifiers are never equal`() {
        val generator = UlidGenerator()
        val first = generator.next()
        val second = generator.next()

        assertNotEquals("Spec 9.2 requires distinct message identifiers", first, second)
    }

    @Test
    fun `identifiers sort in creation order when the clock is monotonic`() {
        var now = 1_760_000_000_000L
        val generator = UlidGenerator(clock = { now }, random = { 0L })

        val first = generator.next()
        now += 1000
        val second = generator.next()

        assertTrue(
            "IDs must be lexicographically ordered so the sync layer can order events",
            first < second,
        )
    }

    @Test
    fun `identifiers stay ordered when the clock stalls`() {
        var now = 1_760_000_000_000L
        val generator = UlidGenerator(clock = { now }, random = { 0L })

        val first = generator.next()
        // The wall clock does not advance between two rapid ids.
        val second = generator.next()

        assertTrue(
            "A stalled clock must not produce equal or reversed identifiers",
            first < second,
        )
    }

    @Test
    fun `identifiers stay ordered when the clock steps backwards`() {
        var now = 1_760_000_000_000L
        val generator = UlidGenerator(clock = { now }, random = { 0L })

        val first = generator.next()
        now -= 5_000 // system clock correction
        val second = generator.next()

        assertTrue(
            "A backwards clock step must not reorder identifiers",
            first < second,
        )
    }

    @Test
    fun `malformed identifiers are rejected`() {
        assertFalse(UlidGenerator.isValid(""))
        assertFalse(UlidGenerator.isValid("NOT-A-ULID"))
        // 'I', 'L', 'O', and 'U' are excluded from Crockford base32.
        assertFalse(UlidGenerator.isValid("01J0000000000000000000UUUU"))
    }
}

/** Spec 5.3: elapsed time drives timers; wall clock is for history only. */
class TimeTest {
    @Test
    fun `elapsed time arithmetic adds and subtracts`() {
        val a = ElapsedMillis(1_500)
        val b = ElapsedMillis(500)

        assertEquals(ElapsedMillis(2_000), a + b)
        assertEquals(ElapsedMillis(1_000), a - b)
    }

    @Test
    fun `remaining time never becomes negative`() {
        // Spec 8.1: "Remaining rest may not become negative."
        val remaining = ElapsedMillis(-4_000).coerceAtLeastZero()

        assertEquals(ElapsedMillis(0), remaining)
    }

    @Test
    fun `seconds convert to elapsed milliseconds`() {
        assertEquals(ElapsedMillis(90_000), Seconds(90).toElapsed())
    }

    @Test
    fun `seconds arithmetic clamps at zero`() {
        // Contracts 11: "Reducing below or equal to zero behaves as Skip;
        // negative duration is never stored."
        assertEquals(Seconds(0), Seconds(10) - Seconds(15))
    }

    @Test
    fun `seconds reject negative construction`() {
        val error = runCatching { Seconds(-1) }.exceptionOrNull()

        assertTrue(
            "A negative duration must not be constructible, got $error",
            error is IllegalArgumentException,
        )
    }

    @Test
    fun `fake clock advances only forwards`() {
        val clock = FakeClock()
        clock.advanceSeconds(30)

        assertEquals(ElapsedMillis(30_000), clock.elapsedRealtimeMillis())

        val error = runCatching { clock.advanceBy(-1) }.exceptionOrNull()
        assertTrue(
            "A monotonic clock must reject backwards movement, got $error",
            error is IllegalArgumentException,
        )
    }

    @Test
    fun `fake clock advances in minutes for long timer tests`() {
        val clock = FakeClock()
        clock.advanceMinutes(90)

        assertEquals(ElapsedMillis(5_400_000), clock.elapsedRealtimeMillis())
    }
}
