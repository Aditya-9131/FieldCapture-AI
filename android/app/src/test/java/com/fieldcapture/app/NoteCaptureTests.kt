package com.fieldcapture.app

import com.fieldcapture.app.extraction.NoteExtractor
import com.fieldcapture.app.voice.VoiceCommandParser
import org.junit.Assert.*
import org.junit.Test

class NoteCaptureTests {
    private val parser = VoiceCommandParser()
    private val extractor = NoteExtractor()

    @Test
    fun testVoiceParser_EmptyNote() {
        val result = parser.parse("note: ")
        assertTrue("Should be Unrecognized if too short", result is VoiceCommandParser.ParseResult.Unrecognized)
    }

    @Test
    fun testVoiceParser_ExtraSpaces() {
        val result = parser.parse("note:    ceiling has a brown water stain   ")
        assertTrue("Should parse note", result is VoiceCommandParser.ParseResult.AddNote)
        val r = result as VoiceCommandParser.ParseResult.AddNote
        assertEquals("ceiling has a brown water stain", r.text)
    }

    @Test
    fun testVoiceParser_UppercaseNote() {
        val result = parser.parse("NOTE: STRONG DAMP SMELL INSIDE CUPBOARD")
        assertTrue("Should parse uppercase note", result is VoiceCommandParser.ParseResult.AddNote)
        val r = result as VoiceCommandParser.ParseResult.AddNote
        assertEquals("STRONG DAMP SMELL INSIDE CUPBOARD", r.text)
    }

    @Test
    fun testNoteExtractor_LocationAndComponent() {
        val r1 = extractor.extract("water leaking near the kitchen sink")
        assertEquals("near the kitchen sink", r1.location.value)
        assertEquals("sink", r1.component.value)
        assertEquals("active water leak", r1.observation.value)

        val r2 = extractor.extract("ceiling has a brown water stain")
        assertEquals("ceiling", r2.component.value)
        assertEquals("water stain", r2.observation.value)

        val r3 = extractor.extract("strong damp smell inside cupboard")
        assertEquals("inside cupboard", r3.location.value)
        assertEquals("cabinet", r3.component.value)
        assertEquals("suspected microbial / mold growth or damp smell", r3.observation.value)

        val r4 = extractor.extract("floor feels soft near bathroom door")
        assertEquals("near bathroom door", r4.location.value)
        assertEquals("floor", r4.component.value)
        assertEquals("soft / spongy subfloor", r4.observation.value)
    }

    @Test
    fun testNoteExtractor_MissingComponent() {
        val result = extractor.extract("general damp smell in the hallway")
        assertEquals("hallway", result.location.value)
        assertNull(result.component.value)
    }
}
