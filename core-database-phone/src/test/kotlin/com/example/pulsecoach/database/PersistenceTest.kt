package com.example.pulsecoach.database

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Spec 10.1, spec 18.2, spec 18.3, spec 20.21: phone persistence.
 */
class PersistenceTest : DatabaseTestBase() {
    // =================================================================
    // 18.2 Idempotent ingest
    // =================================================================

    /** S 18.2: "completed-session ingest is idempotent." */
    @Test
    fun `completed session ingest is idempotent`() {
        val dao = database.syncReceiptDao()
        assertTrue(dao.insert(syncReceipt("session-1:v1")) > 0, "The first insert failed")
        // The unique index rejects the duplicate rather than adding a row.
        assertEquals(-1L, dao.insert(syncReceipt("session-1:v1")), "A duplicate was inserted")
        assertEquals(1, dao.count())
    }

    /** S 18.2: a distinct idempotency key still inserts. */
    @Test
    fun `a distinct idempotency key inserts a second receipt`() {
        val dao = database.syncReceiptDao()
        assertTrue(dao.insert(syncReceipt("session-1:v1")) > 0)
        assertEquals(1, dao.count())

        assertTrue(dao.insert(syncReceipt("session-2:v1", entityId = "session-2")) > 0)
        assertEquals(2, dao.count())
    }

    /** S 18.2: an import receipt is keyed by source record. */
    @Test
    fun `an import receipt is deduplicated by source record`() {
        val dao = database.importReceiptDao()
        val receipt =
            ImportReceiptEntity(
                receiptId = "r1",
                source = "HEALTH_CONNECT",
                sourceRecordId = "hc-1",
                contentFingerprint = "fp-1",
                outcome = "APPLIED",
                createdAtEpochMillis = now.toEpochMilli(),
            )
        assertEquals(1L, dao.insert(receipt))
        assertEquals(-1L, dao.insert(receipt.copy(receiptId = "r2")))
        assertEquals(1, dao.count())
        assertNotNull(dao.find("HEALTH_CONNECT", "hc-1"))
    }

    /** S 10.2 / S 18.2: "a session is retained until phone acknowledgement." */
    @Test
    fun `a session is retained until phone acknowledgement`() {
        val dao = database.syncReceiptDao()
        dao.insert(syncReceipt("session-1:v1"))
        assertNull(dao.find("session-1:v1")!!.acknowledgedAtEpochMillis, "Not yet acknowledged")

        dao.acknowledge("session-1:v1", now.toEpochMilli())
        assertNotNull(dao.find("session-1:v1")!!.acknowledgedAtEpochMillis, "Acknowledged")
    }

    /** S 18.2: acknowledging one receipt does not acknowledge another. */
    @Test
    fun `acknowledgement is per receipt`() {
        val dao = database.syncReceiptDao()
        dao.insert(syncReceipt("k1"))
        dao.insert(syncReceipt("k2", entityId = "session-2"))
        dao.acknowledge("k1", now.toEpochMilli())
        assertNull(dao.find("k2")!!.acknowledgedAtEpochMillis)
    }

    // =================================================================
    // 18.3 Plan acknowledgement
    // =================================================================

    /** S 18.3: "a plan must be acknowledged before it can be started." */
    @Test
    fun `a plan is unacknowledged until it is explicitly acknowledged`() {
        val dao = database.planDao()
        dao.insert(
            PlanSnapshotEntity(
                planId = "plan-1",
                routineId = "routine-1",
                planJson = "{}",
                version = 1,
                acknowledgedAtEpochMillis = null,
                createdAtEpochMillis = now.toEpochMilli(),
            ),
        )
        assertNull(dao.byId("plan-1")!!.acknowledgedAtEpochMillis)

        dao.acknowledge("plan-1", now.toEpochMilli())
        assertNotNull(dao.byId("plan-1")!!.acknowledgedAtEpochMillis)
    }

    // =================================================================
    // 20.21 Prescription snapshots
    // =================================================================

    /** S 18.2 / S 20.21: "routine edits do not alter completed prescription snapshots." */
    @Test
    fun `editing a routine does not alter an earlier prescription version`() {
        val dao = database.routineDao()
        dao.upsert(routine("routine-1", version = 1))
        dao.upsertPrescriptions(listOf(prescription("p1", "routine-1", version = 1, targetReps = 8)))

        // The routine is edited: a new version is written.
        dao.upsert(routine("routine-1", version = 2))
        dao.upsertPrescriptions(listOf(prescription("p2", "routine-1", version = 2, targetReps = 12)))

        // Version 1 is untouched, which is what makes an old session renderable.
        val v1 = dao.prescriptionsForVersion("routine-1", version = 1)
        assertEquals(1, v1.size)
        assertEquals(8, v1.single().targetReps)

        val v2 = dao.prescriptionsForVersion("routine-1", version = 2)
        assertEquals(12, v2.single().targetReps)
    }

