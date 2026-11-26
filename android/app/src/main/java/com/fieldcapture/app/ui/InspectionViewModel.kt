package com.fieldcapture.app.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fieldcapture.app.camera.CameraManager
import com.fieldcapture.app.capture.CaptureManager
import com.fieldcapture.app.device.DeviceManager
import com.fieldcapture.app.repository.InspectionRepository
import com.fieldcapture.app.session.SessionManager
import com.fieldcapture.app.sync.OfflineCaptureQueue
import com.fieldcapture.app.voice.AudioSourceManager
import com.fieldcapture.app.voice.VoiceCommandEngine
import com.fieldcapture.app.voice.VoiceCommandParser
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

/**
 * InspectionViewModel
 *
 * Bridge between the UI layer and the domain layer.
 *
 * Architecture (UI reads ONLY from this ViewModel — never from managers directly):
 *
 *   UI
 *    ↕ StateFlow / fun
 *   InspectionViewModel
 *    ├─ SessionManager  → DeviceManager → DatSessionManager
 *    ├─ CameraManager
 *    ├─ CaptureManager  → FieldExtractor, LineItemEngine
 *    ├─ InspectionRepository → OfflineCaptureQueue
 *    └─ VoiceCommandEngine  → SpeechRecognizer + TTS + VoiceCommandParser
 *
 * Voice flow (hands-free):
 *   VoiceCommandEngine.SpeechRecognizer
 *       → VoiceCommandParser.parse()
 *       → onVoiceResult()   ← called on engine callback
 *       → CaptureManager.processCommand()
 *       → _techFeedback / _voiceState updated for UI
 *       → TTS speaks confirmation (engine handles this internally)
 */
class InspectionViewModel(application: Application) : AndroidViewModel(application) {

    // ── Domain layer instantiation ────────────────────────────────────────────
    val deviceManager   = DeviceManager(application)
    val sessionManager  = SessionManager(application, deviceManager, viewModelScope)
    val cameraManager   = CameraManager(application, deviceManager)
    private val offlineQueue    = OfflineCaptureQueue(application)
    private val captureManager  = CaptureManager(application, cameraManager, offlineQueue)
    val repository      = InspectionRepository(application, captureManager, offlineQueue)
    private val audioSourceManager = AudioSourceManager(application)

    /** VoiceCommandEngine — owns SpeechRecognizer + TTS lifecycle. */
    private val voiceEngine = VoiceCommandEngine(
        context  = application,
        onResult = ::onVoiceResult
    )

    // ── UI state exposed to Composable screens ────────────────────────────────

    val inspectionPhase: StateFlow<SessionManager.InspectionPhase> = sessionManager.phase
    val connectionState: StateFlow<DeviceManager.ConnectionState>  = deviceManager.connectionState
    val deviceInfo: StateFlow<DeviceManager.DeviceInfo?>           = deviceManager.deviceInfo
    val elapsedSeconds: StateFlow<Long>                            = sessionManager.elapsedSeconds
    val isOnline: StateFlow<Boolean>                               = repository.isOnline
    val pendingSyncCount: StateFlow<Int>                           = repository.pendingSyncCount
    val captureHistory: StateFlow<List<CaptureManager.CaptureRecord>> = repository.captureHistory
    val pendingRetake: StateFlow<CaptureManager.RetakeRequest?>    = repository.pendingRetake
    val isStreaming: StateFlow<Boolean>                            = cameraManager.isStreaming
    val cameraSource: StateFlow<CameraManager.CameraSource>        = cameraManager.activeSource
    val sessionEventLog: StateFlow<List<SessionManager.SessionEvent>> = sessionManager.eventLog

    /** Current voice engine state (IDLE / LISTENING / PROCESSING / ERROR). */
    val voiceEngineState: StateFlow<VoiceCommandEngine.EngineState> = voiceEngine.engineState

    /** Last raw transcript heard by SpeechRecognizer. */
    val lastTranscript: StateFlow<String> = voiceEngine.lastTranscript

    /** Last structured ParseResult produced by VoiceCommandParser. */
    val lastParseResult: StateFlow<VoiceCommandParser.ParseResult?> = voiceEngine.lastResult

    /** Short feedback string displayed + spoken to technician. */
    private val _techFeedback = MutableStateFlow("Ready. Start inspection and speak a command.")
    val techFeedback: StateFlow<String> = _techFeedback.asStateFlow()

