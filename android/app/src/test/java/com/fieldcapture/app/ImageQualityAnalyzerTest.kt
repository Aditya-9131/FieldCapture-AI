package com.fieldcapture.app

import com.fieldcapture.app.quality.ImageQualityAnalyzer
import com.fieldcapture.app.quality.QualityConfig
import com.fieldcapture.app.quality.QualityThresholds
import org.junit.Assert.*
import org.junit.Test

/**
 * Automated JVM unit tests for [ImageQualityAnalyzer] and [QualityConfig].
 *
 * Uses deterministic synthetic grayscale & ARGB pixel buffers so all Laplacian variance,
 * mean grayscale intensity, framing saliency, and threshold-configuration paths run
 * without requiring an Android emulator.
 */
class ImageQualityAnalyzerTest {

    private val w = 64
    private val h = 64

    /** Generates a centered high-contrast checkerboard nameplate/subject on a neutral gray background. */
    private fun makeSharpCenteredFrame(bgLum: Double = 120.0, fgLight: Double = 210.0, fgDark: Double = 30.0): DoubleArray {
        val lum = DoubleArray(w * h) { bgLum }
        for (y in 20 until 44) {
            for (x in 20 until 44) {
                lum[y * w + x] = if ((x + y) % 2 == 0) fgLight else fgDark
            }
        }
        return lum
    }

    @Test
    fun testSharpWellLitCenteredImage_Passes() {
        val analyzer = ImageQualityAnalyzer()
        val lum = makeSharpCenteredFrame()

        val result = analyzer.analyzeLuminance(lum, w, h, isNameplate = true)

        assertTrue("Sharp centered frame should pass", result.passed)
        assertFalse("No retake should be required", result.retakeRequired)
        assertNull(result.failureReason)
        assertEquals("Capture saved.", result.technicianAudioPrompt)
        assertTrue("Laplacian variance should exceed threshold", result.blurVariance >= QualityThresholds.BLUR_MIN_VARIANCE)
        assertTrue("Mean luminance should be within optimal band", result.meanLuminance in 38.0..225.0)
        assertTrue("Framing score should exceed nameplate threshold", result.framingScore >= QualityThresholds.MIN_FRAMING_COVERAGE)
    }

    @Test
    fun testBlurryImage_RejectedWithClearMessage() {
        val analyzer = ImageQualityAnalyzer()
        // Smooth low-frequency gradient: well-lit (mean ~125) but near-zero Laplacian variance
        val lum = DoubleArray(w * h) { idx ->
            val x = idx % w
            110.0 + (x.toDouble() / w) * 30.0
        }

        val result = analyzer.analyzeLuminance(lum, w, h, isNameplate = true)

        assertFalse("Blurry frame must fail", result.passed)
        assertTrue(result.retakeRequired)
        assertEquals(ImageQualityAnalyzer.FailureReason.BLURRY, result.failureReason)
        assertEquals("Image is blurry. Hold camera steady.", result.technicianAudioPrompt)
        assertTrue("Blur variance must be below threshold", result.blurVariance < QualityThresholds.BLUR_MIN_VARIANCE)
    }

    @Test
    fun testDarkImage_RejectedWithClearMessage() {
        val analyzer = ImageQualityAnalyzer()
        // Dark cupboard simulation: mean luminance ~18 (below 38.0)
        val lum = makeSharpCenteredFrame(bgLum = 15.0, fgLight = 30.0, fgDark = 5.0)

        val result = analyzer.analyzeLuminance(lum, w, h, isNameplate = false)

        assertFalse("Dark frame must fail", result.passed)
        assertTrue(result.retakeRequired)
        assertEquals(ImageQualityAnalyzer.FailureReason.TOO_DARK, result.failureReason)
        assertEquals("Image is too dark. Improve lighting.", result.technicianAudioPrompt)
        assertTrue("Mean luminance must be below LUMINANCE_MIN", result.meanLuminance < QualityThresholds.LUMINANCE_MIN)
    }

