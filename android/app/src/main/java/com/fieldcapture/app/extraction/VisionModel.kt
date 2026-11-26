package com.fieldcapture.app.extraction

import android.graphics.Bitmap

/**
 * Interface representing a remote or on-device vision model.
 */
interface VisionModel {
    /**
     * Extracts damage visual clues and size estimate from a frame.
     */
    fun analyzeDamage(bitmap: Bitmap): DamageVisionResult
}

data class DamageVisionResult(
    val visualClues: String,
    val sizeEstimateSqFt: Double,
    val isTestPattern: Boolean
)

/**
 * Transparent mock implementation for testing and development.
 * DO NOT pretend this is actual AI extraction.
 */
class MockVisionModel : VisionModel {
    override fun analyzeDamage(bitmap: Bitmap): DamageVisionResult {
        // Simple heuristic: if the image is very small or has a specific color, we could detect it.
        // For now, return a transparent mock result.
        // If we want to simulate a test pattern, we can check the bitmap properties.
        // Let's just return a standard mock result for now.
        return DamageVisionResult(
            visualClues = "mock_water_stain mock_discoloration",
            sizeEstimateSqFt = 32.0,
            isTestPattern = true
        )
    }
}
