package com.fieldcapture.app.session

import android.content.Context
import android.util.Log
import com.fieldcapture.app.dat.DatSessionManager
import com.fieldcapture.app.device.DeviceManager
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * SessionManager
 *
 * Single responsibility: inspection session business logic.
 * Owns Start / Pause / Resume / Stop transitions and
 * coordinates with DeviceManager on drop-off recovery.
 *
 * Keeps all SDK calls delegated to DatSessionManager so this
 * class stays testable without Android framework dependencies.
 */
class SessionManager(
    private val context: Context,
    private val deviceManager: DeviceManager,
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
) {

    // ── Session phases ────────────────────────────────────────────────────────
    enum class InspectionPhase {
        IDLE,         // No active inspection
        STARTING,     // Connect + SDK init in progress
        ACTIVE,       // Tech walking; evidence capture live
        PAUSED,       // Explicitly paused by tech
        RECOVERING,   // Device dropped; auto-reconnect running
        STOPPING,     // Wrapping up and flushing queue
        COMPLETE,     // Inspection finished; job record ready
        ERROR         // Unrecoverable failure
    }

    data class SessionEvent(
        val phase: InspectionPhase,
        val message: String,
        val timestampMs: Long = System.currentTimeMillis()
    )

    // ── Reactive state ────────────────────────────────────────────────────────
    private val _phase = MutableStateFlow(InspectionPhase.IDLE)
    val phase: StateFlow<InspectionPhase> = _phase.asStateFlow()

    private val _eventLog = MutableStateFlow<List<SessionEvent>>(emptyList())
    val eventLog: StateFlow<List<SessionEvent>> = _eventLog.asStateFlow()

    private val _elapsedSeconds = MutableStateFlow(0L)
    val elapsedSeconds: StateFlow<Long> = _elapsedSeconds.asStateFlow()

    // ── Internal ──────────────────────────────────────────────────────────────
    private val datManager = DatSessionManager(context, scope)
    private var timerJob: Job? = null
    private var reconnectJob: Job? = null
    private var reconnectAttempts = 0
    private val maxReconnectAttempts = 5

    // ── Public API ────────────────────────────────────────────────────────────

    /** Begin a new inspection. Connects device and starts DAT session. */
    fun startInspection(): Result<Unit> {
        if (_phase.value !in listOf(InspectionPhase.IDLE, InspectionPhase.COMPLETE, InspectionPhase.ERROR)) {
            return Result.failure(IllegalStateException("Cannot start: current phase is ${_phase.value}"))
        }

        logEvent(InspectionPhase.STARTING, "Connecting to device…")

        val connected = deviceManager.connect()
        if (!connected) {
            logEvent(InspectionPhase.ERROR, "Device connection failed.")
            return Result.failure(RuntimeException("Device connection failed"))
        }

        datManager.initialize()
        val sessionResult = datManager.startSession()
        if (sessionResult.isFailure) {
            logEvent(InspectionPhase.ERROR, "DAT session start failed: ${sessionResult.exceptionOrNull()?.message}")
            return sessionResult.map { }
        }

        reconnectAttempts = 0
        logEvent(InspectionPhase.ACTIVE, "Inspection active. Camera and audio streaming.")
        startTimer()
        return Result.success(Unit)
    }

    /** Tech explicitly pauses walk (e.g. steps outside to get tools). */
    fun pauseInspection(reason: String = "Technician paused"): Result<Unit> {
        if (_phase.value != InspectionPhase.ACTIVE) {
            return Result.failure(IllegalStateException("Cannot pause: phase is ${_phase.value}"))
        }
        datManager.pauseSession(reason)
        timerJob?.cancel()
        logEvent(InspectionPhase.PAUSED, reason)
        return Result.success(Unit)
    }

    /** Resume after explicit pause or drop-off recovery. */
    fun resumeInspection(): Result<Unit> {
        if (_phase.value !in listOf(InspectionPhase.PAUSED, InspectionPhase.RECOVERING)) {
            return Result.failure(IllegalStateException("Cannot resume: phase is ${_phase.value}"))
        }
        datManager.resumeSession()
        logEvent(InspectionPhase.ACTIVE, "Inspection resumed.")
        startTimer()
        return Result.success(Unit)
    }

    /** Finish inspection, flush queue, produce job record. */
    fun stopInspection(): Result<Unit> {
        timerJob?.cancel()
        reconnectJob?.cancel()
        datManager.stopSession()
        deviceManager.disconnect()
        logEvent(InspectionPhase.COMPLETE, "Inspection complete. Job record ready.")
        return Result.success(Unit)
    }

    /**
     * Trigger simulated or real device drop-off.
     * Starts automatic exponential-backoff reconnection.
     */
    fun handleDeviceDropOff(reason: String = "Bluetooth LE signal lost") {
        if (_phase.value == InspectionPhase.ACTIVE) {
            logEvent(InspectionPhase.RECOVERING, "Device drop-off: $reason")
            deviceManager.signalDropOff(reason)
            timerJob?.cancel()
            startReconnection()
        }
    }

    // ── Private helpers ───────────────────────────────────────────────────────

    private fun startTimer() {
        timerJob?.cancel()
        timerJob = scope.launch {
            while (isActive) {
                delay(1000)
                _elapsedSeconds.value++
            }
        }
    }

    private fun startReconnection() {
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            while (reconnectAttempts < maxReconnectAttempts) {
                reconnectAttempts++
                val backoffMs = (1000L shl (reconnectAttempts - 1)).coerceAtMost(8000L)
                Log.w(TAG, "[SESSION] Reconnect attempt #$reconnectAttempts in ${backoffMs}ms")
                delay(backoffMs)

                // In production: re-query Wearables.registrationState here
                val recovered = deviceManager.connect() // mock always succeeds
                if (recovered) {
                    deviceManager.signalRecovered()
                    datManager.resumeSession()
                    logEvent(InspectionPhase.ACTIVE, "Device recovered (attempt #$reconnectAttempts). Session continuing.")
                    reconnectAttempts = 0
                    startTimer()
                    return@launch
                }
            }
            logEvent(InspectionPhase.ERROR, "Recovery failed after $maxReconnectAttempts attempts. Manual restart required.")
        }
    }

    private fun logEvent(phase: InspectionPhase, message: String) {
        _phase.value = phase
        val event = SessionEvent(phase, message)
        _eventLog.value = (_eventLog.value + event).takeLast(50) // keep last 50 events
        Log.i(TAG, "[SESSION] $phase — $message")
    }

    companion object {
        const val TAG = "SessionManager"
    }
}
