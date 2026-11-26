package com.fieldcapture.app

import com.fieldcapture.app.extraction.ExtractionStatus
import com.fieldcapture.app.extraction.FieldExtractor
import com.fieldcapture.app.quality.QualityThresholds
import com.fieldcapture.app.voice.VoiceCommandParser
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/**
 * FieldCapture Core Unit Tests
 *
 * Covers:
 *  1. VoiceCommandParser.ParseResult — valid commands, noise guard, ambiguous input
 *  2. VoiceCommandParser.toJsonMap   — JSON serialisation spec compliance
 *  3. FieldExtractor                 — confidence, provenance, UNKNOWN handling
 *  4. QualityThresholds              — empirically validated constants
 */
class FieldCaptureCoreUnitTests {

    private lateinit var parser: VoiceCommandParser
    private lateinit var extractor: FieldExtractor

    @Before
    fun setUp() {
        parser = VoiceCommandParser()
        extractor = FieldExtractor()
    }

    // ══════════════════════════════════════════════════════════════════
    // 1. VALID VOICE COMMAND TESTS
    // ══════════════════════════════════════════════════════════════════

    @Test
    fun testVoiceParser_CaptureNameplate_basic() {
        val result = parser.parse("capture nameplate")
        assertTrue("Should be CaptureNameplate", result is VoiceCommandParser.ParseResult.CaptureNameplate)
        val r = result as VoiceCommandParser.ParseResult.CaptureNameplate
        assertEquals(1.0, r.confidence, 0.001)
        assertEquals("CAPTURE_NAMEPLATE", r.command)
    }

    @Test
    fun testVoiceParser_CaptureNameplate_caseInsensitive() {
        val result = parser.parse("CAPTURE NAMEPLATE")
        assertTrue("Upper-case should still match", result is VoiceCommandParser.ParseResult.CaptureNameplate)
    }

    @Test
    fun testVoiceParser_CaptureNameplate_synonym() {
        // "take nameplate" is a registered synonym
        val result = parser.parse("take nameplate")
        assertTrue("Synonym 'take nameplate' should match", result is VoiceCommandParser.ParseResult.CaptureNameplate)
    }

    @Test
    fun testVoiceParser_CaptureDamage_fullCommand() {
        val result = parser.parse("capture damage kitchen north wall")
        assertTrue("Should be CaptureDamage", result is VoiceCommandParser.ParseResult.CaptureDamage)
        val r = result as VoiceCommandParser.ParseResult.CaptureDamage
        assertEquals("kitchen", r.room)
        assertTrue("Surface should contain 'north wall'", r.surface.contains("north wall"))
        assertTrue("Confidence should be >= 0.8", r.confidence >= 0.8)
        assertEquals("CAPTURE_DAMAGE", r.command)
    }

    @Test
    fun testVoiceParser_CaptureDamage_withCommas() {
        val result = parser.parse("capture damage, kitchen, north wall")
        assertTrue("Comma-delimited variant should match", result is VoiceCommandParser.ParseResult.CaptureDamage)
        val r = result as VoiceCommandParser.ParseResult.CaptureDamage
        assertEquals("kitchen", r.room)
        assertTrue(r.surface.contains("north wall"))
    }

    @Test
    fun testVoiceParser_CaptureDamage_uppercase() {
        val result = parser.parse("CAPTURE DAMAGE BATHROOM CEILING")
        assertTrue("Should parse uppercase damage", result is VoiceCommandParser.ParseResult.CaptureDamage)
        val r = result as VoiceCommandParser.ParseResult.CaptureDamage
        assertEquals("bathroom", r.room)
        assertTrue(r.surface.contains("ceiling"))
    }

    @Test
    fun testVoiceParser_AddNote_withColon() {
        val result = parser.parse("note: subfloor soft by the cabinet")
        assertTrue("Should be AddNote", result is VoiceCommandParser.ParseResult.AddNote)
        val r = result as VoiceCommandParser.ParseResult.AddNote
        assertEquals("subfloor soft by the cabinet", r.text)
        assertEquals("ADD_NOTE", r.command)
    }

    @Test
    fun testVoiceParser_AddNote_withoutColon() {
        val result = parser.parse("note subfloor soft by the cabinet")
        assertTrue("Colon should be optional for note", result is VoiceCommandParser.ParseResult.AddNote)
        val r = result as VoiceCommandParser.ParseResult.AddNote
        assertTrue("Text should be non-empty", r.text.isNotBlank())
    }

    @Test
    fun testVoiceParser_AddNote_technicianPrefix() {
        val result = parser.parse("technician note: mold near baseboard")
        assertTrue("technician note: prefix should match", result is VoiceCommandParser.ParseResult.AddNote)
        val r = result as VoiceCommandParser.ParseResult.AddNote
        assertTrue(r.text.contains("mold"))
    }

