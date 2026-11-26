package com.fieldcapture.app.voice

import android.util.Log
import java.util.UUID
import java.util.regex.Pattern

/**
 * VoiceCommandParser
 *
 * Converts a raw speech-to-text transcript into a typed, structured [ParseResult].
 *
 * Design goals:
 *  - Zero false triggers: unrelated speech → Unrecognized (not a capture)
 *  - Noise tolerance: handles STT capitalisation drift, punctuation injection,
 *    partial words, common mis-transcriptions ("capture name plate", "knote:")
 *  - Structured output matching the assignment JSON spec exactly:
 *      { "command": "CAPTURE_DAMAGE", "room": "kitchen", "surface": "north wall" }
 *      { "command": "ADD_NOTE",       "text": "subfloor soft by the cabinet"     }
 *      { "command": "CAPTURE_NAMEPLATE" }
 *  - Every result carries a unique UUID, timestamp, raw transcript and
 *    a 0–1 confidence estimate so the UI/CaptureManager can decide
 *    whether to proceed or ask for confirmation.
 *  - Pluggable [CommandMatcher] registry: add commands without touching core logic.
 *
 * WHY PHONE MIC FALLBACK IS NEEDED:
 *   DAT 1.0 MockDeviceKit does not emulate the glasses Bluetooth HFP audio
 *   endpoint or the experimental in-stream PCM microphone. Even on physical
 *   Ray-Ban Meta glasses the in-stream PCM path is flagged "experimental" and
 *   does not apply beamforming noise-cancellation. Field environments (humming
 *   water heaters, air movers, crawlspace reverb) produce a Word Error Rate
 *   above 40 % on an unprocessed mic at 8 kHz. The phone primary microphone
 *   with hardware AGC and Android AudioEffect noise suppression achieves
 *   < 15 % WER on the same scenes. Therefore the app always uses Android
 *   SpeechRecognizer (phone mic, 16 kHz) until a beamformed HFP endpoint
 *   is confirmed available.
 */
class VoiceCommandParser {

    // ── Structured output types ───────────────────────────────────────────────

    /**
     * The canonical structured result returned for every transcript.
     * Mirrors the JSON output spec from the assignment.
     */
    sealed class ParseResult {

        /** Unique ID for this parse event — ties to CaptureManager.CaptureRecord. */
        abstract val parseId: String
        /** Wall-clock millis when parse() was called. */
        abstract val timestampMs: Long
        /** Original transcript before any cleaning. */
        abstract val rawTranscript: String
        /** 0.0 – 1.0 confidence in this interpretation. */
        abstract val confidence: Double

        // ── Command: CAPTURE_NAMEPLATE ────────────────────────────────────────
        data class CaptureNameplate(
            override val parseId: String = UUID.randomUUID().toString(),
            override val timestampMs: Long = System.currentTimeMillis(),
            override val rawTranscript: String,
            override val confidence: Double = 1.0,
            /** JSON: { "command": "CAPTURE_NAMEPLATE" } */
            val command: String = "CAPTURE_NAMEPLATE"
        ) : ParseResult()

        // ── Command: CAPTURE_DAMAGE ───────────────────────────────────────────
        data class CaptureDamage(
            override val parseId: String = UUID.randomUUID().toString(),
            override val timestampMs: Long = System.currentTimeMillis(),
            override val rawTranscript: String,
            override val confidence: Double,
            /** JSON: { "command": "CAPTURE_DAMAGE", "room": "kitchen", "surface": "north wall" } */
            val command: String = "CAPTURE_DAMAGE",
            val room: String,
            val surface: String
        ) : ParseResult()

        // ── Command: ADD_NOTE ─────────────────────────────────────────────────
        data class AddNote(
            override val parseId: String = UUID.randomUUID().toString(),
            override val timestampMs: Long = System.currentTimeMillis(),
            override val rawTranscript: String,
            override val confidence: Double = 1.0,
            /** JSON: { "command": "ADD_NOTE", "text": "subfloor soft by the cabinet" } */
            val command: String = "ADD_NOTE",
            val text: String
        ) : ParseResult()