    /** S 10.3: a tombstoned routine is not offered as active. */
    @Test
    fun `a tombstoned routine is excluded from the active list`() {
        val dao = database.routineDao()
        dao.upsert(routine("routine-1"))
        dao.upsert(routine("routine-2", deletedAt = now))
        assertEquals(listOf("routine-1"), dao.active().map { it.routineId })
    }

    /** S 10.3: a deleted exercise remains readable so history can render it. */
    @Test
    fun `a tombstoned exercise remains readable`() {
        val dao = database.exerciseDao()
        dao.upsertAll(listOf(exercise("bench-press", deletedAt = now)))
        assertNotNull(dao.byId("bench-press"))
        assertEquals(listOf("bench-press"), dao.tombstoned().map { it.exerciseId })
    }

    // =================================================================
    // 10.3 Deletion
    // =================================================================

    /** S 10.3: "deleting one workout removes only that workout." */
    @Test
    fun `deleting one workout removes only that workout`() {
        val dao = database.sessionDao()
        dao.insertSession(session("s1"))
        dao.insertSession(session("s2"))
        dao.deleteById("s1")
        assertEquals(listOf("s2"), dao.all().map { it.sessionId })
    }

    /** S 10.3: a cascade removes the session's blocks and sets with it. */
    @Test
    fun `deleting a session cascades to its blocks and sets`() {
        val dao = database.sessionDao()
        dao.insertSession(session("s1"))
        dao.insertBlocks(listOf(block("b1", "s1")))
        dao.insertSets(listOf(strengthSet("set1", "b1")))

        dao.deleteById("s1")
        assertTrue(dao.blocksFor("s1").isEmpty(), "Blocks outlived their session")
        assertTrue(dao.setsFor("b1").isEmpty(), "Sets outlived their block")
    }

    /** S 10.3: "delete all local history" removes every session. */
    @Test
    fun `deleting all history removes every session`() {
        val dao = database.sessionDao()
        dao.insertSession(session("s1"))
        dao.insertSession(session("s2"))
        dao.deleteAll()
        assertEquals(0, dao.count())
    }

    /** S 10.3: deleting all history preserves the profile. */
    @Test
    fun `deleting all history preserves the profile`() {
        database.profileDao().upsert(
            UserProfileEntity(
                profileId = "profile-1",
                displayName = "heM",
                trainingGoal = "GENERAL_FITNESS",
                experienceLevel = "BEGINNER",
                zoneConfigurationJson = null,
                updatedAtEpochMillis = now.toEpochMilli(),
            ),
        )
        val sessionDao = database.sessionDao()
        sessionDao.insertSession(session("s1"))
        sessionDao.deleteAll()

        assertNotNull(database.profileDao().current(), "The profile must survive a history wipe")
        assertEquals(0, sessionDao.count())
    }

    // =================================================================
    // 12.1 Unknown duration
    // =================================================================

    /** C 12.1: "unknown duration is omitted from history rather than shown as zero." */
    @Test
    fun `an unknown duration round trips as null`() {
        val dao = database.sessionDao()
        dao.insertSession(session("s1", durationSeconds = null))
        assertNull(dao.byId("s1")!!.durationSeconds, "An unknown duration became a number")
    }

    /** C 12.1: a known duration is preserved exactly. */
    @Test
    fun `a known duration round trips unchanged`() {
        val dao = database.sessionDao()
        dao.insertSession(session("s1", durationSeconds = 2_745L))
        assertEquals(2_745L, dao.byId("s1")!!.durationSeconds)
    }

    // =================================================================
    // History ordering
    // =================================================================

    /** C 12.1: "history is chronological." */
    @Test
    fun `history is returned newest first`() {
        val dao = database.sessionDao()
        dao.insertSession(session("older", completedAt = now.minusSeconds(86_400)))
        dao.insertSession(session("newer", completedAt = now))
        assertEquals(listOf("newer", "older"), dao.all().map { it.sessionId })
    }

    // =================================================================
    // Metric samples
    // =================================================================

    /** S 6.5: raw samples are bounded and ordered by time. */
    @Test
    fun `metric samples are returned in time order`() {
        val dao = database.metricDao()
        dao.insertAll(
            listOf(
                sample("m2", at = now.plusSeconds(1)),
                sample("m1", at = now),
            ),
        )
        assertEquals(listOf("m1", "m2"), dao.forSession("s1").map { it.sampleId })
    }

