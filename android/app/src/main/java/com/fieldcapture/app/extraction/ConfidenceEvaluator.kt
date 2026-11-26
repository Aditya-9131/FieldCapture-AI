package com.fieldcapture.app.extraction

/**
 * Extraction status for every extracted field.
 */
enum class ExtractionStatus {
    /** Field cleanly extracted from OCR, voice, or validated vision output. */
    EXTRACTED,
    /** Partial / truncated visibility (e.g., pipe occlusion or clipped characters). */
    PARTIAL,
    /** Field could not be determined; value MUST be null (never hallucinated). */
    UNRESOLVED,
    /** Remote AI response failed strict JSON schema validation. */
    REJECTED_SCHEMA,
    /** Remote vision API timed out or failed; fell back to on-device extraction. */
    TIMEOUT_FALLBACK
}

/**
 * Canonical extracted field wrapper.
 * Every extracted field MUST contain:
 *  1. value      — extracted value, or null when unknown
 *  2. confidence — calibrated model/heuristic confidence in [0.0, 1.0]
 *  3. provenance — explicit source ("ocr_regex_serial_label", "voice_transcript", etc.)
 *  4. status     — extraction status ([ExtractionStatus])
 */
data class FieldRecord<T>(
    val value: T?,
    val confidence: Double,
    val provenance: String,
    val status: ExtractionStatus
)

/**
 * Evaluates and calibrates field-level confidence scores, and explicitly separates
 * inference-time model confidence from ground-truth verified accuracy.
 */
class ConfidenceEvaluator {

    data class VerifiedAccuracyMetrics(
        val totalSamples: Int,
        val correctCount: Int,
        val verifiedAccuracy: Double,
        val meanConfidenceWhenCorrect: Double,
        val meanConfidenceWhenIncorrect: Double
    )

    /**
     * Calibrates raw model/regex confidence against image quality and visibility state.
     * Always clamped to [0.0, 1.0].
     */
    fun evaluateConfidence(
        baseConfidence: Double,
        imageQualityScore: Double = 1.0,
        isPartial: Boolean = false,
        isTimeoutFallback: Boolean = false
    ): Double {
        var score = baseConfidence * imageQualityScore.coerceIn(0.25, 1.0)
        if (isPartial) score *= 0.65
        if (isTimeoutFallback) score *= 0.85
        return score.coerceIn(0.0, 1.0)
    }

    /**
     * Computes verified accuracy against ground-truth labels.
     * Distinct from [evaluateConfidence]: model confidence is an unverified prediction
     * score at capture time, whereas verified accuracy is measured post-hoc against truth.
     */
    fun computeVerifiedAccuracy(
        predictions: List<Pair<FieldRecord<String>, String?>>
    ): VerifiedAccuracyMetrics {
        if (predictions.isEmpty()) {
            return VerifiedAccuracyMetrics(0, 0, 0.0, 0.0, 0.0)
        }

        var correct = 0
        val confCorrect = mutableListOf<Double>()
        val confIncorrect = mutableListOf<Double>()

        for ((pred, truth) in predictions) {
            val isMatch = if (pred.value == null && truth == null) {
                true
            } else if (pred.value != null && truth != null) {
                pred.value.equals(truth, ignoreCase = true)
            } else {
                false
            }

            if (isMatch) {
                correct++
                confCorrect.add(pred.confidence)
            } else {
                confIncorrect.add(pred.confidence)
            }
        }

        return VerifiedAccuracyMetrics(
            totalSamples = predictions.size,
            correctCount = correct,
            verifiedAccuracy = correct.toDouble() / predictions.size,
            meanConfidenceWhenCorrect = if (confCorrect.isNotEmpty()) confCorrect.average() else 0.0,
            meanConfidenceWhenIncorrect = if (confIncorrect.isNotEmpty()) confIncorrect.average() else 0.0
        )
    }
}
