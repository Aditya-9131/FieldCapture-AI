package com.fieldcapture.app

import com.fieldcapture.app.sync.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

/**
 * Automated tests for [SyncManager] covering:
 *  1. Normal upload
 *  2. Network loss during upload
 *  3. Network restoration
 *  4. Application restart with pending captures
 *  5. Duplicate upload prevention & retention policy safety
 */
class SyncManagerTest {

    private fun makeCapture(id: String, ts: Long = 1000L): CaptureEntity = CaptureEntity(
        captureId = id,
        idempotencyKey = "IDEM-$id",
        timestamp = ts,
        commandType = "CAPTURE_NAMEPLATE",
        voiceTranscript = "capture nameplate",
        localImageFilePath = "/data/local/$id.jpg",
        qualityPassed = true,
        blurVariance = 350.0,
        meanLuminance = 120.0,
        framingScore = 0.82,
        retakePrompt = null,
        extractedJsonPayload = "{\"make\":\"Rheem\"}"
    )

    @Test
    fun testNormalUpload_TransitionsToSyncedAndPreservesUntilRetentionExpires() = runTest {
        val store = InMemoryDurableCaptureStore()
        var now = 1_000_000L
        val uploadedKeys = mutableListOf<String>()

        val manager = SyncManager(
            store = store,
            uploader = { entity, key ->
                uploadedKeys.add(key)
                UploadAck("ACK-${entity.captureId}")
            },
            retentionPolicyMs = 60_000L,
            clockMs = { now }
        )

        val cap = makeCapture("CAP-001")
        assertTrue(manager.saveCapture(cap))
        assertEquals(SyncStatus.PENDING, manager.syncStates.value["CAP-001"])
        assertEquals(1, manager.pendingCount.value)

        val summary = manager.syncPending()
        assertEquals(1, summary.synced)
        assertEquals(0, summary.failed)
        assertEquals(SyncStatus.SYNCED, manager.syncStates.value["CAP-001"])
        assertEquals(0, manager.pendingCount.value)
        assertEquals(listOf("IDEM-CAP-001"), uploadedKeys)

        // Retention policy must NOT delete before expiration
        assertEquals(0, manager.applyRetentionPolicy(now + 30_000L))
        assertNotNull(store.getById("CAP-001"))

        // Retention policy deletes only after server ack + retention window elapsed
        assertEquals(1, manager.applyRetentionPolicy(now + 60_001L))
        assertNull(store.getById("CAP-001"))
    }

    @Test
    fun testNetworkLossDuringUpload_PreservesRemainingCapturesAndRetriesWithBackoff() = runTest {
        val store = InMemoryDurableCaptureStore()
        var online = true
        var callCount = 0

        val manager = SyncManager(
            store = store,
            uploader = { entity, _ ->
                callCount++
                if (callCount >= 2) {
                    online = false // simulate network drop on second item
                    throw IOException("Network unreachable")
                }
                UploadAck("ACK-${entity.captureId}")
            },
            isNetworkAvailable = { online },
            maxRetries = 1,
            baseBackoffMs = 1L
        )

        manager.saveCapture(makeCapture("CAP-A", 100L))
        manager.saveCapture(makeCapture("CAP-B", 200L))

        val summary = manager.syncPending()
        assertEquals(1, summary.synced)
        assertEquals(SyncStatus.SYNCED, manager.syncStates.value["CAP-A"])
        assertEquals(SyncStatus.FAILED, manager.syncStates.value["CAP-B"])
        assertEquals(1, manager.pendingCount.value)
        assertNotNull("Unsynced record must remain preserved locally", store.getById("CAP-B"))
    }

    @Test
    fun testNetworkRestoration_ResumesAndSyncsFailedCaptures() = runTest {
        val store = InMemoryDurableCaptureStore()
        var online = false

        val manager = SyncManager(
            store = store,
            uploader = { entity, _ ->
                if (!online) throw IOException("Offline")
                UploadAck("ACK-${entity.captureId}")
            },
            isNetworkAvailable = { online },
            baseBackoffMs = 1L
        )

        manager.saveCapture(makeCapture("CAP-OFFLINE-1"))
        val offlineSummary = manager.syncPending()
        assertEquals(0, offlineSummary.synced)
        assertEquals(1, offlineSummary.skippedOffline)
        assertEquals(SyncStatus.PENDING, manager.syncStates.value["CAP-OFFLINE-1"])

        // Connectivity returns
        online = true
        val onlineSummary = manager.syncPending()
        assertEquals(1, onlineSummary.synced)
        assertEquals(SyncStatus.SYNCED, manager.syncStates.value["CAP-OFFLINE-1"])
        assertEquals(0, manager.pendingCount.value)
    }

    @Test
    fun testApplicationRestartWithPendingCaptures_RecoversFromDurableStore() = runTest {
        val persistentStore = InMemoryDurableCaptureStore()

        // Process 1: app saves capture while offline and terminates before syncing
        val beforeCrashManager = SyncManager(
            store = persistentStore,
            uploader = { _, _ -> throw IOException("Offline") },
            isNetworkAvailable = { false }
        )
        beforeCrashManager.saveCapture(makeCapture("CAP-CRASH-1", 100L))
        beforeCrashManager.saveCapture(makeCapture("CAP-CRASH-2", 200L))
        assertEquals(2, beforeCrashManager.pendingCount.value)

        // Process 2: fresh SyncManager instance after app restart reads same Room/durable store
        val restartedManager = SyncManager(
            store = persistentStore,
            uploader = { entity, _ -> UploadAck("ACK-${entity.captureId}") },
            isNetworkAvailable = { true }
        )
        restartedManager.refreshStates()
        assertEquals(2, restartedManager.pendingCount.value)

        val summary = restartedManager.syncPending()
        assertEquals(2, summary.synced)
        assertEquals(0, restartedManager.pendingCount.value)
        assertEquals(SyncStatus.SYNCED, restartedManager.syncStates.value["CAP-CRASH-1"])
        assertEquals(SyncStatus.SYNCED, restartedManager.syncStates.value["CAP-CRASH-2"])
    }

    @Test
    fun testDuplicateUploadPrevention_IdempotentByCaptureIdAndKey() = runTest {
        val store = InMemoryDurableCaptureStore()
        var uploadAttempts = 0

        val manager = SyncManager(
            store = store,
            uploader = { entity, _ ->
                uploadAttempts++
                UploadAck("ACK-${entity.captureId}")
            }
        )

        val cap = makeCapture("CAP-DUP-1")
        assertTrue(manager.saveCapture(cap))
        assertFalse("Duplicate captureId insert must be ignored", manager.saveCapture(cap))

        manager.syncPending()
        manager.syncPending() // Second sync pass must NOT re-upload already-acked record

        assertEquals(1, uploadAttempts)
    }
}
