package com.fieldcapture.app

import com.fieldcapture.app.extraction.*
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.TimeoutException

/**
 * Sample tests for the modular AI extraction pipeline using realistic OCR/vision outputs
 * from genuine-style captured field frames (water heater nameplate, occluded boiler tag,
 * kitchen drywall water damage, and technician voice notes).
 */
class ExtractionPipelineTest {

    @Test
    fun testNameplateExtractor_GenuineWaterHeaterSample_PreservesRawOcr() {
        val extractor = NameplateExtractor()
        val ocrSample = "RHEEM MANUFACTURING CO. WATER HEATER MODEL: XE50T12DE50U0 SER: 2007F123456 MFG DATE: 07/2020 240V 4500W"

        val result = extractor.extract(ocrSample, imageQualityScore = 0.96)

        assertEquals(ocrSample, result.rawOcrText)
        assertEquals("Rheem", result.make.value)
        assertEquals(ExtractionStatus.EXTRACTED, result.make.status)
        assertEquals("XE50T12DE50U0", result.model.value)
        assertEquals("2007F123456", result.serialNumber.value)
        assertEquals("07/2020", result.manufactureDate.value)
        assertTrue(ExtractionValidator().validateNameplate(result).valid)
    }

    @Test
    fun testNameplateExtractor_PartiallyVisibleOccludedText_MarkedPartial() {
        val extractor = NameplateExtractor()
        // Copper pipe occludes trailing characters of model & serial
        val partialOcr = "BRADFORD WHITE WATER HEATER MODEL: RG250T?N SERIAL: PK1839?"

        val result = extractor.extract(partialOcr, imageQualityScore = 0.85)

        assertEquals("Bradford White", result.make.value)
        assertEquals(ExtractionStatus.PARTIAL, result.model.status)
        assertEquals(ExtractionStatus.PARTIAL, result.serialNumber.status)
        assertTrue("Partial confidence must be attenuated", result.serialNumber.confidence < 0.70)
        assertNull("Missing date must be null, never hallucinated", result.manufactureDate.value)
        assertEquals(ExtractionStatus.UNRESOLVED, result.manufactureDate.status)
    }

    @Test
    fun testNameplateExtractor_ApiTimeoutFallback_DoesNotCrash() {
        val extractor = NameplateExtractor()
        val timeoutProxy = NameplateExtractor.VisionProxyClient { _, _, _ ->
            throw TimeoutException("Backend vision proxy timed out after 2500ms")
        }

        val result = extractor.extract(
            rawOcrText = "A.O. SMITH MODEL: EN6-50DORT SERIAL: 19421087452",
            visionProxy = timeoutProxy
        )

        assertEquals("A.O. Smith", result.make.value)
        assertEquals(ExtractionStatus.TIMEOUT_FALLBACK, result.make.status)
        assertEquals("19421087452", result.serialNumber.value)
    }

    @Test
    fun testDamageExtractor_ExtractsAllFourFieldsAndNullUnknowns() {
        val extractor = DamageExtractor()

        val result = extractor.extract(
            roomParam = "kitchen",
            surfaceParam = "north wall",
            visualClues = "water_stain dark discoloration",
            visionSizeEstimateSqFt = 24.0
        )

        assertEquals("kitchen", result.room.value)
        assertEquals("north wall", result.surface.value)
        assertEquals("Water stain", result.damageType.value)
        assertTrue(result.roughSize.value?.contains("24 sq ft") == true)
        assertTrue(ExtractionValidator().validateDamage(result).valid)

        val unknownRoom = extractor.extract(roomParam = "unspecified_room", surfaceParam = null)
        assertNull(unknownRoom.room.value)
        assertEquals(ExtractionStatus.UNRESOLVED, unknownRoom.room.status)
        assertNull(unknownRoom.surface.value)
        assertEquals(ExtractionStatus.UNRESOLVED, unknownRoom.surface.status)
    }

    @Test
    fun testNoteExtractor_ExtractsLocationComponentObservationConditionRepairCategory() {
        val extractor = NoteExtractor()

        val result = extractor.extract("subfloor soft by the cabinet")

        assertEquals("by the cabinet", result.location.value)
        assertEquals("subfloor", result.component.value)
        assertEquals("soft / spongy subfloor", result.observation.value)
        assertEquals("severe_structural", result.condition.value)
        assertEquals("subfloor_replacement", result.repairCategory.value)
        assertTrue(ExtractionValidator().validateNote(result).valid)
    }

    @Test
    fun testExtractionValidator_RejectsHallucinatedPlaceholdersAndBadSchema() {
        val validator = ExtractionValidator()

        val badJson = """
            {
              "make": {"value": "Rheem", "confidence": 0.95, "provenance": "ocr", "status": "EXTRACTED"},
              "model": {"value": "N/A", "confidence": 0.9, "provenance": "ocr", "status": "EXTRACTED"},
              "serialNumber": {"value": "12345", "confidence": 1.5, "provenance": "", "status": "BOGUS"},
              "manufactureDate": {"value": null, "confidence": 0.0, "provenance": "unresolved", "status": "UNRESOLVED"}
            }
        """.trimIndent()

        val check = validator.validateRemoteVisionJson(
            badJson,
            listOf("make", "model", "serialNumber", "manufactureDate")
        )
        assertFalse("Schema validator must reject placeholders, out-of-range confidence, and invalid status", check.valid)
        assertTrue(check.errors.size >= 3)
    }

    @Test
    fun testConfidenceEvaluator_DistinguishesModelConfidenceFromVerifiedAccuracy() {
        val evaluator = ConfidenceEvaluator()
        val pairs = listOf(
            FieldRecord("Rheem", 0.95, "ocr", ExtractionStatus.EXTRACTED) to "Rheem",
            FieldRecord("Lennox", 0.90, "ocr", ExtractionStatus.EXTRACTED) to "Lennox",
            FieldRecord("RG25-T6N", 0.55, "ocr_partial", ExtractionStatus.PARTIAL) to "RG250T6N"
        )

        val metrics = evaluator.computeVerifiedAccuracy(pairs)
        assertEquals(3, metrics.totalSamples)
        assertEquals(2, metrics.correctCount)
        assertEquals(2.0 / 3.0, metrics.verifiedAccuracy, 0.001)
        assertTrue(metrics.meanConfidenceWhenCorrect > metrics.meanConfidenceWhenIncorrect)
    }
}
