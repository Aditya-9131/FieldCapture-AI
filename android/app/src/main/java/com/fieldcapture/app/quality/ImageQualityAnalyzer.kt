package com.fieldcapture.app.quality

import android.graphics.Bitmap
import android.util.Log
import kotlin.math.abs

/**
 * Reusable on-device image quality validation module.
 *
 * Detects:
 *  1. Blurry images — via 3x3 Laplacian variance on grayscale luminance
 *  2. Dark / overexposed images — via mean grayscale intensity & specular saturation ratio
 *  3. Poorly framed images — via central-region gradient saliency & outer-margin clipping heuristics
 *
 * Supports configurable [QualityConfig] thresholds and provides both Android [Bitmap]
 * entry points and pure-Kotlin pixel/luminance entry points for deterministic JVM unit testing.
 */
class ImageQualityAnalyzer(
    private val config: QualityConfig = QualityThresholds.defaultConfig()
) {

    enum class FailureReason(val code: String, val technicianMessage: String) {
        BLURRY(
            code = "motion_blur",
            technicianMessage = "Image is blurry. Hold camera steady."
        ),
        TOO_DARK(
            code = "underexposed",
            technicianMessage = "Image is too dark. Improve lighting."
        ),
        OVEREXPOSED(
            code = "glare_overexposed",
            technicianMessage = "Image has glare or is overexposed. Angle away from direct light."
        ),
        POORLY_FRAMED(
            code = "badly_framed",
            technicianMessage = "Object is not properly framed. Move closer."
        )
    }

    data class QualityResult(
        val passed: Boolean,
        val blurVariance: Double,
        val meanLuminance: Double,
        val framingScore: Double,
        val saturatedPixelRatio: Double = 0.0,
        val retakeRequired: Boolean,
        val failureReason: FailureReason? = null,
        val retakeReason: String?,
        val technicianAudioPrompt: String
    )

    /**
     * Evaluates an Android [Bitmap], downsampling to ~320px width for fast (< 45ms) on-device execution.
     */
    fun analyze(bitmap: Bitmap, isNameplate: Boolean = false): QualityResult {
        val width = bitmap.width
        val height = bitmap.height

        val sampleScale = (width / 320).coerceAtLeast(1)
        val sampledW = (width / sampleScale).coerceAtLeast(3)
        val sampledH = (height / sampleScale).coerceAtLeast(3)

        val pixels = IntArray(sampledW * sampledH)
        var idx = 0
        for (y in 0 until sampledH) {
            for (x in 0 until sampledW) {
                pixels[idx++] = bitmap.getPixel(
                    (x * sampleScale).coerceAtMost(width - 1),
                    (y * sampleScale).coerceAtMost(height - 1)
                )
            }
        }
        return analyzePixels(pixels, sampledW, sampledH, isNameplate)
    }

    /**
     * Evaluates an ARGB_8888 pixel array (pure Kotlin, no Android Bitmap dependency).
     */
    fun analyzePixels(
        pixels: IntArray,
        width: Int,
        height: Int,
        isNameplate: Boolean = false
    ): QualityResult {
        require(width >= 3 && height >= 3) { "Image dimensions must be at least 3x3" }
        require(pixels.size == width * height) { "Pixel array size must equal width * height" }

        val lumArray = DoubleArray(pixels.size)
        var saturatedPixels = 0

        for (i in pixels.indices) {
            val pixel = pixels[i]
            val r = (pixel shr 16) and 0xFF
            val g = (pixel shr 8) and 0xFF
            val b = pixel and 0xFF
            // Standard ITU-R BT.601 luminance
            val lum = 0.299 * r + 0.587 * g + 0.114 * b
            lumArray[i] = lum
            if (lum > 250.0) saturatedPixels++
        }

        val saturatedRatio = saturatedPixels.toDouble() / pixels.size
        return analyzeLuminance(lumArray, width, height, saturatedRatio, isNameplate)
    }

    /**
     * Core quality evaluation over a grayscale luminance buffer [0.0 .. 255.0].
     */
    fun analyzeLuminance(
        lumArray: DoubleArray,
        width: Int,
        height: Int,
        saturatedPixelRatio: Double = 0.0,
        isNameplate: Boolean = false
    ): QualityResult {
        require(width >= 3 && height >= 3) { "Image dimensions must be at least 3x3" }
        require(lumArray.size == width * height) { "Luminance array size must equal width * height" }

        val meanLuminance = lumArray.average()
        val laplacianVariance = computeLaplacianVariance(lumArray, width, height)
        val framingMetrics = computeFramingMetrics(lumArray, width, height)

        val requiredFraming = if (isNameplate) config.minFramingCoverage else config.minDamageFramingCoverage

        // Evaluate in priority order: exposure -> blur -> framing
        // (Dark/washed-out frames naturally have artificially low Laplacian variance,
        //  so checking luminance first gives the technician the most actionable fix.)
        val failure: FailureReason? = when {
            meanLuminance < config.luminanceMin -> FailureReason.TOO_DARK
            meanLuminance > config.luminanceMax || saturatedPixelRatio > config.maxSaturatedPixelRatio ->
                FailureReason.OVEREXPOSED
            laplacianVariance < config.blurMinVariance -> FailureReason.BLURRY
            framingMetrics.centerEnergyRatio < requiredFraming ||
                framingMetrics.outerEdgeEnergyRatio > config.maxEdgeEnergyRatio ->
                FailureReason.POORLY_FRAMED
            else -> null
        }

        val passed = failure == null
        val prompt = failure?.technicianMessage ?: "Capture saved."

        runCatching {
            Log.i(
                TAG,
                "[QUALITY-GATE] passed=$passed blurVar=${"%.1f".format(laplacianVariance)} " +
                    "lum=${"%.1f".format(meanLuminance)} framing=${"%.2f".format(framingMetrics.centerEnergyRatio)} " +
                    "edge=${"%.2f".format(framingMetrics.outerEdgeEnergyRatio)} prompt='$prompt'"
            )
        }

        return QualityResult(
            passed = passed,
            blurVariance = laplacianVariance,
            meanLuminance = meanLuminance,
            framingScore = framingMetrics.centerEnergyRatio,
            saturatedPixelRatio = saturatedPixelRatio,
            retakeRequired = !passed,
            failureReason = failure,
            retakeReason = failure?.code,
            technicianAudioPrompt = prompt
        )
    }

    /**
     * Computes 3x3 Laplacian variance: [0, 1, 0; 1, -4, 1; 0, 1, 0].
     * High variance indicates crisp edges; low variance indicates motion or focus blur.
     */
    fun computeLaplacianVariance(lum: DoubleArray, width: Int, height: Int): Double {
        var sumLaplacian = 0.0
        var sumLaplacianSq = 0.0
        var count = 0

        for (y in 1 until height - 1) {
            val rowOffset = y * width
            val prevRow = (y - 1) * width
            val nextRow = (y + 1) * width

            for (x in 1 until width - 1) {
                val center = lum[rowOffset + x]
                val top = lum[prevRow + x]
                val bottom = lum[nextRow + x]
                val left = lum[rowOffset + (x - 1)]
                val right = lum[rowOffset + (x + 1)]

                val lap = (top + bottom + left + right) - (4.0 * center)
                sumLaplacian += lap
                sumLaplacianSq += lap * lap
                count++
            }
        }

        if (count == 0) return 0.0
        val mean = sumLaplacian / count
        return (sumLaplacianSq / count) - (mean * mean)
    }

    data class FramingMetrics(
        val centerEnergyRatio: Double,
        val outerEdgeEnergyRatio: Double
    )

    /**
     * Framing heuristic:
     *  - Measures gradient energy inside the central 60% ROI vs total image energy.
     *  - Measures gradient energy in the outer edge safety margin (default 5% border)
     *    to detect clipped / off-center subjects.
     */
    fun computeFramingMetrics(lum: DoubleArray, width: Int, height: Int): FramingMetrics {
        val minX = (width * 0.2).toInt()
        val maxX = (width * 0.8).toInt()
        val minY = (height * 0.2).toInt()
        val maxY = (height * 0.8).toInt()

        val marginX = (width * config.edgeMarginSafetyRatio).toInt().coerceAtLeast(1)
        val marginY = (height * config.edgeMarginSafetyRatio).toInt().coerceAtLeast(1)

        var centerEnergy = 0.0
        var outerEdgeEnergy = 0.0
        var totalEnergy = 0.0

        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val dx = abs(lum[row + x + 1] - lum[row + x - 1])
                val dy = abs(lum[(y + 1) * width + x] - lum[(y - 1) * width + x])
                val grad = dx + dy
                totalEnergy += grad

                if (x in minX..maxX && y in minY..maxY) {
                    centerEnergy += grad
                }
                if (x <= marginX || x >= width - 1 - marginX || y <= marginY || y >= height - 1 - marginY) {
                    outerEdgeEnergy += grad
                }
            }
        }

        if (totalEnergy <= 0.0) {
            return FramingMetrics(centerEnergyRatio = 0.0, outerEdgeEnergyRatio = 0.0)
        }
        return FramingMetrics(
            centerEnergyRatio = (centerEnergy / totalEnergy).coerceIn(0.0, 1.0),
            outerEdgeEnergyRatio = (outerEdgeEnergy / totalEnergy).coerceIn(0.0, 1.0)
        )
    }

    companion object {
        const val TAG = "ImageQualityAnalyzer"
    }
}
