package com.fieldcapture.app.sync

import android.util.Log
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.TimeUnit

/**
 * Abstraction over local durable storage (Room in production; durable in-memory store in JVM tests).
 */
interface LocalCaptureStore {
    suspend fun insertIfAbsent(entity: CaptureEntity): Boolean
    suspend fun getById(captureId: String): CaptureEntity?
    suspend fun getPendingOrFailed(): List<CaptureEntity>
    suspend fun getAll(): List<CaptureEntity>
    suspend fun updateSyncState(captureId: String, status: SyncStatus, retryCount: Int, lastError: String?)
    suspend fun markSynced(captureId: String, ackId: String, syncedAt: Long, retentionExpiresAt: Long)
    suspend fun deleteExpiredSynced(nowMs: Long): Int
}

class RoomCaptureStore(private val dao: CaptureDao) : LocalCaptureStore {
    override suspend fun insertIfAbsent(entity: CaptureEntity): Boolean = dao.insertIfAbsent(entity) != -1L
    override suspend fun getById(captureId: String): CaptureEntity? = dao.getById(captureId)
    override suspend fun getPendingOrFailed(): List<CaptureEntity> = dao.getPendingOrFailed()
    override suspend fun getAll(): List<CaptureEntity> = dao.getAll()
    override suspend fun updateSyncState(captureId: String, status: SyncStatus, retryCount: Int, lastError: String?) =
        dao.updateSyncState(captureId, status.name, retryCount, lastError)
    override suspend fun markSynced(captureId: String, ackId: String, syncedAt: Long, retentionExpiresAt: Long) =
        dao.markSynced(captureId, ackId, syncedAt, retentionExpiresAt)
    override suspend fun deleteExpiredSynced(nowMs: Long): Int = dao.deleteExpiredSynced(nowMs)
}

/**
 * Durable in-memory backing store for JVM unit tests (can be shared across SyncManager
 * instances to simulate unexpected app termination and restart).
 */
class InMemoryDurableCaptureStore : LocalCaptureStore {
    private val records = linkedMapOf<String, CaptureEntity>()

    override suspend fun insertIfAbsent(entity: CaptureEntity): Boolean = synchronized(records) {
        if (records.containsKey(entity.captureId)) return@synchronized false
        records[entity.captureId] = entity
        true
    }

    override suspend fun getById(captureId: String): CaptureEntity? = synchronized(records) {
        records[captureId]
    }

    override suspend fun getPendingOrFailed(): List<CaptureEntity> = synchronized(records) {
        records.values.filter {
            it.syncStatus == SyncStatus.PENDING.name || it.syncStatus == SyncStatus.FAILED.name
        }.sortedBy { it.timestamp }
    }

    override suspend fun getAll(): List<CaptureEntity> = synchronized(records) {
        records.values.sortedBy { it.timestamp }
    }

    override suspend fun updateSyncState(captureId: String, status: SyncStatus, retryCount: Int, lastError: String?) = synchronized(records) {
        val current = records[captureId] ?: return@synchronized
        records[captureId] = current.copy(syncStatus = status.name, retryCount = retryCount, lastError = lastError)
    }

    override suspend fun markSynced(captureId: String, ackId: String, syncedAt: Long, retentionExpiresAt: Long) = synchronized(records) {
        val current = records[captureId] ?: return@synchronized
        records[captureId] = current.copy(
            syncStatus = SyncStatus.SYNCED.name,
            serverAckId = ackId,
            syncedAt = syncedAt,
            retentionExpiresAt = retentionExpiresAt,
            lastError = null
        )
    }

    override suspend fun deleteExpiredSynced(nowMs: Long): Int = synchronized(records) {
        val toDelete = records.values.filter {
            it.syncStatus == SyncStatus.SYNCED.name &&
                it.serverAckId != null &&
                it.retentionExpiresAt != null &&
                it.retentionExpiresAt <= nowMs
        }.map { it.captureId }
        toDelete.forEach { records.remove(it) }
        toDelete.size
    }
}

/**
 * Server upload transport abstraction with idempotency key support.
 */
fun interface CaptureUploader {
    suspend fun upload(entity: CaptureEntity, idempotencyKey: String): UploadAck
}

data class UploadAck(
    val serverAckId: String,
    val deduplicated: Boolean = false
)

/**
 * Offline-first SyncManager.
 *
 * Guarantees:
 *  - Every capture is durably persisted locally via [LocalCaptureStore] (Room) before any upload attempt.
 *  - Exposes live [SyncStatus] (PENDING, SYNCING, SYNCED, FAILED) per capture and total [pendingCount].
 *  - Prevents duplicate uploads via unique captureId + idempotencyKey.
 *  - Retries transient failures with exponential backoff.
 *  - Never deletes local records until server acknowledgment AND retention policy expiration.
 */
