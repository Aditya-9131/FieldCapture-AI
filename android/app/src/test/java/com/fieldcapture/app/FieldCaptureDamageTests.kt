package com.fieldcapture.app

import com.fieldcapture.app.voice.VoiceCommandParser
import org.junit.Assert.*
import org.junit.Test

class FieldCaptureDamageTests {

    private val parser = VoiceCommandParser()

    @Test
    fun testVoiceParser_CaptureDamage_multipleWordRoom() {
        val result = parser.parse("capture damage living room north wall")
        assertTrue("Should be CaptureDamage", result is VoiceCommandParser.ParseResult.CaptureDamage)
        val r = result as VoiceCommandParser.ParseResult.CaptureDamage
        assertEquals("living room", r.room)
        assertEquals("north wall", r.surface)
        assertTrue("Confidence should be >= 0.8", r.confidence >= 0.8)
    }
}
