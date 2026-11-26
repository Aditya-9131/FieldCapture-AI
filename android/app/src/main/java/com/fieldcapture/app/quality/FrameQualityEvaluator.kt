package com.fieldcapture.app.quality

import android.graphics.Bitmap

/**
 * Legacy wrapper preserved for compatibility; delegates all quality analysis to [ImageQualityAnalyzer].
 */
class FrameQualityEvaluator(
    config: QualityConfig = QualityThresholds.defaultConfig()
) {
    private val analyzer = ImageQualityAnalyzer(config)

    data class QualityResult(
        val passed: Boolean,
        val blurVariance: Double,
        val meanLuminance: Double,
        val framingScore: Double,
        val retakeRequired: Boolean,
        val retakeReason: String?,
        val technicianAudioPrompt: String
    )

    fun evaluate(bitmap: Bitmap, isNameplate: Boolean = false): QualityResult {
        val res = analyzer.analyze(bitmap, isNameplate)
        return QualityResult(
            passed = res.passed,
            blurVariance = res.blurVariance,
            meanLuminance = res.meanLuminance,
            framingScore = res.framingScore,
            retakeRequired = res.retakeRequired,
            retakeReason = res.retakeReason,
            technicianAudioPrompt = res.technicianAudioPrompt
        )
    }

    companion object {
        const val TAG = "FrameQualityEvaluator"
    }
}