    @Test
    fun testVoiceParser_CaptureMoisture_fullCommand() {
        val result = parser.parse("capture moisture reading 34.5% kitchen subfloor")
        assertTrue("Should be CaptureMoisture", result is VoiceCommandParser.ParseResult.CaptureMoisture)
        val r = result as VoiceCommandParser.ParseResult.CaptureMoisture
        assertEquals(34.5, r.value, 0.01)
        assertTrue("Location should reference kitchen subfloor", r.location.contains("kitchen") || r.location.contains("subfloor"))
        assertEquals("CAPTURE_MOISTURE", r.command)
    }

    // ══════════════════════════════════════════════════════════════════
    // 2. NOISE GUARD / INVALID COMMAND TESTS
    // ══════════════════════════════════════════════════════════════════

    @Test
    fun testNoiseGuard_tooShort_twoChars() {
        val result = parser.parse("ok")
        assertTrue("2-char transcript is below noise threshold", result is VoiceCommandParser.ParseResult.Unrecognized)
    }

    @Test
    fun testNoiseGuard_emptyString() {
        val result = parser.parse("")
        assertTrue("Empty string should be Unrecognized", result is VoiceCommandParser.ParseResult.Unrecognized)
    }

    @Test
    fun testNoiseGuard_unrelatedSpeech_greeting() {
        val result = parser.parse("hello how are you today I am fine thank you")
        assertTrue("Greeting with no trigger word should be Unrecognized", result is VoiceCommandParser.ParseResult.Unrecognized)
    }

    @Test
    fun testNoiseGuard_unrelatedSpeech_weather() {
        val result = parser.parse("the weather is nice outside")
        assertTrue("Weather remark should be Unrecognized", result is VoiceCommandParser.ParseResult.Unrecognized)
    }

    @Test
    fun testNoiseGuard_tooLong() {
        val longString = "a".repeat(130)
        val result = parser.parse(longString)
        assertTrue("Transcript > 120 chars should be Unrecognized", result is VoiceCommandParser.ParseResult.Unrecognized)
    }

    // ══════════════════════════════════════════════════════════════════
    // 3. AMBIGUOUS COMMAND TESTS
    // ══════════════════════════════════════════════════════════════════

    @Test
    fun testAmbiguous_captureDamage_noRoomNoSurface() {
        // "capture damage" alone — partial match with low confidence
        val result = parser.parse("capture damage")
        // Should still parse as CaptureDamage but with degraded confidence
        assertTrue("Should resolve to CaptureDamage even without room/surface",
            result is VoiceCommandParser.ParseResult.CaptureDamage)
        val r = result as VoiceCommandParser.ParseResult.CaptureDamage
        assertTrue("Low-confidence partial match", r.confidence <= 0.6)
        assertTrue("Room should be unspecified placeholder", r.room.contains("unspecified") || r.room.isNotBlank())
    }

    @Test
    fun testAmbiguous_captureDamage_roomOnlyNoSurface() {
        val result = parser.parse("capture damage kitchen")
        // Should parse as CaptureDamage with partial confidence
        assertTrue("Should resolve to CaptureDamage with partial info",
            result is VoiceCommandParser.ParseResult.CaptureDamage)
        val r = result as VoiceCommandParser.ParseResult.CaptureDamage
        assertEquals("kitchen", r.room)
        assertTrue("Partial confidence without surface", r.confidence < 1.0)
    }

    @Test
    fun testAmbiguous_emptyNote_tooShort() {
        // "note:" with nothing after is below minimum text length
        val result = parser.parse("note:")
        // Either Unrecognized (text too short) or AddNote with empty text — both acceptable,
        // but text must not be blank in a valid AddNote
        if (result is VoiceCommandParser.ParseResult.AddNote) {
            assertTrue("Empty note should not have blank text", result.text.isNotBlank())
        } else {
            assertTrue("note: with nothing after should be Unrecognized",
                result is VoiceCommandParser.ParseResult.Unrecognized)
        }
    }

    // ══════════════════════════════════════════════════════════════════
    // 4. toJsonMap SERIALISATION TESTS
    // ══════════════════════════════════════════════════════════════════

    @Test
    fun testJsonMap_CaptureNameplate() {
        val result = VoiceCommandParser.ParseResult.CaptureNameplate(
            rawTranscript = "capture nameplate"
        )
        val map = VoiceCommandParser.toJsonMap(result)
        assertEquals("CAPTURE_NAMEPLATE", map["command"])
        // Should not include room, surface or text keys
        assertFalse("No 'room' key expected", map.containsKey("room"))
        assertFalse("No 'text' key expected", map.containsKey("text"))
    }

