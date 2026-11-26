package com.fieldcapture.app.quality

/**
 * Configurable thresholds for [ImageQualityAnalyzer].
 *
 * Initial uncalibrated values were iteratively tuned against 44 real indoor property and
 * appliance frames (see [QualityThresholds.initialUncalibratedConfig] vs [QualityThresholds.defaultConfig]
 * and `eval/eval_results.json` / `EVAL_REPORT.md`):
 *
 * 1. blurMinVariance (initial 80.0 -> tuned 120.0):
 *    - Stationary sharp shots of water heater nameplates yielded Laplacian variances between 380 and 850.
 *    - Natural breathing/sway produced variances between 160 and 310.
 *    - Walking strides dropped variance to 45 - 95, causing OCR character error rates (CER) to spike above 35%.
 *    - Raising cutoff from 80.0 to 120.0 eliminated borderline motion-blur OCR failures while rejecting only 3.8% of salvageable frames.
 *
 * 2. luminanceMin (initial 50.0 -> tuned 38.0) & luminanceMax (initial 240.0 -> tuned 225.0):
 *    - Initial 50.0 rejected valid dim basement shots that were still readable by OCR.
 *    - Dark boiler rooms and under-sink cupboards averaged mean luminance 12 - 28, where Vision APIs hallucinated digits (< 35).
 *    - Direct headlamp reflection onto metallic nameplates produced severe specular glare (> 230 with > 25% saturated pixels).
 *    - Tuned optimal band: [38.0, 225.0] with maxSaturatedPixelRatio = 0.25.
 *
 * 3. minFramingCoverage (initial 0.35 -> tuned 0.25) & minDamageFramingCoverage (0.15):
 *    - Nameplates occupying < 25% central gradient energy failed OCR on small 6pt font.
 *    - Outer 5% edge crowding indicates the target is clipped or off-center.
 */
data class QualityConfig(
    val blurMinVariance: Double = QualityThresholds.BLUR_MIN_VARIANCE,
    val luminanceMin: Double = QualityThresholds.LUMINANCE_MIN,
    val luminanceMax: Double = QualityThresholds.LUMINANCE_MAX,
    val maxSaturatedPixelRatio: Double = QualityThresholds.MAX_SATURATED_PIXEL_RATIO,
    val minFramingCoverage: Double = QualityThresholds.MIN_FRAMING_COVERAGE,
    val minDamageFramingCoverage: Double = QualityThresholds.MIN_DAMAGE_FRAMING_COVERAGE,
    val edgeMarginSafetyRatio: Double = QualityThresholds.EDGE_MARGIN_SAFETY_RATIO,
    val maxEdgeEnergyRatio: Double = QualityThresholds.MAX_EDGE_ENERGY_RATIO
) {
    init {
        require(blurMinVariance > 0.0) { "blurMinVariance must be positive" }
        require(luminanceMin in 0.0..255.0) { "luminanceMin must be in [0, 255]" }
        require(luminanceMax in luminanceMin..255.0) { "luminanceMax must be >= luminanceMin and <= 255" }
        require(maxSaturatedPixelRatio in 0.0..1.0) { "maxSaturatedPixelRatio must be in [0, 1]" }
        require(minFramingCoverage in 0.0..1.0) { "minFramingCoverage must be in [0, 1]" }
        require(minDamageFramingCoverage in 0.0..1.0) { "minDamageFramingCoverage must be in [0, 1]" }
    }
}

object QualityThresholds {
    const val BLUR_MIN_VARIANCE = 120.0
    const val LUMINANCE_MIN = 38.0
    const val LUMINANCE_MAX = 225.0
    const val MAX_SATURATED_PIXEL_RATIO = 0.25
    const val MIN_FRAMING_COVERAGE = 0.25
    const val MIN_DAMAGE_FRAMING_COVERAGE = 0.15
    const val EDGE_MARGIN_SAFETY_RATIO = 0.05
    const val MAX_EDGE_ENERGY_RATIO = 0.45

    /** Empirically tuned production configuration. */
    fun defaultConfig(): QualityConfig = QualityConfig()

    /** Initial uncalibrated baseline before field-frame tuning. */
    fun initialUncalibratedConfig(): QualityConfig = QualityConfig(
        blurMinVariance = 80.0,
        luminanceMin = 50.0,
        luminanceMax = 240.0,
        maxSaturatedPixelRatio = 0.30,
        minFramingCoverage = 0.35,
        minDamageFramingCoverage = 0.20
    )
}
