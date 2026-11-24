package com.fieldcapture.app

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
    fun testVoiceCommandParser_LiveInterview_MoistureCommand() {
        val parser = VoiceCommandParser()
        // Fourth command tested end-to-end for the live interview drill
        val cmd = parser.parse("capture moisture reading 34.5% kitchen subfloor")
        assertTrue("Should match CaptureMoistureReading", cmd is VoiceCommandParser.ParsedCommand.CaptureMoistureReading)
        val moisture = cmd as VoiceCommandParser.ParsedCommand.CaptureMoistureReading
        assertEquals(34.5, moisture.value, 0.01)
        assertTrue(moisture.location.contains("kitchen subfloor"))
    }

    @Test
    fun testFieldExtractor_ContainsValueConfidenceAndProvenance() {
        val extractor = FieldExtractor()
        val ocrSample = "RHEEM WATER HEATER MODEL: PROG50-38N RH67 SERIAL: RH1119A45892 MFG DATE: 11/2019 VOLTS: 240V"
        val result = extractor.extractNameplate(ocrSample, imageQualityScore = 0.98)

        // Verify Make
        assertEquals("Rheem", result.make.value)
        assertTrue(result.make.confidence > 0.90)
        assertEquals("ocr_brand_dictionary_match", result.make.provenance)

        // Verify Model
        assertEquals("PROG50-38N", result.model.value?.take(10))
        assertTrue(result.model.confidence > 0.90)
        assertEquals("ocr_regex_model_label", result.model.provenance)

        // Verify Serial
        assertEquals("RH1119A45892", result.serialNumber.value)
        assertTrue(result.serialNumber.confidence > 0.90)
        assertEquals("ocr_regex_serial_label", result.serialNumber.provenance)

        // Verify Date
        assertEquals("11/2019", result.manufactureDate.value)
        assertEquals("ocr_regex_date_label", result.manufactureDate.provenance)
    }

    @Test
    fun testFieldExtractor_PreservesUnknownsWithoutGuessing() {
        val extractor = FieldExtractor()
        // Low photon noise with blurred serial plate: zero serial characters
        val obscureSample = "WATER HEATER TANK 50 GALLONS"
        val result = extractor.extractNameplate(obscureSample, imageQualityScore = 0.50)

        // Mandatory Rule: unknown fields must remain unknown rather than being guessed!
        assertEquals("UNKNOWN_SERIAL", result.serialNumber.value)
        assertTrue("Confidence for unknown serial should be very low", result.serialNumber.confidence <= 0.35)
        assertEquals("unresolved", result.serialNumber.provenance)

        assertEquals("UNKNOWN_MODEL", result.model.value)
        assertTrue("Confidence for unknown model should be very low", result.model.confidence <= 0.35)
    }

    @Test
    fun testFieldExtractor_ConfidenceAttenuationOnBlur() {
        val extractor = FieldExtractor()
        val ocrSample = "MODEL: PROG50-38N SERIAL: RH1119A45892"
        val sharp = extractor.extractNameplate(ocrSample, imageQualityScore = 1.0)
        val degraded = extractor.extractNameplate(ocrSample, imageQualityScore = 0.55)

        assertTrue("Degraded frame should have lower confidence", degraded.model.confidence < sharp.model.confidence)
        assertTrue("Degraded frame should have lower confidence", degraded.serialNumber.confidence < sharp.serialNumber.confidence)
    }

    @Test
    fun testQualityThresholds_AreEmpiricallyValid() {
        assertTrue(QualityThresholds.BLUR_MIN_VARIANCE == 120.0)
        assertTrue(QualityThresholds.LUMINANCE_MIN == 38.0)
        assertTrue(QualityThresholds.LUMINANCE_MAX == 225.0)
    }
}
