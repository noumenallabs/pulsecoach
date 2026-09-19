package com.example.pulsecoach.coremodel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * Deletion tombstones.
 *
 * Spec 10.3 propagation rules and spec 18.2 idempotency.
 * Contracts 14 field list and test requirements.
 */
class TombstoneTest {
    private val deletedAt: Instant = Instant.parse("2026-09-15T10:00:00Z")

    private fun tombstone(
        id: String = "ex-1",
        type: TombstoneEntityType = TombstoneEntityType.EXERCISE,
        sequence: Long = 1,
        deleted: Instant = deletedAt,
    ) = DeletionTombstone(
        entityType = type,
        entityId = id,
        deletedAt = deleted,
        originDeviceId = "phone-1",
        sequence = sequence,
    )

    @Test
    fun `a tombstone carries its documented fields`() {
        // Contracts 14: entityType, entityId, deletedAt, originDeviceId,
        // sequence, schemaVersion.
        val t = tombstone()

        assertEquals(TombstoneEntityType.EXERCISE, t.entityType)
        assertEquals("ex-1", t.entityId)
        assertEquals(deletedAt, t.deletedAt)
        assertEquals("phone-1", t.originDeviceId)
        assertEquals(1L, t.sequence)
        assertEquals(DeletionTombstone.CURRENT_SCHEMA_VERSION, t.schemaVersion)
    }

    @Test
    fun `a tombstone requires an entity id and origin device`() {
        val blankId = runCatching { tombstone(id = " ") }.exceptionOrNull()
        val blankOrigin =
            runCatching {
                DeletionTombstone(
                    entityType = TombstoneEntityType.EXERCISE,
                    entityId = "ex-1",
                    deletedAt = deletedAt,
                    originDeviceId = "  ",
                    sequence = 1,
                )
            }.exceptionOrNull()

        assertTrue(blankId is IllegalArgumentException)
        assertTrue(blankOrigin is IllegalArgumentException)
    }

    // --- Idempotency ----------------------------------------------------------

    @Test
    fun `registering the same tombstone twice is idempotent`() {
        // Spec 18.2: "Deletion tombstones are idempotent."
        val registry = TombstoneRegistry()

        assertTrue("The first application takes effect", registry.register(tombstone()))
        assertFalse("A replay must not change state", registry.register(tombstone()))
        assertEquals(1, registry.size)
    }

    @Test
    fun `a newer tombstone supersedes an older one`() {
        val registry = TombstoneRegistry()
        registry.register(tombstone(sequence = 1))

        assertTrue(registry.register(tombstone(sequence = 2)))
        assertEquals(2L, registry.tombstoneFor(TombstoneEntityType.EXERCISE, "ex-1")!!.sequence)
    }

    @Test
    fun `an older tombstone does not supersede a newer one`() {
        val registry = TombstoneRegistry()
        registry.register(tombstone(sequence = 5))

        assertFalse(registry.register(tombstone(sequence = 3)))
        assertEquals(5L, registry.tombstoneFor(TombstoneEntityType.EXERCISE, "ex-1")!!.sequence)
    }

    // --- Acknowledgement ------------------------------------------------------

    @Test
    fun `a tombstone is retained until every paired node acknowledges it`() {
        // Spec 10.3: "The tombstone remains until every paired node
        // acknowledges its version."
        val registry = TombstoneRegistry()
        val t = tombstone()
        registry.register(t)

        val paired = setOf("phone-1", "watch-1")

        assertFalse(registry.isFullyAcknowledged(t.entityType, t.entityId, paired))

        registry.acknowledge(t, "watch-1")
        assertFalse(
            "One acknowledgement is not enough while another node is paired",
            registry.isFullyAcknowledged(t.entityType, t.entityId, paired),
        )

        registry.acknowledge(t, "phone-1")
        assertTrue(registry.isFullyAcknowledged(t.entityType, t.entityId, paired))
    }

    @Test
    fun `acknowledging an unknown tombstone is refused`() {
        val registry = TombstoneRegistry()

        assertFalse(registry.acknowledge(tombstone(), "watch-1"))
    }

    @Test
    fun `acknowledging a stale tombstone version is refused`() {
        val registry = TombstoneRegistry()
        registry.register(tombstone(sequence = 3))

        assertFalse(
            "An acknowledgement for an old version must not advance the newer one",
            registry.acknowledge(tombstone(sequence = 2), "watch-1"),
        )
    }

    @Test
    fun `there is nothing to acknowledge without a paired node`() {
        val registry = TombstoneRegistry()
        val t = tombstone()
        registry.register(t)

        assertFalse(registry.isFullyAcknowledged(t.entityType, t.entityId, emptySet()))
    }

    // --- Resurrection guard ---------------------------------------------------

    @Test
    fun `a replayed entity cannot be resurrected`() {
        // Spec 20.21: "replay from another device cannot resurrect the deleted
        // definition."
        val registry = TombstoneRegistry()
        registry.register(tombstone(deleted = deletedAt))

        // A plan created before the deletion is replayed after it.
        val createdEarlier = deletedAt.minusSeconds(3600)

        assertTrue(registry.blocksReplay(TombstoneEntityType.EXERCISE, "ex-1", createdEarlier))
    }

    @Test
    fun `a replayed entity created after the deletion is allowed`() {
        // A genuinely new definition reusing the id after the tombstone is not
        // a resurrection of the deleted one.
        val registry = TombstoneRegistry()
        registry.register(tombstone(deleted = deletedAt))

        val createdLater = deletedAt.plusSeconds(3600)

        assertFalse(registry.blocksReplay(TombstoneEntityType.EXERCISE, "ex-1", createdLater))
    }

    @Test
    fun `an entity with no tombstone is never blocked`() {
        val registry = TombstoneRegistry()

        assertFalse(
            registry.blocksReplay(TombstoneEntityType.EXERCISE, "ex-other", deletedAt),
        )
    }

    @Test
    fun `a tombstone blocks replay repeatedly`() {
        // The guard must be stable across many replayed plans.
        val registry = TombstoneRegistry()
        registry.register(tombstone())

        repeat(5) {
            assertTrue(
                registry.blocksReplay(
                    TombstoneEntityType.EXERCISE,
                    "ex-1",
                    deletedAt.minusSeconds(60),
                ),
            )
        }
    }

    @Test
    fun `tombstones are scoped per entity type`() {
        // A routine tombstone must not block an exercise that shares the id.
        val registry = TombstoneRegistry()
        registry.register(tombstone(type = TombstoneEntityType.ROUTINE))

        assertTrue(
            registry.blocksReplay(TombstoneEntityType.ROUTINE, "ex-1", deletedAt.minusSeconds(60)),
        )
        assertFalse(
            registry.blocksReplay(TombstoneEntityType.EXERCISE, "ex-1", deletedAt.minusSeconds(60)),
        )
    }

    @Test
    fun `a registry can be seeded from persisted tombstones`() {
        val registry = TombstoneRegistry(listOf(tombstone(id = "ex-1"), tombstone(id = "ex-2")))

        assertEquals(2, registry.size)
        assertNull(registry.tombstoneFor(TombstoneEntityType.EXERCISE, "ex-3"))
    }
}
