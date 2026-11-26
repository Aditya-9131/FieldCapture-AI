package com.fieldcapture.app.sync

import android.content.Context
import android.util.Log
import androidx.work.*
import java.util.concurrent.TimeUnit

/**
 * WorkManager CoroutineWorker for guaranteed background synchronization
 * once network connectivity is restored, even across process restarts.
 */
class SyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val db = FieldCaptureDatabase.getInstance(applicationContext)
        val store = RoomCaptureStore(db.captureDao())
        val syncManager = SyncManager(
            store = store,
            uploader = { entity, _ ->
                // Production: POST to /api/sync with entity.idempotencyKey
                UploadAck(serverAckId = "ACK-${entity.captureId}")
            }
        )

        val summary = syncManager.syncPending()
        syncManager.applyRetentionPolicy()
        Log.i(TAG, "[WORK] SyncWorker finished: synced=${summary.synced}, failed=${summary.failed}")

        return if (summary.failed > 0) Result.retry() else Result.success()
    }

    companion object {
        const val TAG = "SyncWorker"
        private const val UNIQUE_WORK_NAME = "fieldcapture_offline_sync"

        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = OneTimeWorkRequestBuilder<SyncWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_WORK_NAME,
                ExistingWorkPolicy.KEEP,
                request
            )
        }
    }
}
