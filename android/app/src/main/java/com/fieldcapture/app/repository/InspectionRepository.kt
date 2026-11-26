package com.fieldcapture.app.repository

import android.content.Context
import android.util.Log
import com.fieldcapture.app.capture.CaptureManager
import com.fieldcapture.app.extraction.LineItemEngine
import com.fieldcapture.app.sync.CaptureEntity
import com.fieldcapture.app.sync.OfflineCaptureQueue
import com.google.gson.Gson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import java.util.UUID

/**
 * InspectionRepository
 *
 * Single responsibility: data access and job record assembly.
 *
 * Acts as the single source of truth for the UI layer. The ViewModel
 * reads exclusively from this class — it never touches CaptureManager
 * or OfflineCaptureQueue directly.
 *
 * In a production build this would read from a Room DAO. For the current
 * implementation it wraps the in-memory structures already maintained by
 * CaptureManager and OfflineCaptureQueue so the architecture is correct
 * and easily upgraded to full Room persistence.
 */
class InspectionRepository(
    private val context: Context,
    private val captureManager: CaptureManager,
    private val offlineQueue: OfflineCaptureQueue
) {
    private val gson = Gson()

    // ── Reactive streams ──────────────────────────────────────────────────────

    /** Live list of all captured evidence records this session. */
    val captureHistory: StateFlow<List<CaptureManager.CaptureRecord>>
        get() = captureManager.captureHistory

    /** Whether the app currently has internet connectivity. */
    val isOnline: StateFlow<Boolean>
        get() = offlineQueue.isOnline

    /** Number of captures waiting to be synced to the backend. */
    val pendingSyncCount: StateFlow<Int>
        get() = offlineQueue.pendingQueueCount

    /** Non-null when the most recent capture requires a retake. */
    val pendingRetake: StateFlow<CaptureManager.RetakeRequest?>
        get() = captureManager.pendingRetake

    // ── Job record assembly ───────────────────────────────────────────────────

    /**
     * Builds a JSON job record from all captures in the current session.
     * Returns the record as a pretty-printed JSON string.
     */
    fun buildJobRecord(jobId: String = UUID.randomUUID().toString()): String {
        val history = captureManager.captureHistory.value
        val lineItems = captureManager.generateLineItems()
        val totalEstimate = lineItems.sumOf { it.totalPriceUsd }

        val jobRecord = mapOf(
            "schema_version" to "1.0",
            "job_id" to jobId,
            "created_at_utc" to System.currentTimeMillis(),
            "capture_count" to history.size,
            "captures" to history.map { rec ->
                mapOf(
                    "capture_id" to rec.captureId,
                    "timestamp_ms" to rec.timestampMs,
                    "command_type" to rec.commandType,
                    "raw_transcript" to rec.rawTranscript,
                    "image_path" to (rec.imagePath ?: ""),
                    "summary" to rec.summary,
                    "quality_passed" to rec.qualityPassed,
                    "blur_variance" to rec.blurVariance,
                    "mean_luminance" to rec.meanLuminance,
                    "framing_score" to rec.framingScore,
                    "sync_status" to rec.syncStatus
                )
            },
            "draft_line_items" to lineItems.map { li ->
                mapOf(
                    "line_item_id" to li.lineItemId,
                    "code" to li.code,
                    "description" to li.description,
                    "quantity" to li.quantity,
                    "unit" to li.unit,
                    "unit_price_usd" to li.unitPriceUsd,
                    "total_price_usd" to li.totalPriceUsd,
                    "rationale" to li.rationale
                )
            },
            "estimate_total_usd" to totalEstimate,
            "disclaimer" to "DRAFT ONLY. Not a verified quote. Field measurements are approximate."
        )

        val json = gson.toJson(jobRecord)
        Log.i(TAG, "[REPO] Job record assembled. Items: ${lineItems.size}, Total: \$$totalEstimate")
        return json
    }

    /** Summary numbers for the UI status bar. */
    data class SessionSummary(
        val captureCount: Int,
        val lineItemCount: Int,
        val estimateTotalUsd: Double,
        val pendingSyncCount: Int
    )

    fun getSessionSummary(): SessionSummary {
        val history = captureManager.captureHistory.value
        val items = captureManager.generateLineItems()
        return SessionSummary(
            captureCount = history.size,
            lineItemCount = items.size,
            estimateTotalUsd = items.sumOf { it.totalPriceUsd },
            pendingSyncCount = offlineQueue.pendingQueueCount.value
        )
    }

    /** Force-trigger a queue flush (e.g. after user manually restored network). */
    fun triggerSync() = offlineQueue.triggerQueueFlush()

    /** Simulate offline mode for testing. */
    fun simulateOffline(offline: Boolean) = offlineQueue.simulateOfflineMode(offline)

    /** Reset for a new inspection. */
    fun reset() = captureManager.reset()

    companion object {
        const val TAG = "InspectionRepository"
    }
}
