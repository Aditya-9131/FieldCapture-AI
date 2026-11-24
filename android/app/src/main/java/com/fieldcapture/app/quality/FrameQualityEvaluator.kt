package com.fieldcapture.app.quality

import android.graphics.Bitmap
import android.util.Log

/**
 * Device-side capture quality evaluator.
 * Evaluates raw frames instantly (< 45ms) before transmitting to remote vision models,
 * catching failures immediately and giving prompt audio/haptic feedback to the technician.
 */
class FrameQualityEvaluator {

    data class QualityResult(
        val passed: Boolean,
        val blurVariance: Double,
        val meanLuminance: Double,
        val framingScore: Double,
        val retakeRequired: Boolean,
        val retakeReason: String?,
        val technicianAudioPrompt: String
    )

    /**
     * Evaluates a captured Bitmap or pixel buffer.
     * Computes:
     * 1. Laplacian variance for motion/focus blur
     * 2. Mean luminance and saturation histogram for exposure
     * 3. Saliency distribution for framing
     */
    fun evaluate(bitmap: Bitmap, isNameplate: Boolean = false): QualityResult {
        val width = bitmap.width
        val height = bitmap.height

        // Downsample for rapid evaluation (target ~320x240 for 25ms execution on mobile NPU/CPU)
        val sampleScale = (width / 320).coerceAtLeast(1)
        val sampledW = width / sampleScale
        val sampledH = height / sampleScale

        var totalLuminance = 0.0
        var saturatedPixels = 0
        val lumArray = DoubleArray(sampledW * sampledH)

        var idx = 0
        for (y in 0 until sampledH) {
            for (x in 0 until sampledW) {
                val pixel = bitmap.getPixel(x * sampleScale, y * sampleScale)
                val r = (pixel shr 16) and 0xFF
                val g = (pixel shr 8) and 0xFF
                val b = pixel and 0xFF
                // Standard ITU-R BT.601 luminance
                val lum = 0.299 * r + 0.587 * g + 0.114 * b
                lumArray[idx++] = lum
                totalLuminance += lum
                if (lum > 250.0) saturatedPixels++
            }
        }

        val totalPixels = (sampledW * sampledH).toDouble()
        val meanLuminance = totalLuminance / totalPixels
        val saturationRatio = saturatedPixels / totalPixels

        // Compute 3x3 Laplacian variance over luminance grid
        val laplacianVariance = computeLaplacianVariance(lumArray, sampledW, sampledH)

        // Compute framing score (concentration of high-frequency detail near center vs edges)
        val framingScore = computeFramingScore(lumArray, sampledW, sampledH)

        // Evaluate against empirical thresholds
        var retakeReason: String? = null
        var technicianPrompt = "Capture saved."
        var passed = true

        if (laplacianVariance < QualityThresholds.BLUR_MIN_VARIANCE) {
            passed = false
            retakeReason = "motion_blur"
            technicianPrompt = "Blurry - hold still for one second."
        } else if (meanLuminance < QualityThresholds.LUMINANCE_MIN) {
            passed = false
            retakeReason = "underexposed"
            technicianPrompt = "Too dark - turn on your headlamp or step back."
        } else if (meanLuminance > QualityThresholds.LUMINANCE_MAX || saturationRatio > QualityThresholds.MAX_SATURATED_PIXEL_RATIO) {
            passed = false
            retakeReason = "glare_overexposed"
            technicianPrompt = "Glare on tag - angle away from direct light."
        } else if (isNameplate && framingScore < QualityThresholds.MIN_FRAMING_COVERAGE) {
            passed = false
            retakeReason = "badly_framed_too_far"
            technicianPrompt = "Step closer to the nameplate."
        }

        Log.i(
            TAG,
            "[QUALITY-GATE] Result: passed=$passed, blurVar=${String.format("%.1f", laplacianVariance)}, " +
                    "lum=${String.format("%.1f", meanLuminance)}, framing=${String.format("%.2f", framingScore)}, " +
                    "prompt='$technicianPrompt'"
        )

        return QualityResult(
            passed = passed,
            blurVariance = laplacianVariance,
            meanLuminance = meanLuminance,
            framingScore = framingScore,
            retakeRequired = !passed,
            retakeReason = retakeReason,
            technicianAudioPrompt = technicianPrompt
        )
    }

    private fun computeLaplacianVariance(lum: DoubleArray, width: Int, height: Int): Double {
        var sumLaplacian = 0.0
        var sumLaplacianSq = 0.0
        var count = 0

        for (y in 1 until height - 1) {
            val rowOffset = y * width
            val prevRow = (y - 1) * width
            val nextRow = (y + 1) * width

            for (x in 1 until width - 1) {
                // Laplacian kernel: [0, 1, 0; 1, -4, 1; 0, 1, 0]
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

    private fun computeFramingScore(lum: DoubleArray, width: Int, height: Int): Double {
        // Measure concentration of gradient energy in the central 60% of frame
        val minX = (width * 0.2).toInt()
        val maxX = (width * 0.8).toInt()
        val minY = (height * 0.2).toInt()
        val maxY = (height * 0.8).toInt()

        var centerEnergy = 0.0
        var totalEnergy = 0.0

        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val dx = Math.abs(lum[row + x + 1] - lum[row + x - 1])
                val dy = Math.abs(lum[(y + 1) * width + x] - lum[(y - 1) * width + x])
                val grad = dx + dy
                totalEnergy += grad
                if (x in minX..maxX && y in minY..maxY) {
                    centerEnergy += grad
                }
            }
        }

        return if (totalEnergy > 0) (centerEnergy / totalEnergy).coerceIn(0.0, 1.0) else 0.5
    }

    companion object {
        const val TAG = "FrameQualityEvaluator"
    }
}
