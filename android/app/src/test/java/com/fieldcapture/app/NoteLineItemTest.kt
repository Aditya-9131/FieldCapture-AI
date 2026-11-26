package com.fieldcapture.app

import com.fieldcapture.app.extraction.FieldExtractor
import com.fieldcapture.app.extraction.FieldRecord
import com.fieldcapture.app.extraction.LineItemEngine
import com.fieldcapture.app.extraction.ExtractionStatus
import org.junit.Assert.*
import org.junit.Test

class NoteLineItemTest {
    @Test
    fun testLineItem_SoftSubfloor() {
        val engine = LineItemEngine()
        val note = FieldExtractor.NoteResult(
            freeText = "subfloor soft by the cabinet",
            location = FieldRecord("by the cabinet", 0.9, "voice", ExtractionStatus.EXTRACTED),
            component = FieldRecord("subfloor", 0.9, "voice", ExtractionStatus.EXTRACTED),
            observation = FieldRecord("soft / spongy subfloor", 0.9, "voice", ExtractionStatus.EXTRACTED),
            condition = FieldRecord("severe_structural", 0.9, "voice", ExtractionStatus.EXTRACTED),
            repairCategory = FieldRecord("subfloor_replacement", 0.9, "voice", ExtractionStatus.EXTRACTED),
            observationType = FieldRecord("soft_subfloor", 0.9, "voice", ExtractionStatus.EXTRACTED),
            affectedMaterial = FieldRecord("material", 0.9, "voice", ExtractionStatus.EXTRACTED),
            severity = FieldRecord("severe", 0.9, "voice", ExtractionStatus.EXTRACTED),
            recommendedAction = FieldRecord("replace", 0.9, "voice", ExtractionStatus.EXTRACTED)
        )

        val items = engine.generateEstimateLineItems(emptyList(), emptyList(), listOf(Pair("N1", note)))
        assertTrue(items.any { it.code == "FLR-SUB-REP" })
        assertTrue(items.any { it.code == "DEHU-XL-DAY" }) // Triggered by note presence
    }

    @Test
    fun testLineItem_WaterLeak() {
        val engine = LineItemEngine()
        val note = FieldExtractor.NoteResult(
            freeText = "water leaking",
            location = FieldRecord(null, 0.0, "voice", ExtractionStatus.UNRESOLVED),
            component = FieldRecord(null, 0.0, "voice", ExtractionStatus.UNRESOLVED),
            observation = FieldRecord("active water leak", 0.9, "voice", ExtractionStatus.EXTRACTED),
            condition = FieldRecord("active_source", 0.9, "voice", ExtractionStatus.EXTRACTED),
            repairCategory = FieldRecord("source_mitigation", 0.9, "voice", ExtractionStatus.EXTRACTED),
            observationType = FieldRecord("water_leak", 0.9, "voice", ExtractionStatus.EXTRACTED),
            affectedMaterial = FieldRecord("material", 0.9, "voice", ExtractionStatus.EXTRACTED),
            severity = FieldRecord("severe", 0.9, "voice", ExtractionStatus.EXTRACTED),
            recommendedAction = FieldRecord("replace", 0.9, "voice", ExtractionStatus.EXTRACTED)
        )

        val items = engine.generateEstimateLineItems(emptyList(), emptyList(), listOf(Pair("N2", note)))
        assertTrue(items.any { it.code == "PLM-STOP-LEAK" })
    }
}