class SyncManager(
    private val store: LocalCaptureStore,
    private val uploader: CaptureUploader,
    private val isNetworkAvailable: () -> Boolean = { true },
    private val retentionPolicyMs: Long = TimeUnit.DAYS.toMillis(7),
    private val maxRetries: Int = 3,
    private val baseBackoffMs: Long = 200L,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val _syncStates = MutableStateFlow<Map<String, SyncStatus>>(emptyMap())
    val syncStates: StateFlow<Map<String, SyncStatus>> = _syncStates.asStateFlow()

    private val _pendingCount = MutableStateFlow(0)
    val pendingCount: StateFlow<Int> = _pendingCount.asStateFlow()

    /**
     * Persists a capture locally in PENDING state. Duplicate captureIds are ignored.
     */
    suspend fun saveCapture(entity: CaptureEntity): Boolean {
        val pendingEntity = entity.copy(syncStatus = SyncStatus.PENDING.name)
        val inserted = store.insertIfAbsent(pendingEntity)
        refreshStates()
        return inserted
    }

    /**
     * Synchronizes all PENDING and FAILED captures in FIFO order.
     * Stops cleanly if network drops mid-batch, preserving remaining items locally.
     */
    suspend fun syncPending(): SyncSummary {
        refreshStates()
        if (!isNetworkAvailable()) {
            return SyncSummary(synced = 0, failed = 0, skippedOffline = store.getPendingOrFailed().size)
        }

        val queue = store.getPendingOrFailed()
        var synced = 0
        var failed = 0

        for (item in queue) {
            if (!isNetworkAvailable()) {
                break
            }
            // Double-check against duplicate upload if already acked
            val latest = store.getById(item.captureId)
            if (latest?.syncStatus == SyncStatus.SYNCED.name && latest.serverAckId != null) {
                continue
            }

            var attempt = item.retryCount
            var uploaded = false

            while (attempt <= maxRetries && isNetworkAvailable()) {
                store.updateSyncState(item.captureId, SyncStatus.SYNCING, attempt, null)
                updateStateInMemory(item.captureId, SyncStatus.SYNCING)

                try {
                    val ack = uploader.upload(item, item.idempotencyKey)
                    val now = clockMs()
                    store.markSynced(
                        captureId = item.captureId,
                        ackId = ack.serverAckId,
                        syncedAt = now,
                        retentionExpiresAt = now + retentionPolicyMs
                    )
                    updateStateInMemory(item.captureId, SyncStatus.SYNCED)
                    synced++
                    uploaded = true
                    break
                } catch (e: Exception) {
                    attempt++
                    val errMsg = e.message ?: "Upload failed"
                    store.updateSyncState(item.captureId, SyncStatus.FAILED, attempt, errMsg)
                    updateStateInMemory(item.captureId, SyncStatus.FAILED)
                    runCatching { Log.w(TAG, "[SYNC] Attempt $attempt failed for ${item.captureId}: $errMsg") }

                    if (attempt <= maxRetries && isNetworkAvailable()) {
                        val backoff = baseBackoffMs * (1L shl (attempt - 1).coerceAtMost(6))
                        delay(backoff)
                    } else {
                        break
                    }
                }
            }

            if (!uploaded) {
                failed++
            }
        }

        refreshStates()
        return SyncSummary(synced = synced, failed = failed, skippedOffline = if (!isNetworkAvailable()) store.getPendingOrFailed().size else 0)
    }

    /**
     * Deletes local records ONLY if server-acknowledged AND retention period has elapsed.
     */
    suspend fun applyRetentionPolicy(nowMs: Long = clockMs()): Int {
        val deleted = store.deleteExpiredSynced(nowMs)
        refreshStates()
        return deleted
    }

    suspend fun refreshStates() {
        val all = store.getAll()
        _syncStates.value = all.associate { rec ->
            rec.captureId to runCatching { SyncStatus.valueOf(rec.syncStatus) }.getOrDefault(SyncStatus.PENDING)
        }
        _pendingCount.value = all.count { it.syncStatus != SyncStatus.SYNCED.name }
    }

    private fun updateStateInMemory(captureId: String, status: SyncStatus) {
        _syncStates.value = _syncStates.value + (captureId to status)
    }

    data class SyncSummary(
        val synced: Int,
        val failed: Int,
        val skippedOffline: Int
    )

    companion object {
        const val TAG = "SyncManager"
    }
}
