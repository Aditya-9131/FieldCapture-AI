package com.fieldcapture.app.sync

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CaptureDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(entity: CaptureEntity): Long

    @Query("SELECT * FROM offline_captures WHERE captureId = :captureId LIMIT 1")
    suspend fun getById(captureId: String): CaptureEntity?

    @Query("SELECT * FROM offline_captures WHERE syncStatus IN ('PENDING', 'FAILED') ORDER BY timestamp ASC")
    suspend fun getPendingOrFailed(): List<CaptureEntity>

    @Query("SELECT * FROM offline_captures ORDER BY timestamp ASC")
    suspend fun getAll(): List<CaptureEntity>

    @Query("SELECT * FROM offline_captures ORDER BY timestamp ASC")
    fun observeAll(): Flow<List<CaptureEntity>>

    @Query("SELECT COUNT(*) FROM offline_captures WHERE syncStatus != 'SYNCED'")
    fun observePendingCount(): Flow<Int>

    @Query(
        "UPDATE offline_captures SET syncStatus = :status, retryCount = :retryCount, lastError = :lastError " +
            "WHERE captureId = :captureId"
    )
    suspend fun updateSyncState(
        captureId: String,
        status: String,
        retryCount: Int,
        lastError: String?
    )

    @Query(
        "UPDATE offline_captures SET syncStatus = 'SYNCED', serverAckId = :ackId, " +
            "syncedAt = :syncedAt, retentionExpiresAt = :retentionExpiresAt, lastError = NULL " +
            "WHERE captureId = :captureId"
    )
    suspend fun markSynced(
        captureId: String,
        ackId: String,
        syncedAt: Long,
        retentionExpiresAt: Long
    )

    /**
     * Retention policy enforcement: ONLY deletes records that have been
     * acknowledged by the server AND whose retention window has expired.
     */
    @Query(
        "DELETE FROM offline_captures WHERE syncStatus = 'SYNCED' " +
            "AND serverAckId IS NOT NULL AND retentionExpiresAt IS NOT NULL AND retentionExpiresAt <= :nowMs"
    )
    suspend fun deleteExpiredSynced(nowMs: Long): Int
}
