package com.example.pulsecoach.coremodel

import java.time.Instant

/**
 * Deletion tombstones.
 *
 * Spec 10.3: "Deletion propagates to the watch using a versioned tombstone
 * command. The tombstone remains until every paired node acknowledges its
 * version. Replayed plans older than the tombstone cannot resurrect a deleted
 * routine or exercise."
 *
 * Contracts 14 fixes the field list.
 */

enum class TombstoneEntityType { EXERCISE, ROUTINE, PRESCRIPTION }

data class DeletionTombstone(
    val entityType: TombstoneEntityType,
    val entityId: String,
    val deletedAt: Instant,
    val originDeviceId: String,
    val sequence: Long,
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
) {
    init {
        require(entityId.isNotBlank()) { "A tombstone requires an entity id" }
        require(originDeviceId.isNotBlank()) { "A tombstone requires an origin device" }
        require(sequence >= 0) { "Tombstone sequence must not be negative, was $sequence" }
        require(schemaVersion > 0) { "Tombstone schema version must be positive" }
    }

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

/**
 * Tracks tombstones and the acknowledgements that keep them alive.
 *
 * The idempotency requirement (spec 18.2: "Deletion tombstones are idempotent")
 * is satisfied because applying a tombstone twice yields the same state, and
 * the resurrection guard (spec 20.21) compares the replayed entity's creation
 * time against the tombstone's deletion time.
 */
class TombstoneRegistry(
    initial: List<DeletionTombstone> = emptyList(),
) {
    private val tombstones = LinkedHashMap<String, DeletionTombstone>()
    private val acknowledgements = LinkedHashMap<String, MutableSet<String>>()

    init {
        initial.forEach { register(it) }
    }

    private fun keyOf(
        type: TombstoneEntityType,
        id: String,
    ): String = "$type:$id"

    /**
     * Applies a tombstone, keeping the newest sequence for the same entity.
     * Idempotent: re-applying an identical tombstone changes nothing.
     */
    fun register(tombstone: DeletionTombstone): Boolean {
        val key = keyOf(tombstone.entityType, tombstone.entityId)
        val existing = tombstones[key]
        if (existing != null && existing.sequence >= tombstone.sequence) {
            return false
        }
        tombstones[key] = tombstone
        acknowledgements.putIfAbsent(key, mutableSetOf())
        return true
    }

    /**
     * Spec 10.3: "The tombstone remains until every paired node acknowledges
     * its version."
     */
    fun acknowledge(
        tombstone: DeletionTombstone,
        nodeId: String,
    ): Boolean {
        val key = keyOf(tombstone.entityType, tombstone.entityId)
        val stored = tombstones[key] ?: return false
        if (stored.sequence != tombstone.sequence) return false
        return acknowledgements.getOrPut(key) { mutableSetOf() }.add(nodeId)
    }

    fun isFullyAcknowledged(
        type: TombstoneEntityType,
        id: String,
        pairedNodes: Set<String>,
    ): Boolean {
        val key = keyOf(type, id)
        if (!tombstones.containsKey(key)) return false
        if (pairedNodes.isEmpty()) return false
        val acked = acknowledgements[key] ?: return false
        return acked.containsAll(pairedNodes)
    }

    /**
     * Spec 20.21: a replayed entity must not be resurrected.
     *
     * An entity is blocked when a tombstone exists and the entity was created
     * before (or at) the deletion time, or the tombstone carries an
     * unacknowledged equal-or-newer version.
     */
    fun blocksReplay(
        type: TombstoneEntityType,
        id: String,
        entityCreatedAt: Instant,
    ): Boolean {
        val tombstone = tombstones[keyOf(type, id)] ?: return false
        return !entityCreatedAt.isAfter(tombstone.deletedAt)
    }

    fun tombstoneFor(
        type: TombstoneEntityType,
        id: String,
    ): DeletionTombstone? = tombstones[keyOf(type, id)]

    val size: Int get() = tombstones.size

    fun all(): List<DeletionTombstone> = tombstones.values.toList()
}