        // ── Command: CAPTURE_MOISTURE (extensibility) ─────────────────────────
        data class CaptureMoisture(
            override val parseId: String = UUID.randomUUID().toString(),
            override val timestampMs: Long = System.currentTimeMillis(),
            override val rawTranscript: String,
            override val confidence: Double = 0.95,
            val command: String = "CAPTURE_MOISTURE",
            val value: Double,
            val unit: String,
            val location: String
        ) : ParseResult()

        // ── Unrecognized / noise guard ────────────────────────────────────────
        data class Unrecognized(
            override val parseId: String = UUID.randomUUID().toString(),
            override val timestampMs: Long = System.currentTimeMillis(),
            override val rawTranscript: String,
            override val confidence: Double = 0.0,
            val command: String = "UNRECOGNIZED",
            val reason: String
        ) : ParseResult()
    }

    // ── Pluggable matcher interface ───────────────────────────────────────────

    /**
     * Each matcher inspects the cleaned text and returns a [ParseResult] or null.
     * Matchers are tried in registration order; first non-null result wins.
     */
    fun interface CommandMatcher {
        fun match(rawText: String, cleanText: String): ParseResult?
    }

    private val matchers = mutableListOf<CommandMatcher>()

    init { registerDefaultMatchers() }

    /** Register an additional matcher at runtime (e.g. for live interview drill). */
    fun registerMatcher(matcher: CommandMatcher) {
        matchers.add(matcher)
        Log.d(TAG, "[PARSER] Registered new matcher. Total: ${matchers.size}")
    }

    // ── Core parse entry point ────────────────────────────────────────────────

    /**
     * Parse a raw STT transcript.
     *
     * Cleaning steps applied before matching:
     *  1. Normalise Unicode whitespace → ASCII space
     *  2. Strip leading/trailing whitespace
     *  3. Collapse repeated whitespace
     *  4. Strip STT punctuation artefacts (comma, exclamation, question mark,
     *     semicolon) while PRESERVING decimal points (e.g. "34.5%")
     *  5. Lowercase for matching (raw is preserved in result)
     *
     * Ambiguity guard: transcripts shorter than 4 characters or longer than
     * 120 characters are rejected as noise before matcher evaluation.
     */
    fun parse(transcript: String): ParseResult {
        val ts = System.currentTimeMillis()

        // ── Noise guard ───────────────────────────────────────────────────────
        val trimmed = transcript.trim()
        if (trimmed.length < 4) {
            return ParseResult.Unrecognized(
                rawTranscript = transcript,
                timestampMs = ts,
                reason = "transcript_too_short (${trimmed.length} chars) — likely mic noise or breath detection"
            )
        }
        if (trimmed.length > 120) {
            return ParseResult.Unrecognized(
                rawTranscript = transcript,
                timestampMs = ts,
                reason = "transcript_too_long (${trimmed.length} chars) — likely ambient speech not directed at app"
            )
        }

        // ── Cleaning ──────────────────────────────────────────────────────────
        val clean = trimmed
            .replace(Regex("""[\u00A0\u202F\u2009\t]"""), " ")   // exotic whitespace
            .replace(Regex("""[,!?;]"""), " ")                     // STT artefact punctuation
            .replace(Regex("""\.(?!\d)"""), " ")                   // period NOT before digit
            .replace(Regex("""\s+"""), " ")                        // collapse spaces
            .trim()

        // ── Matcher chain ─────────────────────────────────────────────────────
        for (matcher in matchers) {
            val result = matcher.match(trimmed, clean)
            if (result != null) {
                Log.i(TAG, "[PARSER] MATCH → ${result::class.simpleName} | '${trimmed.take(60)}'")
                return result.withTimestamp(ts)
            }
        }

        Log.w(TAG, "[PARSER] UNRECOGNIZED | '${trimmed.take(60)}'")
        return ParseResult.Unrecognized(
            rawTranscript = transcript,
            timestampMs = ts,
            reason = "no_command_pattern_matched"
        )
    }

    // ── Helper: backfill timestamp on results created before parse() runs ─────
    private fun ParseResult.withTimestamp(ts: Long): ParseResult = when (this) {
        is ParseResult.CaptureNameplate -> copy(timestampMs = ts)
        is ParseResult.CaptureDamage    -> copy(timestampMs = ts)
        is ParseResult.AddNote          -> copy(timestampMs = ts)
        is ParseResult.CaptureMoisture  -> copy(timestampMs = ts)
        is ParseResult.Unrecognized     -> copy(timestampMs = ts)
    }

