package com.fieldcapture.app.sync

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.UUID

enum class SyncStatus {
    PENDING,
    SYNCING,
    SYNCED,
    FAILED
}

/**
 * Local SQLite / Room entity representing an offline-first capture record.
 * Stored durably on disk so zero data is lost if the app closes unexpectedly.
 * Nothing is deleted locally until server acknowledgment + retention policy expiration.
 */
@Entity(tableName = "offline_captures")
data class CaptureEntity(
    @PrimaryKey
    val captureId: String,
    val idempotencyKey: String = UUID.randomUUID().toString(),
    val timestamp: Long,
    val commandType: String,
    val voiceTranscript: String,
    val localImageFilePath: String,
    val qualityPassed: Boolean,
    val blurVariance: Double,
    val meanLuminance: Double,
    val framingScore: Double,
    val retakePrompt: String?,
    val extractedJsonPayload: String,
    val syncStatus: String = SyncStatus.PENDING.name, // PENDING | SYNCING | SYNCED | FAILED
    val retryCount: Int = 0,
    val lastError: String? = null,
    val serverAckId: String? = null,
    val syncedAt: Long? = null,
    val retentionExpiresAt: Long? = null
)
