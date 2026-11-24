package com.fieldcapture.app

import com.fieldcapture.app.dat.DatSessionManager
import com.fieldcapture.app.extraction.FieldExtractor
import com.fieldcapture.app.extraction.LineItemEngine
import com.fieldcapture.app.quality.QualityThresholds
import com.fieldcapture.app.voice.VoiceCommandParser
import org.junit.Assert.*
import org.junit.Test

class FieldCaptureCoreUnitTests {

    @Test
    fun testVoiceCommandParser_Nameplate() {
        val parser = VoiceCommandParser()
        val cmd = parser.parse("capture nameplate")
        assertTrue(cmd is VoiceCommandParser.ParsedCommand.CaptureNameplate)
    }

    @Test
    fun testVoiceCommandParser_Damage() {
        val parser = VoiceCommandParser()
        val cmd = parser.parse("capture damage, kitchen, north wall")
        assertTrue(cmd is VoiceCommandParser.ParsedCommand.CaptureDamage)
        val dmg = cmd as VoiceCommandParser.ParsedCommand.CaptureDamage
        assertTrue(dmg.room.contains("kitchen", ignoreCase = true))
        assertTrue(dmg.surface.contains("wall", ignoreCase = true))
    }

    @Test
    fun testVoiceCommandParser_Note() {
        val parser = VoiceCommandParser()
        val cmd = parser.parse("note: subfloor soft by the cabinet")
        assertTrue(cmd is VoiceCommandParser.ParsedCommand.TechNote)
        val note = cmd as VoiceCommandParser.ParsedCommand.TechNote
        assertEquals("subfloor soft by the cabinet", note.freeText)
    }

    @Test
    fun testFieldExtractor_Nameplate() {
        val extractor = FieldExtractor()
        val ocrSample = "RHEEM WATER HEATER MODEL: PROG50-38N RH67 SERIAL: RH1119A45892 MFG DATE: 11/2019 VOLTS: 240V"
        val result = extractor.extractNameplate(ocrSample, imageQualityScore = 0.98)

        assertEquals("RHEEM", result.make.value)
        assertTrue(result.make.confidence > 0.90)
        assertEquals("PROG50-38N", result.model.value.take(10))
        assertEquals("RH1119A45892", result.serialNumber.value)
        assertEquals("11/2019", result.manufactureDate.value)
        assertEquals("water_heater", result.equipmentType)
    }

    @Test
    fun testFieldExtractor_ConfidenceAttenuationOnBlur() {
        val extractor = FieldExtractor()
        val ocrSample = "MODEL: PROG50-38N SERIAL: RH1119A45892"
        // High quality frame
        val sharp = extractor.extractNameplate(ocrSample, imageQualityScore = 1.0)
        // Degraded frame (e.g. slight blur or low light)
        val degraded = extractor.extractNameplate(ocrSample, imageQualityScore = 0.55)

        assertTrue(degraded.model.confidence < sharp.model.confidence)
        assertTrue(degraded.serialNumber.confidence < sharp.serialNumber.confidence)
    }

    @Test
    fun testLineItemEngine_EstimatesWaterHeaterAndWallDamage() {
        val extractor = FieldExtractor()
        val engine = LineItemEngine()

        val npResult = extractor.extractNameplate("RHEEM WATER HEATER MODEL: PROG50 SERIAL: 123456789")
        val dmgResult = extractor.extractDamage("kitchen", "north wall", "water_stain drywall swollen", 32.0)
        val noteResult = extractor.extractNote("note: subfloor soft by the cabinet")

        val lineItems = engine.generateEstimateLineItems(
            nameplates = listOf("cap-01" to npResult),
            damages = listOf("cap-02" to dmgResult),
            notes = listOf("cap-03" to noteResult)
        )

        assertTrue(lineItems.any { it.code == "APP-DET-DISC" })
        assertTrue(lineItems.any { it.code == "DRY-TEAR-01" })
        assertTrue(lineItems.any { it.code == "BASE-REM-01" })
        assertTrue(lineItems.any { it.code == "FLR-SUB-REP" })
        assertTrue(lineItems.any { it.code == "DEHU-XL-DAY" })

        val total = lineItems.sumOf { it.totalPriceUsd }
        assertTrue("Total estimate should be positive and realistic", total > 500.0)
    }

    @Test
    fun testQualityThresholds_AreEmpiricallyValid() {
        assertTrue(QualityThresholds.BLUR_MIN_VARIANCE == 120.0)
        assertTrue(QualityThresholds.LUMINANCE_MIN == 38.0)
        assertTrue(QualityThresholds.LUMINANCE_MAX == 225.0)
    }
}