    /** Active audio route (phone mic / glasses HFP). */
    private val _audioRoute = MutableStateFlow(
        audioSourceManager.determineBestAudioSource(isMockDeviceActive = true)
    )
    val audioRoute: StateFlow<AudioSourceManager.ActiveAudioRoute> = _audioRoute.asStateFlow()

    /** Error banner (non-null = show banner in UI). */
    private val _errorBanner = MutableStateFlow<String?>(null)
    val errorBanner: StateFlow<String?> = _errorBanner.asStateFlow()

    // ── Inspection lifecycle ──────────────────────────────────────────────────

    fun onStartInspection() {
        viewModelScope.launch {
            repository.reset()
            val result = sessionManager.startInspection()
            if (result.isFailure) {
                _errorBanner.value = "Start failed: ${result.exceptionOrNull()?.message}"
                return@launch
            }
            // Update audio route based on device connection mode
            val isMock = deviceManager.connectionState.value ==
                         DeviceManager.ConnectionState.CONNECTED_MOCK
            _audioRoute.value = audioSourceManager.determineBestAudioSource(isMock)

            // Start hands-free voice listening
            voiceEngine.startListening()
            _techFeedback.value = "Inspection active. Speak: 'capture nameplate', 'capture damage', or 'note:'"
            _errorBanner.value = null
        }
    }

    fun onPauseInspection() {
        viewModelScope.launch {
            val result = sessionManager.pauseInspection("Tech paused walk")
            if (result.isFailure) {
                _errorBanner.value = result.exceptionOrNull()?.message
            } else {
                voiceEngine.pauseListening()
                _techFeedback.value = "Walk paused. Tap Resume when ready."
            }
        }
    }

    fun onResumeInspection() {
        viewModelScope.launch {
            val result = sessionManager.resumeInspection()
            if (result.isFailure) {
                _errorBanner.value = result.exceptionOrNull()?.message
            } else {
                voiceEngine.startListening()
                _techFeedback.value = "Walk resumed. Listening…"
            }
        }
    }

    fun onStopInspection() {
        viewModelScope.launch {
            voiceEngine.stopListening()
            cameraManager.stopCamera()
            sessionManager.stopInspection()
            _techFeedback.value = "Inspection complete. Job record ready."
        }
    }

    fun onSimulateDropOff() {
        sessionManager.handleDeviceDropOff("Simulated RF attenuation in crawlspace")
        _techFeedback.value = "Device dropped. Auto-reconnecting…"
    }

    fun onToggleOffline() {
        val current = isOnline.value
        repository.simulateOffline(current)
        _techFeedback.value = if (current) "Simulated offline. Captures queuing locally."
                              else "Network restored. Flushing queue…"
    }

    // ── Voice ─────────────────────────────────────────────────────────────────

    /**
     * Called by VoiceCommandEngine on every parse result (runs on main thread).
     * Delegates to CaptureManager; never touches UI directly.
     */
    private fun onVoiceResult(result: VoiceCommandParser.ParseResult) {
        Log.d(TAG, "[VM] Voice result: ${result::class.simpleName} | '${result.rawTranscript.take(60)}'")
        _techFeedback.value = "Heard: \"${result.rawTranscript.take(50)}\""

        // Guard: only process commands when inspection is ACTIVE
        if (inspectionPhase.value != SessionManager.InspectionPhase.ACTIVE) {
            if (result !is VoiceCommandParser.ParseResult.Unrecognized) {
                _techFeedback.value = "Start the inspection first."
            }
            return
        }

        captureManager.processCommand(result) { feedback ->
            _techFeedback.value = feedback
        }
    }

    /**
     * Manual transcript injection — used by the UI text field (mock/testing path)
     * and for replaying recorded audio files.
     */
    fun onManualTranscript(transcript: String) {
        voiceEngine.injectTranscript(transcript)
    }

    fun clearError() {
        _errorBanner.value = null
    }

    fun buildJobRecord(): String = repository.buildJobRecord()

    fun getSessionSummary(): InspectionRepository.SessionSummary = repository.getSessionSummary()

    override fun onCleared() {
        super.onCleared()
        voiceEngine.stopListening()
        cameraManager.stopCamera()
    }

    companion object {
        const val TAG = "InspectionViewModel"
    }
}
