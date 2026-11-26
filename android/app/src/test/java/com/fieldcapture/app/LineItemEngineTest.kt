package com.fieldcapture.app

import com.fieldcapture.app.extraction.*
import org.junit.Assert.*
import org.junit.Test

class LineItemEngineTest {

    @Test
    fun testLineItemGeneration_DamagedWall() {
        val engine = LineItemEngine()

        val damage = FieldExtractor.DamageResult(
            room = FieldRecord("kitchen", 1.0, "voice", ExtractionStatus.EXTRACTED),
            surface = FieldRecord("north wall", 1.0, "voice", ExtractionStatus.EXTRACTED),
            damageType = FieldRecord("Water stain", 0.9, "vision", ExtractionStatus.EXTRACTED),
            roughSize = FieldRecord("8 ft x 4.0 ft (32 sq ft)", 0.85, "vision", ExtractionStatus.EXTRACTED),
            estimatedSqFt = 32.0,
            widthFt = 8.0,
            heightFt = 4.0
        )

        val items = engine.generateEstimateLineItems(
            nameplates = emptyList(),
            damages = listOf(Pair("CAP-001", damage)),
            notes = emptyList()
        )

        // Wall generates DRY-TEAR-01, BASE-REM-01, DRY-INST-01, PT-SEAL-PRM, DEHU-XL-DAY, AIR-MOVR-DAY
        val codes = items.map { it.code }
        assertTrue(codes.contains("DRY-TEAR-01"))
        assertTrue(codes.contains("BASE-REM-01"))
        assertTrue(codes.contains("DRY-INST-01"))
        assertTrue(codes.contains("PT-SEAL-PRM"))
        assertTrue(codes.contains("DEHU-XL-DAY"))
        assertTrue(codes.contains("AIR-MOVR-DAY"))
    }
}
