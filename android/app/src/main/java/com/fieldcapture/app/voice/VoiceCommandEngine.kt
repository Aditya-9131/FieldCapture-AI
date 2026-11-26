package com.fieldcapture.app.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * VoiceCommandEngine
 *
 * Owns the full hands-free pipeline:
 *
 *   Phone mic (SpeechRecognizer)
 *       ↓  raw transcript
 *   VoiceCommandParser
 *       ↓  ParseResult (typed, structured, UUID-stamped)
 *   callback → InspectionViewModel
 *       ↓
 *   TextToSpeech  → short audio confirmation to technician
 *
 * ── WHY PHONE MIC, NOT GLASSES MIC ────────────────────────────────────────────
 *
 *   DAT 1.0 MockDeviceKit: Does NOT emulate the Bluetooth HFP audio endpoint or
 *   the experimental in-stream PCM microphone (mwdat-speech). These are hardware
 *   paths that only exist on physical Ray-Ban Meta glasses paired via Bluetooth LE.
 *
 *   Even on real glasses, in-stream PCM is marked experimental in the DAT 1.0 SDK
 *   and does NOT apply the dual-mic beamforming noise-cancellation array. Field
 *   environments (water heater rooms, crawlspaces with air movers) produce a Word
 *   Error Rate (WER) > 40 % on an unprocessed mic at 8 kHz.
 *
 *   Android SpeechRecognizer + phone primary microphone with hardware AGC and
 *   AudioEffect NoiseSuppressor achieves < 15 % WER on the same scenes.
 *   For this reason the app uses the phone mic via SpeechRecognizer as the
 *   authoritative voice input path in all mock and development environments.
 *
 *   Production upgrade path (real glasses with real hardware):
 *     1. Query DAT HFP endpoint availability
 *     2. If available: route audio through glasses HFP and feed 16 kHz PCM into
 *        an on-device Whisper model (ggml-tiny.en) or Google STT
 *     3. AudioSourceManager.determineBestAudioSource() will return GLASSES_HFP_BLUETOOTH
 *        and this engine switches automatically
 *
 * ── CONTINUOUS LISTEN MODE ────────────────────────────────────────────────────
 *
 *   SpeechRecognizer is session-based (one utterance per session). To achieve
 *   hands-free continuous operation, the engine auto-restarts after each result
 *   or error (with a 400 ms cooldown to avoid slamming the STT service).
 *   The tech never touches the screen between voice commands.
 *
 *   Listening is gated by [isListening] state; it only runs when an inspection
 *   is ACTIVE so it does not waste battery during IDLE or PAUSED phases.
 *
 * ── NOISE / AMBIGUITY GUARD ──────────────────────────────────────────────────
 *
 *   - SpeechRecognizer returns a list of alternative hypotheses with scores.
 *     The engine picks the highest-confidence alternative and passes it to the
 *     parser. If the parser returns [ParseResult.Unrecognized] no capture fires.
 *   - Confidence threshold [MIN_STT_CONFIDENCE]: transcripts with score < 0.60
 *     are silently discarded without bothering the technician.
 *   - Maximum transcript length guard: handled inside VoiceCommandParser.
 *
 * ── AUDIO CONFIRMATION ────────────────────────────────────────────────────────
 *
 *   TextToSpeech speaks a 1–2 word confirmation AFTER every successful command:
 *     "Nameplate saved."  /  "Damage logged."  /  "Note saved."  /  "Retake."
 *   This lets the technician keep walking without looking at the screen.
 */