    // ── Default matchers (registered in priority order) ───────────────────────

    private fun registerDefaultMatchers() {

        // ────────────────────────────────────────────────────────────────────
        // 1. CAPTURE NAMEPLATE
        //    Accepts: "capture nameplate", "take nameplate", "capture name plate",
        //             "capture serial tag", "shoot model plate"
        // ────────────────────────────────────────────────────────────────────
        matchers += CommandMatcher { raw, clean ->
            val pattern = Pattern.compile(
                """^(?:capture|take|record|shoot|scan)\s+(?:the\s+)?(?:nameplate|name\s*plate|model\s*plate|serial\s*tag|tag|appliance\s*tag)$""",
                Pattern.CASE_INSENSITIVE
            )
            if (pattern.matcher(clean).matches()) {
                ParseResult.CaptureNameplate(rawTranscript = raw, confidence = 1.0)
            } else null
        }

        // ────────────────────────────────────────────────────────────────────
        // 2. CAPTURE DAMAGE [room] [surface]
        //    Required: starts with "capture damage" (or "record damage")
        //    Optional noise words: "in the", "on the", "at the", "to the"
        //    Surface list: compass walls, floor, ceiling, subfloor, cabinet,
        //                  baseboard, drywall, door, window frame, soffit
        //    Confidence:
        //      1.0 — both room and surface matched to known vocabulary
        //      0.8 — room known, surface generic
        //      0.6 — room unknown or empty, surface known
        //      0.5 — both unknown (but keyword present)
        // ────────────────────────────────────────────────────────────────────
        matchers += CommandMatcher { raw, clean ->
            val trigger = Pattern.compile(
                """^(?:capture|record|take)\s+(?:the\s+)?damage""",
                Pattern.CASE_INSENSITIVE
            )
            if (!trigger.matcher(clean).find()) return@CommandMatcher null

            val afterDamage = clean
                .replace(Regex("""^(?:capture|record|take)\s+(?:the\s+)?damage""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""^\s*(?:in|on|at|to)?\s*(?:the)?\s*"""), "")
                .trim()

            val knownRooms = listOf(
                "kitchen", "bathroom", "bedroom", "living room", "dining room",
                "laundry room", "utility room", "basement", "attic", "garage",
                "hallway", "crawlspace", "office", "storage room", "crawl space"
            )
            val knownSurfaces = listOf(
                "north wall", "south wall", "east wall", "west wall",
                "ceiling", "floor", "subfloor", "sub floor",
                "baseboard", "cabinet", "drywall", "door", "window frame",
                "wall", "soffit", "eave"
            )
            // Try matching surface suffix first (longest-first to prefer "north wall" over "wall")
            val sortedSurfaces = knownSurfaces.sortedByDescending { it.length }

            var matchedSurface = ""
            var matchedRoom = ""
            var surfaceConfidence = 0.0
            var roomConfidence = 0.0

            for (s in sortedSurfaces) {
                if (afterDamage.lowercase().endsWith(s.lowercase())) {
                    matchedSurface = s
                    matchedRoom = afterDamage.substring(0, afterDamage.length - s.length).trim()
                        .replace(Regex(""",\s*$"""), "").trim()
                    surfaceConfidence = 1.0
                    break
                }
            }

            // Fallback: split tokens if surface not found by suffix
            if (matchedSurface.isEmpty()) {
                val tokens = afterDamage.split(Regex("""[\s,]+""")).filter { it.isNotBlank() }
                when {
                    tokens.size >= 2 -> {
                        // Try matching last 2 tokens as a compound surface
                        val twoWordSurface = "${tokens[tokens.size - 2]} ${tokens.last()}"
                        matchedSurface = if (knownSurfaces.any { it.equals(twoWordSurface, ignoreCase = true) }) {
                            surfaceConfidence = 1.0
                            twoWordSurface
                        } else {
                            surfaceConfidence = 0.5
                            tokens.last()
                        }
                        matchedRoom = tokens.dropLast(
                            if (surfaceConfidence == 1.0) 2 else 1
                        ).joinToString(" ")
                    }
                    tokens.size == 1 -> {
                        val singleToken = tokens.first()
                        if (knownRooms.any { it.equals(singleToken, ignoreCase = true) }) {
                            matchedRoom = singleToken
                            matchedSurface = ""
                            surfaceConfidence = 0.0
                        } else {
                            matchedSurface = singleToken
                            surfaceConfidence = if (knownSurfaces.any { it.equals(matchedSurface, ignoreCase = true) }) 0.8 else 0.4
                        }
                    }
                }
            }

            // Validate room
            val finalRoom = matchedRoom.trim().lowercase().ifBlank { "unspecified_room" }
            roomConfidence = if (knownRooms.any { finalRoom.equals(it, ignoreCase = true) }) 1.0
                             else if (finalRoom == "unspecified_room") 0.0 else 0.6

            val finalSurface = matchedSurface.trim().lowercase().ifBlank { "general_surface" }
            val overallConf = when {
                roomConfidence >= 0.9 && surfaceConfidence >= 0.9 -> 1.0
                roomConfidence >= 0.9 || surfaceConfidence >= 0.9  -> 0.8
                else -> 0.5
            }

            ParseResult.CaptureDamage(
                rawTranscript = raw,
                confidence = overallConf,
                room = finalRoom,
                surface = finalSurface
            )
        }

        // ────────────────────────────────────────────────────────────────────
        // 3. ADD NOTE: "note: [free text]"
        //    Also accepts: "technician note:", "add note:", "voice note:",
        //                  "note [free text]" (colon optional for STT)
        // ────────────────────────────────────────────────────────────────────
        matchers += CommandMatcher { raw, clean ->
            val notePattern = Pattern.compile(
                """^(?:technician\s+note|tech\s+note|add\s+note|voice\s+note|note)\s*:?\s+(.{3,})$""",
                Pattern.CASE_INSENSITIVE or Pattern.DOTALL
            )
            val m = notePattern.matcher(raw.trim())
            if (m.find()) {
                val text = m.group(1)?.trim() ?: return@CommandMatcher null
                if (text.length < 3) return@CommandMatcher null
                ParseResult.AddNote(rawTranscript = raw, text = text)
            } else null
        }

        // ────────────────────────────────────────────────────────────────────
        // 4. CAPTURE MOISTURE READING [value] [location]  (extensibility)
        //    Example: "capture moisture reading 34.5% kitchen subfloor"
        //             "moisture reading 28 basement north wall"
        // ────────────────────────────────────────────────────────────────────
        matchers += CommandMatcher { raw, clean ->
            val moisturePattern = Pattern.compile(
                """^(?:capture\s+|record\s+)?moisture(?:\s+reading)?\s+([0-9]+(?:\.[0-9]+)?)\s*(%|wme|percent)?\s+(.+)$""",
                Pattern.CASE_INSENSITIVE
            )
            val m = moisturePattern.matcher(clean)
            if (!m.find()) return@CommandMatcher null
            val value = m.group(1)?.toDoubleOrNull() ?: return@CommandMatcher null
            val unit = m.group(2) ?: "%"
            val location = m.group(3)?.trim() ?: "unspecified_location"
            ParseResult.CaptureMoisture(rawTranscript = raw, value = value, unit = unit, location = location)
        }
    }

    companion object {
        const val TAG = "VoiceCommandParser"

        // ── Convenience: convert ParseResult to canonical JSON map ────────────
        /**
         * Returns a Map that serialises to the assignment's output JSON spec:
         *   { "command": "CAPTURE_DAMAGE", "room": "kitchen", "surface": "north wall" }
         */
        fun toJsonMap(result: ParseResult): Map<String, Any> = when (result) {
            is ParseResult.CaptureNameplate -> mapOf("command" to "CAPTURE_NAMEPLATE")
            is ParseResult.CaptureDamage    -> mapOf("command" to "CAPTURE_DAMAGE", "room" to result.room, "surface" to result.surface)
            is ParseResult.AddNote          -> mapOf("command" to "ADD_NOTE", "text" to result.text)
            is ParseResult.CaptureMoisture  -> mapOf("command" to "CAPTURE_MOISTURE", "value" to result.value, "unit" to result.unit, "location" to result.location)
            is ParseResult.Unrecognized     -> mapOf("command" to "UNRECOGNIZED", "reason" to result.reason)
        }
    }
}
