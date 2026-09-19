package com.example.pulsecoach.coremodel

import java.time.Instant
import java.util.concurrent.atomic.AtomicLong

/**
 * Monetonic and wall-clock time, modelled explicitly.
 *
 * Spec 5.3: "Elapsed time, not wall-clock time, drives active timers.
 * Wall-clock instants are stored for history and synchronization."
 *
 * `ElapsedMillis` is therefore the only unit the engine compares, subtracts,
 * and schedules against. `Instant` is reserved for persistence and sync.
 */
@JvmInline
value class ElapsedMillis(
    val value: Long,
) {
    operator fun plus(other: ElapsedMillis): ElapsedMillis = ElapsedMillis(value + other.value)

    operator fun minus(other: ElapsedMillis): ElapsedMillis = ElapsedMillis(value - other.value)

    /** Spec 8.1: "Remaining rest may not become negative." */
    fun coerceAtLeastZero(): ElapsedMillis = ElapsedMillis(value.coerceAtLeast(0L))
}

/** Whole seconds, always non-negative. Rejects fractional-second inputs. */
@JvmInline
value class Seconds(
    val value: Int,
) {
    init {
        require(value >= 0) { "Seconds must not be negative, was $value" }
    }

    fun toElapsed(): ElapsedMillis = ElapsedMillis(value.toLong() * 1000L)

    operator fun plus(other: Seconds): Seconds = Seconds(value + other.value)

    /** Clamped subtraction: the result never goes below zero (spec 8.1). */
    operator fun minus(other: Seconds): Seconds = Seconds((value - other.value).coerceAtLeast(0))
}

/**
 * The only time source the engine is allowed to consult.
 *
 * Spec 5.2 and 5.3 require `core-engine` to be free of any real clock. Tests
 * inject a fake; production injects `SystemClock.elapsedRealtime`.
 */
fun interface WorkoutClock {
    fun elapsedRealtimeMillis(): ElapsedMillis
}

/**
 * A clock the caller advances by hand. Used by every timer test so that no
 * test ever sleeps.
 */
class FakeClock(
    private var now: ElapsedMillis = ElapsedMillis(0),
) : WorkoutClock {
    override fun elapsedRealtimeMillis(): ElapsedMillis = now

    fun advanceBy(millis: Long) = advanceBy(ElapsedMillis(millis))

    fun advanceBy(delta: ElapsedMillis) {
        require(delta.value >= 0) { "A monotonic clock must not move backwards" }
        now += delta
    }

    fun advanceSeconds(seconds: Int) = advanceBy(ElapsedMillis(seconds.toLong() * 1000L))

    fun advanceMinutes(minutes: Int) = advanceSeconds(minutes * 60)
}

/**
 * Identifier generation.
 *
 * Spec 6.1: "IDs, not names, link definitions, routines, plans, and history."
 * Spec 9.2: identifiers are UUIDv7/ULID, whose lexicographic order matches
 * creation order.
 *
 * The generator is injectable so tests get stable identifiers.
 */
fun interface IdGenerator {
    fun next(): String
}

/**
 * Produces ULID-shaped identifiers: a 48-bit millisecond timestamp in Crockford
 * base32 followed by 80 bits of randomness.
 *
 * The monotonic guarantee (successive IDs sort after their predecessor) is
 * what lets the sync layer order events without a separate counter.
 */
class UlidGenerator(
    private val clock: () -> Long = System::currentTimeMillis,
    private val random: () -> Long = {
        java.util.concurrent.ThreadLocalRandom
            .current()
            .nextLong()
    },
) : IdGenerator {
    private val lastTimestamp = AtomicLong(0)

    override fun next(): String =
        generate(
            clock().let { candidate ->
                // Keep the encoded timestamp strictly non-decreasing so ULIDs sort in
                // creation order even when the system clock stalls or steps back.
                val previous = lastTimestamp.get()
                val monotonic = if (candidate <= previous) previous + 1 else candidate
                lastTimestamp.set(monotonic)
                monotonic
            },
            random(),
        )

    companion object {
        private const val ENCODING = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"

        fun generate(
            timestampMillis: Long,
            randomBits: Long,
        ): String {
            val chars = CharArray(26)
            var ts = timestampMillis
            for (i in 9 downTo 0) {
                chars[i] = ENCODING[(ts and 0x1F).toInt()]
                ts = ts ushr 5
            }
            var bits = randomBits
            for (i in 25 downTo 10) {
                chars[i] = ENCODING[(bits and 0x1F).toInt()]
                bits = bits ushr 5
            }
            return String(chars)
        }

        /** True when [value] is a syntactically valid ULID. */
        fun isValid(value: String): Boolean = value.length == 26 && value.all { it in ENCODING }
    }
}

/** Supplied to production code; tests substitute a deterministic implementation. */
fun interface InstantSource {
    fun now(): Instant
}

/** A monotonic instant source for tests and for `Instant.now()` in production. */
class FixedInstantSource(
    private var current: Instant,
) : InstantSource {
    override fun now(): Instant = current

    fun advanceBySeconds(seconds: Long) {
        current = current.plusSeconds(seconds)
    }
}