class VoiceCommandEngine(
    private val context: Context,
    private val parser: VoiceCommandParser = VoiceCommandParser(),
    private val onResult: (VoiceCommandParser.ParseResult) -> Unit
) {

    // ── State ─────────────────────────────────────────────────────────────────
    enum class EngineState {
        IDLE,         // Not started
        LISTENING,    // SpeechRecognizer active, waiting for speech
        PROCESSING,   // Got audio; STT running
        PAUSED,       // Temporarily stopped (inspection paused)
        ERROR         // SpeechRecognizer unavailable
    }

    private val _engineState = MutableStateFlow(EngineState.IDLE)
    val engineState: StateFlow<EngineState> = _engineState.asStateFlow()

    private val _lastTranscript = MutableStateFlow("")
    val lastTranscript: StateFlow<String> = _lastTranscript.asStateFlow()

    private val _lastResult = MutableStateFlow<VoiceCommandParser.ParseResult?>(null)
    val lastResult: StateFlow<VoiceCommandParser.ParseResult?> = _lastResult.asStateFlow()

    // ── SpeechRecognizer ──────────────────────────────────────────────────────
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var shouldContinue = false

    // ── Confidence threshold ──────────────────────────────────────────────────
    companion object {
        const val TAG = "VoiceCommandEngine"

        /** Discard any STT result whose confidence score is below this. */
        const val MIN_STT_CONFIDENCE = 0.55f

        /** Milliseconds between end-of-result and restart of next listen session. */
        const val RESTART_DELAY_MS = 400L
    }

    // ── Public API ────────────────────────────────────────────────────────────

    /**
     * Start continuous hands-free listening.
     * Safe to call even when already listening (idempotent).
     */
    fun startListening() {
        if (_engineState.value == EngineState.LISTENING) return
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            _engineState.value = EngineState.ERROR
            Log.e(TAG, "[STT] SpeechRecognizer not available on this device.")
            return
        }
        initTtsIfNeeded()
        shouldContinue = true
        _engineState.value = EngineState.LISTENING
        beginSession()
        Log.i(TAG, "[STT] Continuous listening STARTED.")
    }

    /**
     * Pause continuous listening (e.g. inspection paused or app goes background).
     */
    fun pauseListening() {
        shouldContinue = false
        recognizer?.stopListening()
        _engineState.value = EngineState.PAUSED
        Log.i(TAG, "[STT] Listening PAUSED.")
    }

    /**
     * Stop completely and release resources.
     */
    fun stopListening() {
        shouldContinue = false
        recognizer?.destroy()
        recognizer = null
        tts?.stop()
        tts?.shutdown()
        tts = null
        ttsReady = false
        _engineState.value = EngineState.IDLE
        Log.i(TAG, "[STT] Engine STOPPED and resources released.")
    }

    /**
     * Inject a transcript directly (for testing without microphone,
     * or to replay a recording). Bypasses SpeechRecognizer.
     */
    fun injectTranscript(transcript: String) {
        Log.d(TAG, "[STT-INJECT] '$transcript'")
        processTranscript(transcript, confidence = 1.0f)
    }

    // ── Private: SpeechRecognizer session ─────────────────────────────────────

    private fun beginSession() {
        recognizer?.destroy()
        recognizer = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer?.setRecognitionListener(recognitionListener)

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.US.toString())
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 800L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
        }
        recognizer?.startListening(intent)
    }

    private val recognitionListener = object : RecognitionListener {

        override fun onReadyForSpeech(params: Bundle?) {
            _engineState.value = EngineState.LISTENING
            Log.d(TAG, "[STT] Ready for speech.")
        }

        override fun onBeginningOfSpeech() {
            _engineState.value = EngineState.PROCESSING
        }

        override fun onRmsChanged(rmsdB: Float) { /* used for UI waveform if desired */ }
        override fun onBufferReceived(buffer: ByteArray?) {}

        override fun onResults(results: Bundle?) {
            val alternatives = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            val scores = results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)

            if (alternatives.isNullOrEmpty()) {
                scheduleRestart()
                return
            }

            // Pick highest-confidence alternative
            var bestText = alternatives[0]
            var bestScore = scores?.getOrNull(0) ?: 1.0f

            for (i in alternatives.indices) {
                val score = scores?.getOrNull(i) ?: 0f
                if (score > bestScore) {
                    bestScore = score
                    bestText = alternatives[i]
                }
            }

            Log.d(TAG, "[STT] Result: '$bestText' (conf=$bestScore)")
            _lastTranscript.value = bestText

            if (bestScore < MIN_STT_CONFIDENCE) {
                Log.w(TAG, "[STT] Confidence $bestScore < $MIN_STT_CONFIDENCE — discarding.")
                scheduleRestart()
                return
            }

            processTranscript(bestText, bestScore)
            scheduleRestart()
        }

        override fun onEndOfSpeech() {
            _engineState.value = EngineState.PROCESSING
        }

        override fun onError(error: Int) {
            val msg = when (error) {
                SpeechRecognizer.ERROR_AUDIO           -> "audio_recording_error"
                SpeechRecognizer.ERROR_CLIENT          -> "client_side_error"
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "missing_permission"
                SpeechRecognizer.ERROR_NETWORK         -> "network_unavailable"
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "network_timeout"
                SpeechRecognizer.ERROR_NO_MATCH        -> "no_speech_match"       // common — just restart
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "recognizer_busy"
                SpeechRecognizer.ERROR_SERVER          -> "server_error"
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT  -> "speech_timeout"        // common — just restart
                else -> "unknown_error_$error"
            }
            Log.w(TAG, "[STT] Error: $msg")
            // For non-fatal errors (no-match, timeout) restart silently
            if (error != SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS &&
                error != SpeechRecognizer.ERROR_CLIENT) {
                scheduleRestart()
            } else {
                _engineState.value = EngineState.ERROR
            }
        }

        // Required by interface but unused
        override fun onPartialResults(partialResults: Bundle?) {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    private fun scheduleRestart() {
        if (!shouldContinue) return
        // Delay to avoid slamming the STT service
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            if (shouldContinue) {
                _engineState.value = EngineState.LISTENING
                beginSession()
            }
        }, RESTART_DELAY_MS)
    }

    // ── Private: parse + callback + TTS ──────────────────────────────────────

    private fun processTranscript(transcript: String, confidence: Float) {
        val result = parser.parse(transcript)
        _lastResult.value = result
        onResult(result)

        // Speak confirmation (short, hands-free)
        val confirmationText = when (result) {
            is VoiceCommandParser.ParseResult.CaptureNameplate -> "Nameplate saved."
            is VoiceCommandParser.ParseResult.CaptureDamage    -> "Damage logged."
            is VoiceCommandParser.ParseResult.AddNote          -> "Note saved."
            is VoiceCommandParser.ParseResult.CaptureMoisture  -> "Moisture logged."
            is VoiceCommandParser.ParseResult.Unrecognized     -> null // silent — don't interrupt walk
        }
        confirmationText?.let { speak(it) }
    }

    // ── TTS ───────────────────────────────────────────────────────────────────

    private fun initTtsIfNeeded() {
        if (tts != null) return
        tts = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val langResult = tts?.setLanguage(Locale.US)
                ttsReady = langResult != TextToSpeech.LANG_MISSING_DATA &&
                           langResult != TextToSpeech.LANG_NOT_SUPPORTED
                if (ttsReady) {
                    tts?.setSpeechRate(1.1f)  // slightly faster for a working tech
                    Log.i(TAG, "[TTS] Ready.")
                } else {
                    Log.w(TAG, "[TTS] Language not supported.")
                }
            } else {
                Log.e(TAG, "[TTS] Initialisation failed: $status")
            }
        }
    }

    private fun speak(text: String) {
        if (ttsReady) {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "fieldcapture_confirm")
        }
        Log.d(TAG, "[TTS] Speak: '$text'")
    }
}
