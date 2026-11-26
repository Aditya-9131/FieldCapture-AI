package com.fieldcapture.app.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Room-backed offline-first capture queue + WorkManager scheduler.
 *
 * Delegates durable persistence, exponential-backoff retries, idempotent deduplication,
 * and retention enforcement to [SyncManager] backed by [FieldCaptureDatabase].
 */
class OfflineCaptureQueue(
    private val context: Context,
    private val coroutineScope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
) {
    private val _isOnline = MutableStateFlow(true)
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    private val database by lazy { FieldCaptureDatabase.getInstance(context) }
    private val syncManager by lazy {
        SyncManager(
            store = RoomCaptureStore(database.captureDao()),
            uploader = { entity, _ ->
                delay(150)
                UploadAck(serverAckId = "ACK-${entity.captureId}")
            },
            isNetworkAvailable = { _isOnline.value }
        )
    }

    val pendingQueueCount: StateFlow<Int>
        get() = syncManager.pendingCount

    val syncStates: StateFlow<Map<String, SyncStatus>>
        get() = syncManager.syncStates

    private var syncJob: Job? = null

    init {
        monitorNetworkChanges()
        coroutineScope.launch {
            syncManager.refreshStates()
            if (_isOnline.value) triggerQueueFlush()
        }
    }

    private fun monitorNetworkChanges() {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()

        cm?.registerNetworkCallback(request, object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                Log.i(TAG, "[NETWORK] Connectivity RESTORED. Signal online.")
                _isOnline.value = true
                triggerQueueFlush()
            }

            override fun onLost(network: Network) {
                Log.w(TAG, "[NETWORK] Connectivity LOST. Switching to 100% offline Room queue mode.")
                _isOnline.value = false
            }
        })
    }

    /**
     * Persists a newly captured field observation in Room and triggers sync if online
     * (or schedules WorkManager when offline).
     */
    fun enqueueCapture(entity: CaptureEntity) {
        coroutineScope.launch {
            syncManager.saveCapture(entity)
            Log.i(TAG, "[QUEUE] Capture persisted to Room: ${entity.captureId} (${entity.commandType}).")

            if (_isOnline.value) {
                triggerQueueFlush()
            } else {
                Log.d(TAG, "[QUEUE] Signal offline: scheduling WorkManager sync.")
                runCatching { SyncWorker.schedule(context) }
            }
        }
    }

    /**
     * Triggers asynchronous background flush when network is available.
     */
    fun triggerQueueFlush() {
        if (syncJob?.isActive == true) return
        syncJob = coroutineScope.launch {
            syncManager.syncPending()
            syncManager.applyRetentionPolicy()
        }
    }

    fun simulateOfflineMode(offline: Boolean) {
        _isOnline.value = !offline
        Log.w(TAG, "[TEST-HARNESS] Manually simulated offline mode = $offline")
        if (!offline) triggerQueueFlush()
    }

    companion object {
        const val TAG = "OfflineCaptureQueue"
    }
}
