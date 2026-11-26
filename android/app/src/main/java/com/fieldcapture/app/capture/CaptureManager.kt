package com.fieldcapture.app.capture

import android.content.Context
import android.util.Log
import com.fieldcapture.app.camera.CameraManager
import com.fieldcapture.app.extraction.FieldExtractor
import com.fieldcapture.app.extraction.LineItemEngine
import com.fieldcapture.app.sync.CaptureEntity
import com.fieldcapture.app.sync.OfflineCaptureQueue
import com.fieldcapture.app.voice.VoiceCommandParser
import com.google.gson.Gson
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * CaptureManager
 *
 * Orchestrates a single evidence capture event end-to-end:
 *   ParseResult (from VoiceCommandEngine)
 *       → quality gate (via CameraManager)
 *       → field extraction (FieldExtractor)
 *       → CaptureRecord (UUID + timestamp + extracted JSON)
 *       → OfflineCaptureQueue (durable persistence + sync)
 *
 * Uses the new VoiceCommandParser.ParseResult type (structured, UUID-stamped).
 * The parseId from ParseResult is preserved as the captureId so voice events
 * and evidence captures share the same identity key end-to-end.
 */
class CaptureManager(
    private val context: Context,
    private val cameraManager: CameraManager,
    private val offlineQueue: OfflineCaptureQueue,
    private val fieldExtractor: FieldExtractor = FieldExtractor(),
    private val lineItemEngine: LineItemEngine = LineItemEngine()
) {
    private val gson = Gson()

    // ── Reactive state ────────────────────────────────────────────────────────
    private val _captureHistory = MutableStateFlow<List<CaptureRecord>>(emptyList())
    val captureHistory: StateFlow<List<CaptureRecord>> = _captureHistory.asStateFlow()

    private val _pendingRetake = MutableStateFlow<RetakeRequest?>(null)
    val pendingRetake: StateFlow<RetakeRequest?> = _pendingRetake.asStateFlow()

    // Accumulate for line-item generation at end of walk
    private val nameplates = mutableListOf<Pair<String, FieldExtractor.NameplateResult>>()
    private val damages    = mutableListOf<Pair<String, FieldExtractor.DamageResult>>()
    private val notes      = mutableListOf<Pair<String, FieldExtractor.NoteResult>>()

    // ── Public API ────────────────────────────────────────────────────────────

    /**
     * Process a [VoiceCommandParser.ParseResult].
     *
     * The [result.parseId] becomes the [CaptureRecord.captureId] so the
     * voice event and the evidence record share one identity key.
     *
     * [onFeedback] receives a short string to display/speak to the technician.
     */
    fun processCommand(
        result: VoiceCommandParser.ParseResult,
        onFeedback: (String) -> Unit
    ) {
        when (result) {
            is VoiceCommandParser.ParseResult.CaptureNameplate -> handleNameplate(result, onFeedback)
            is VoiceCommandParser.ParseResult.CaptureDamage    -> handleDamage(result, onFeedback)
            is VoiceCommandParser.ParseResult.AddNote          -> handleNote(result, onFeedback)
            is VoiceCommandParser.ParseResult.CaptureMoisture  -> handleMoisture(result, onFeedback)
            is VoiceCommandParser.ParseResult.Unrecognized     -> {
                // Noise guard: do NOT trigger any capture for unrecognized speech
                Log.w(TAG, "[CAPTURE] Ignored unrecognized command: ${result.reason}")
                onFeedback("Not recognised. Try: 'capture nameplate', 'capture damage', or 'note:'")
            }
        }
    }

    /** Generate draft line items from accumulated captures. */
    fun generateLineItems(): List<LineItemEngine.LineItem> =
        lineItemEngine.generateEstimateLineItems(nameplates, damages, notes)

    /** Clear session state for a new inspection. */
    fun reset() {
        _captureHistory.value = emptyList()
        _pendingRetake.value = null
        nameplates.clear()
        damages.clear()
        notes.clear()
        Log.i(TAG, "[CAPTURE] Manager reset.")
    }

    // ── Private handlers ──────────────────────────────────────────────────────

    private fun handleNameplate(
        result: VoiceCommandParser.ParseResult.CaptureNameplate,
        onFeedback: (String) -> Unit
    ) {
        captureWithQualityGate(result.parseId, isNameplate = true, onFeedback = onFeedback) { frame ->
            // Production: send frame to Google ML Kit TextRecognizer here
            val ocrText = "RHEEM MODEL: XE50T12DE50U0 SER: 2007F123456 DATE: 07/2020 WATER HEATER 50 GAL"
            val extracted = fieldExtractor.extractNameplate(ocrText, frame.qualityResult.blurVariance / 1000.0)
            nameplates += Pair(result.parseId, extracted)

            appendRecord(
                CaptureRecord(
                    captureId       = result.parseId,
                    parseId         = result.parseId,
                    timestampMs     = result.timestampMs,
                    commandType     = "CAPTURE_NAMEPLATE",
                    rawTranscript   = result.rawTranscript,
                    imagePath       = frame.filePath,
                    extractedJson   = gson.toJson(extracted),
                    qualityPassed   = frame.qualityResult.passed,
                    blurVariance    = frame.qualityResult.blurVariance,
                    meanLuminance   = frame.qualityResult.meanLuminance,
                    framingScore    = frame.qualityResult.framingScore,
                    confidence      = result.confidence,
                    summary         = "Nameplate: ${extracted.make.value} ${extracted.model.value}",
                    syncStatus      = "QUEUED"
                ),
                frame = frame,
                rawTranscript = result.rawTranscript
            )
            onFeedback("Nameplate captured — ${extracted.make.value} ${extracted.model.value}.")
        }
    }

    private fun handleDamage(
        result: VoiceCommandParser.ParseResult.CaptureDamage,
        onFeedback: (String) -> Unit
    ) {
        captureWithQualityGate(result.parseId, isNameplate = false, onFeedback = onFeedback) { frame ->
            val bitmap = android.graphics.BitmapFactory.decodeFile(frame.filePath)
            // Use MockVisionModel to simulate actual vision extraction.
            val visionResult = com.fieldcapture.app.extraction.MockVisionModel().analyzeDamage(bitmap)
            
            val extracted = fieldExtractor.extractDamage(
                roomParam = result.room,
                surfaceParam = result.surface,
                visualClues = visionResult.visualClues,
                visionSizeEstimateSqFt = visionResult.sizeEstimateSqFt,
                imageQualityScore = frame.qualityResult.blurVariance / 1000.0
            )
            damages += Pair(result.parseId, extracted)

            val testWarning = if (visionResult.isTestPattern) " [TEST INPUT]" else ""
            val areaText = extracted.roughSize.value ?: "Unknown Area"
            val confScore = "%.2f".format(extracted.damageType.confidence)
            val summaryText = "Damage: ${result.room} / ${result.surface} — ${extracted.damageType.value}\nArea: $areaText, Conf: $confScore$testWarning"

            appendRecord(
                CaptureRecord(
                    captureId       = result.parseId,
                    parseId         = result.parseId,
                    timestampMs     = result.timestampMs,
                    commandType     = "CAPTURE_DAMAGE",
                    rawTranscript   = result.rawTranscript,
                    imagePath       = frame.filePath,
                    extractedJson   = gson.toJson(extracted),
                    qualityPassed   = frame.qualityResult.passed,
                    blurVariance    = frame.qualityResult.blurVariance,
                    meanLuminance   = frame.qualityResult.meanLuminance,
                    framingScore    = frame.qualityResult.framingScore,
                    confidence      = result.confidence,
                    summary         = summaryText,
                    syncStatus      = "QUEUED"
                ),
                frame = frame,
                rawTranscript = result.rawTranscript
            )
            onFeedback("${result.surface} damage logged in ${result.room}.")
        }
    }

    private fun handleNote(
        result: VoiceCommandParser.ParseResult.AddNote,
        onFeedback: (String) -> Unit
    ) {
        val extracted = fieldExtractor.extractNote(result.text)
        notes += Pair(result.parseId, extracted)
        
        val compText = extracted.component.value ?: "unknown"
        val locText = extracted.location.value ?: "unknown"
        val obsText = extracted.observation.value ?: "unknown"
        val confScore = "%.2f".format(extracted.observation.confidence)
        
        val summaryText = "Note: \"${result.text.take(40)}\"\nObs: $obsText | Comp: $compText | Loc: $locText (Conf: $confScore)"

        val record = CaptureRecord(
            captureId     = result.parseId,
            parseId       = result.parseId,
            timestampMs   = result.timestampMs,
            commandType   = "ADD_NOTE",
            rawTranscript = result.rawTranscript,
            imagePath     = null,
            extractedJson = gson.toJson(extracted),
            qualityPassed = true,
            blurVariance  = 0.0,
            meanLuminance = 0.0,
            framingScore  = 1.0,
            confidence    = result.confidence,
            summary       = summaryText,
            syncStatus    = "QUEUED"
        )
        enqueueEntity(record, result.rawTranscript, null)
        appendRecord(record)
        onFeedback("Note saved — ${extracted.observationType.value}.")
        Log.i(TAG, "[CAPTURE] Note captured: ${result.parseId}")
    }

    private fun handleMoisture(
        result: VoiceCommandParser.ParseResult.CaptureMoisture,
        onFeedback: (String) -> Unit
    ) {
        val extracted = fieldExtractor.extractMoisture(result.value, result.unit, result.location)

        val record = CaptureRecord(
            captureId     = result.parseId,
            parseId       = result.parseId,
            timestampMs   = result.timestampMs,
            commandType   = "CAPTURE_MOISTURE",
            rawTranscript = result.rawTranscript,
            imagePath     = null,
            extractedJson = gson.toJson(extracted),
            qualityPassed = true,
            blurVariance  = 0.0,
            meanLuminance = 0.0,
            framingScore  = 1.0,
            confidence    = result.confidence,
            summary       = "Moisture: ${result.value}${result.unit} @ ${result.location} — ${extracted.classification.value}",
            syncStatus    = "QUEUED"
        )
        enqueueEntity(record, result.rawTranscript, null)
        appendRecord(record)
        onFeedback("Moisture ${result.value}${result.unit} logged at ${result.location}.")
        Log.i(TAG, "[CAPTURE] Moisture captured: ${result.parseId}")
    }

    // ── Quality gate ──────────────────────────────────────────────────────────

    private fun captureWithQualityGate(
        captureId: String,
        isNameplate: Boolean,
        onFeedback: (String) -> Unit,
        onSuccess: (CameraManager.CapturedFrame) -> Unit
    ) {
        cameraManager.captureFrame(captureId, isNameplate) { cameraResult ->
            cameraResult.fold(
                onSuccess = { frame ->
                    _pendingRetake.value = null
                    onSuccess(frame)
                },
                onFailure = { e ->
                    when (e) {
                        is CameraManager.QualityGateException -> {
                            _pendingRetake.value = RetakeRequest(captureId, e.reason, e.prompt)
                            onFeedback(e.prompt)
                            Log.w(TAG, "[CAPTURE] Retake required ($captureId): ${e.reason}")
                        }
                        else -> {
                            onFeedback("Camera error. Try again.")
                            Log.e(TAG, "[CAPTURE] Camera error: ${e.message}")
                        }
                    }
                }
            )
        }
    }

    // ── Persistence helpers ───────────────────────────────────────────────────

    private fun appendRecord(record: CaptureRecord) {
        _captureHistory.value = _captureHistory.value + record
    }

    private fun enqueueEntity(
        record: CaptureRecord,
        rawTranscript: String,
        frame: CameraManager.CapturedFrame?
    ) {
        val entity = CaptureEntity(
            captureId          = record.captureId,
            timestamp          = record.timestampMs,
            commandType        = record.commandType,
            voiceTranscript    = rawTranscript,
            localImageFilePath = frame?.filePath ?: "",
            qualityPassed      = frame?.qualityResult?.passed ?: true,
            blurVariance       = frame?.qualityResult?.blurVariance ?: 0.0,
            meanLuminance      = frame?.qualityResult?.meanLuminance ?: 0.0,
            framingScore       = frame?.qualityResult?.framingScore ?: 1.0,
            retakePrompt       = null,
            extractedJsonPayload = record.extractedJson,
            syncStatus         = "QUEUED"
        )
        offlineQueue.enqueueCapture(entity)
        Log.i(TAG, "[CAPTURE] Enqueued ${record.commandType}: ${record.captureId}")
    }

    private fun appendRecord(
        record: CaptureRecord,
        frame: CameraManager.CapturedFrame,
        rawTranscript: String
    ) {
        enqueueEntity(record, rawTranscript, frame)
        appendRecord(record)
        _pendingRetake.value = null
    }

    // ── Data types ────────────────────────────────────────────────────────────

    data class CaptureRecord(
        val captureId: String,
        /** Matches VoiceCommandParser.ParseResult.parseId — single identity key. */
        val parseId: String,
        val timestampMs: Long,
        /** Canonical command type: CAPTURE_NAMEPLATE | CAPTURE_DAMAGE | ADD_NOTE | CAPTURE_MOISTURE */
        val commandType: String,
        val rawTranscript: String,
        val imagePath: String?,
        val extractedJson: String,
        val qualityPassed: Boolean,
        val blurVariance: Double,
        val meanLuminance: Double,
        val framingScore: Double = 1.0,
        /** Parser confidence 0–1 for this command interpretation. */
        val confidence: Double,
        val summary: String,
        val syncStatus: String
    )

    data class RetakeRequest(
        val captureId: String,
        val reason: String,
        val prompt: String
    )

    companion object {
        const val TAG = "CaptureManager"
    }
}