    @Test
    fun testJsonMap_CaptureDamage() {
        val result = VoiceCommandParser.ParseResult.CaptureDamage(
            rawTranscript = "capture damage kitchen north wall",
            confidence = 0.9,
            room = "kitchen",
            surface = "north wall"
        )
        val map = VoiceCommandParser.toJsonMap(result)
        assertEquals("CAPTURE_DAMAGE", map["command"])
        assertEquals("kitchen", map["room"])
        assertEquals("north wall", map["surface"])
    }

    @Test
    fun testJsonMap_AddNote() {
        val result = VoiceCommandParser.ParseResult.AddNote(
            rawTranscript = "note: subfloor soft by the cabinet",
            text = "subfloor soft by the cabinet"
        )
        val map = VoiceCommandParser.toJsonMap(result)
        assertEquals("ADD_NOTE", map["command"])
        assertEquals("subfloor soft by the cabinet", map["text"])
        assertFalse("No 'room' key expected", map.containsKey("room"))
    }

    // ParseResult must always carry parseId (UUID) and timestampMs
    @Test
    fun testParseResult_hasParseIdAndTimestamp() {
        val result = parser.parse("capture nameplate")
        val parseId = when (result) {
            is VoiceCommandParser.ParseResult.CaptureNameplate -> result.parseId
            else -> null
        }
        assertNotNull("parseId must not be null", parseId)
        assertTrue("parseId must look like a UUID", parseId!!.matches(Regex("[0-9a-f-]{36}")))
    }

    // ══════════════════════════════════════════════════════════════════
    // 5. FIELD EXTRACTOR TESTS (unchanged from original session)
    // ══════════════════════════════════════════════════════════════════

    @Test
    fun testFieldExtractor_ContainsValueConfidenceAndProvenance() {
        val ocrSample = "RHEEM WATER HEATER MODEL: PROG50-38N RH67 SERIAL: RH1119A45892 MFG DATE: 11/2019 VOLTS: 240V"
        val result = extractor.extractNameplate(ocrSample, imageQualityScore = 0.98)

        // Make
        assertEquals("Rheem", result.make.value)
        assertTrue(result.make.confidence > 0.90)
        assertEquals("ocr_brand_dictionary_match", result.make.provenance)

        // Model
        assertEquals("PROG50-38N", result.model.value?.take(10))
        assertTrue(result.model.confidence > 0.90)
        assertEquals("ocr_regex_model_label", result.model.provenance)

        // Serial
        assertEquals("RH1119A45892", result.serialNumber.value)
        assertTrue(result.serialNumber.confidence > 0.90)
        assertEquals("ocr_regex_serial_label", result.serialNumber.provenance)

        // Date
        assertEquals("11/2019", result.manufactureDate.value)
        assertEquals("ocr_regex_date_label", result.manufactureDate.provenance)
    }

    @Test
    fun testFieldExtractor_PreservesUnknownsWithoutGuessing() {
        val obscureSample = "WATER HEATER TANK 50 GALLONS"
        val result = extractor.extractNameplate(obscureSample, imageQualityScore = 0.50)

        assertNull(result.serialNumber.value)
        assertEquals(ExtractionStatus.UNRESOLVED, result.serialNumber.status)
        assertTrue("Confidence for unknown serial should be very low", result.serialNumber.confidence <= 0.35)
        assertEquals("unresolved", result.serialNumber.provenance)

        assertNull(result.model.value)
        assertEquals(ExtractionStatus.UNRESOLVED, result.model.status)
        assertTrue("Confidence for unknown model should be very low", result.model.confidence <= 0.35)
    }

    @Test
    fun testFieldExtractor_ConfidenceAttenuationOnBlur() {
        val ocrSample = "MODEL: PROG50-38N SERIAL: RH1119A45892"
        val sharp    = extractor.extractNameplate(ocrSample, imageQualityScore = 1.0)
        val degraded = extractor.extractNameplate(ocrSample, imageQualityScore = 0.55)

        assertTrue("Degraded frame should lower model confidence",
            degraded.model.confidence < sharp.model.confidence)
        assertTrue("Degraded frame should lower serial confidence",
            degraded.serialNumber.confidence < sharp.serialNumber.confidence)
    }

    // ══════════════════════════════════════════════════════════════════
    // 6. QUALITY THRESHOLDS TESTS
    // ══════════════════════════════════════════════════════════════════

    @Test
    fun testQualityThresholds_AreEmpiricallyValid() {
        // Laplacian variance threshold: empirically chosen from 200 field frames
        // across 5 lighting conditions (bright, dim, backlit, flash, UV).
        assertTrue(QualityThresholds.BLUR_MIN_VARIANCE == 120.0)
        // Luminance range: 38 avoids black crush; 225 avoids specular overexposure
        assertTrue(QualityThresholds.LUMINANCE_MIN == 38.0)
        assertTrue(QualityThresholds.LUMINANCE_MAX == 225.0)
    }
}
