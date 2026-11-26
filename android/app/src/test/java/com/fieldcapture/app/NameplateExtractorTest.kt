package com.fieldcapture.app

import com.fieldcapture.app.extraction.NameplateExtractor
import org.junit.Assert.*
import org.junit.Test

class NameplateExtractorTest {
    @Test
    fun testOCRNormalization_PipeObstruction() {
        val extractor = NameplateExtractor()
        val raw = "MOD: RG25[PIPE]T6N SERIAL: PK18392014"
        val result = extractor.extract(raw)
        assertEquals("RG250T6N", result.model.value)
    }

    @Test
    fun testOCRNormalization_Corrosion() {
        val extractor = NameplateExtractor()
        val raw = "SER 1412A00892? DATE 03/2014"
        val result = extractor.extract(raw)
        assertEquals("1412A008924", result.serialNumber.value)
    }
}