    /** S 6.5: raw samples older than the cutoff are deletable. */
    @Test
    fun `raw samples older than the retention window are deleted`() {
        val dao = database.metricDao()
        dao.insertAll(
            listOf(
                sample("old", at = now.minusSeconds(31 * 86_400L)),
                sample("recent", at = now.minusSeconds(86_400L)),
            ),
        )
        val deleted = dao.deleteOlderThan(RetentionPolicy.rawSampleCutoff(now).toEpochMilli())
        assertEquals(1, deleted)
        assertEquals(listOf("recent"), dao.forSession("s1").map { it.sampleId })
    }

    /** S 6.5: a sample exactly at the cutoff is retained. */
    @Test
    fun `a sample exactly at the cutoff is retained`() {
        val dao = database.metricDao()
        val cutoff = RetentionPolicy.rawSampleCutoff(now)
        dao.insertAll(listOf(sample("edge", at = cutoff)))
        // The query deletes strictly older rows, so the boundary survives.
        assertEquals(0, dao.deleteOlderThan(cutoff.toEpochMilli()))
        assertEquals(1, dao.count())
    }

    private fun sample(
        id: String,
        at: java.time.Instant,
    ) = MetricSampleEntity(
        sampleId = id,
        sessionId = "s1",
        metricKind = "HEART_RATE",
        value = 140.0,
        unit = "BPM",
        recordedAtEpochMillis = at.toEpochMilli(),
        sourceTimestampEpochMillis = at.toEpochMilli(),
    )

    // =================================================================
    // Cue log
    // =================================================================

    /** S 10.1: the cue log records outcome and playback status per session. */
    @Test
    fun `cue log entries are stored in sequence order`() {
        val dao = database.cueLogDao()
        dao.insertAll(
            listOf(
                cueLog("c2", sequence = 2),
                cueLog("c1", sequence = 1),
            ),
        )
        assertEquals(listOf("c1", "c2"), dao.forSession("s1").map { it.cueId })
    }

    private fun cueLog(
        id: String,
        sequence: Long,
    ) = CueLogEntity(
        cueId = id,
        sessionId = "s1",
        sequence = sequence,
        kind = "SET_COMPLETED",
        priorityRank = 3,
        spokenAtEpochMillis = now.toEpochMilli(),
        outcome = "SPOKEN",
        createdAtEpochMillis = now.toEpochMilli(),
    )

    // =================================================================
    // Strength sets and effort
    // =================================================================

    /** Contracts 8: RIR 0 is a valid value and must survive the round trip. */
    @Test
    fun `a zero RIR round trips as zero not null`() {
        val dao = database.sessionDao()
        dao.insertSession(session("s1"))
        dao.insertBlocks(listOf(block("b1", "s1")))
        dao.insertSets(listOf(strengthSet("set1", "b1").copy(rir = 0.0)))
        assertEquals(0.0, dao.setsFor("b1").single().rir)
    }

    /** Contracts 8: an unrated set stores null, not zero. */
    @Test
    fun `an unrated set stores null effort`() {
        val dao = database.sessionDao()
        dao.insertSession(session("s1"))
        dao.insertBlocks(listOf(block("b1", "s1")))
        dao.insertSets(listOf(strengthSet("set1", "b1").copy(rir = null)))
        assertNull(dao.setsFor("b1").single().rir)
    }

    /** Spec 10.1: an unchecked set is stored with its incomplete status. */
    @Test
    fun `an unchecked set is stored as incomplete`() {
        val dao = database.sessionDao()
        dao.insertSession(session("s1"))
        dao.insertBlocks(listOf(block("b1", "s1")))
        dao.insertSets(listOf(strengthSet("set1", "b1", isCompleted = false, completedReps = null)))
        assertEquals(false, dao.setsFor("b1").single().isCompleted)
    }

    /** Contracts 9: the two PR flags are independent columns. */
    @Test
    fun `the load and estimated one rep max PR flags are independent`() {
        val dao = database.sessionDao()
        dao.insertSession(session("s1"))
        dao.insertBlocks(listOf(block("b1", "s1")))
        dao.insertSets(
            listOf(
                strengthSet("set1", "b1", setIndex = 0).copy(isLoadPr = true, isEstimatedOneRepMaxPr = false),
                strengthSet("set2", "b1", setIndex = 1).copy(isLoadPr = false, isEstimatedOneRepMaxPr = true),
            ),
        )
        val sets = dao.setsFor("b1")
        assertEquals(true, sets[0].isLoadPr)
        assertEquals(false, sets[0].isEstimatedOneRepMaxPr)
        assertEquals(false, sets[1].isLoadPr)
        assertEquals(true, sets[1].isEstimatedOneRepMaxPr)
    }
}