    @Test
    fun testOverexposedGlareImage_Rejected() {
        val analyzer = ImageQualityAnalyzer()
        // Specular glare simulation: mean luminance > 225.0 and high saturation
        val lum = makeSharpCenteredFrame(bgLum = 240.0, fgLight = 255.0, fgDark = 210.0)

        val result = analyzer.analyzeLuminance(lum, w, h, saturatedPixelRatio = 0.40, isNameplate = true)

        assertFalse("Glare frame must fail", result.passed)
        assertTrue(result.retakeRequired)
        assertEquals(ImageQualityAnalyzer.FailureReason.OVEREXPOSED, result.failureReason)
    }

    @Test
    fun testPoorlyFramedImage_RejectedWithClearMessage() {
        val analyzer = ImageQualityAnalyzer()
        // High-contrast subject pushed completely into outer edge (x < 6), center is flat gray
        val lum = DoubleArray(w * h) { 120.0 }
        for (y in 2 until h - 2) {
            for (x in 1 until 7) {
                lum[y * w + x] = if ((x + y) % 2 == 0) 230.0 else 10.0
            }
        }

        val result = analyzer.analyzeLuminance(lum, w, h, isNameplate = true)

        assertFalse("Off-center / edge-clipped frame must fail", result.passed)
        assertTrue(result.retakeRequired)
        assertEquals(ImageQualityAnalyzer.FailureReason.POORLY_FRAMED, result.failureReason)
        assertEquals("Object is not properly framed. Move closer.", result.technicianAudioPrompt)
        assertTrue("Framing score should be low", result.framingScore < QualityThresholds.MIN_FRAMING_COVERAGE)
    }

    @Test
    fun testConfigurableThresholds_OverrideDefaultBehavior() {
        // Frame with mean luminance 42.0: passes tuned default (min 38.0), fails initial uncalibrated (min 50.0)
        val lum = makeSharpCenteredFrame(bgLum = 40.0, fgLight = 80.0, fgDark = 15.0)

        val tunedAnalyzer = ImageQualityAnalyzer(QualityThresholds.defaultConfig())
        val uncalibratedAnalyzer = ImageQualityAnalyzer(QualityThresholds.initialUncalibratedConfig())

        val tunedResult = tunedAnalyzer.analyzeLuminance(lum, w, h, isNameplate = true)
        val uncalibratedResult = uncalibratedAnalyzer.analyzeLuminance(lum, w, h, isNameplate = true)

        assertTrue("Tuned threshold (38.0) should accept readable dim frame (lum ~42)", tunedResult.passed)
        assertFalse("Uncalibrated threshold (50.0) should reject same frame", uncalibratedResult.passed)
        assertEquals(ImageQualityAnalyzer.FailureReason.TOO_DARK, uncalibratedResult.failureReason)

        // Custom config with very high blur requirement
        val ultraStrict = ImageQualityAnalyzer(QualityConfig(blurMinVariance = 500000.0))
        val strictResult = ultraStrict.analyzeLuminance(makeSharpCenteredFrame(), w, h)
        assertEquals(ImageQualityAnalyzer.FailureReason.BLURRY, strictResult.failureReason)
    }

    @Test
    fun testAnalyzePixels_ComputesRgbToLuminanceCorrectly() {
        val analyzer = ImageQualityAnalyzer()
        val pixels = IntArray(w * h) { 0xFF787878.toInt() } // R=120, G=120, B=120
        for (y in 20 until 44) {
            for (x in 20 until 44) {
                val c = if ((x + y) % 2 == 0) 0xFFD2D2D2.toInt() else 0xFF1E1E1E.toInt()
                pixels[y * w + x] = c
            }
        }

        val result = analyzer.analyzePixels(pixels, w, h, isNameplate = true)
        assertTrue("RGB pixel buffer should pass quality check", result.passed)
        assertTrue("Mean luminance should be ~120", result.meanLuminance in 110.0..130.0)
    }
}
