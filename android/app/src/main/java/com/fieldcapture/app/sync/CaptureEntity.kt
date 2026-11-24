package com.fieldcapture.app.sync

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Local SQLite / Room entity representing an offline capture record.
 * Stored durably on disk so zero data is lost if the app terminates or battery dies in an attic.
 */
@Entity(tableName = "offline_captures")
data class CaptureEntity(
    @PrimaryKey
    val captureId: String,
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
    val syncStatus: String, // "QUEUED", "SYNCING", "SYNCED", "FAILED_RETRY"
    val retryCount: Int = 0,
    val lastError: String? = null
)
