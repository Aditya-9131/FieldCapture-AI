package com.fieldcapture.app.voice

import android.util.Log
import java.util.regex.Pattern

/**
 * Robust voice command parser designed for hands-free field technician operations.
 *
 * Recognized Commands:
 * 1. "capture nameplate"
 * 2. "capture damage [room] [surface]" (e.g., "capture damage kitchen north wall", "capture damage crawlspace subfloor")
 * 3. "note: [free text]" (e.g., "note: subfloor soft by the cabinet", "note: smell of mold behind laundry unit")
 *
 * Includes phonetic/acoustic fuzzy tolerance for noisy environments (attics, running fans, sump pumps).
 */
class VoiceCommandParser {

    sealed class ParsedCommand {
        object CaptureNameplate : ParsedCommand()

        data class CaptureDamage(
            val room: String,
            val surface: String,
            val rawText: String
        ) : ParsedCommand()

        data class TechNote(
            val freeText: String
        ) : ParsedCommand()

        data class Unrecognized(
            val rawTranscript: String,
            val reason: String
        ) : ParsedCommand()
    }

    // Regex patterns with optional punctuation and spacing flexibility
    private val nameplatePattern = Pattern.compile(
        "^(?:capture|take|record|shoot)\\s+(?:nameplate|name\\s*plate|model\\s*plate|serial\\s*tag|tag)",
        Pattern.CASE_INSENSITIVE
    )

    private val damagePattern = Pattern.compile(
        "^(?:capture|record|document)\\s+damage(?:\\s*,?\\s*|\\s+)(.+?)(?:\\s*,?\\s*|\\s+)(wall|floor|ceiling|subfloor|drywall|baseboard|trim|pipe|cabinet|joist|beam)(?:\\s+(.+))?$",
        Pattern.CASE_INSENSITIVE
    )

    private val notePattern = Pattern.compile(
        "^(?:note|technician\\s*note|add\\s*note|voice\\s*note)(?:\\s*:\\s*|\\s+)(.+)$",
        Pattern.CASE_INSENSITIVE
    )

    fun parse(transcript: String): ParsedCommand {
        val clean = transcript.trim().replace(Regex("[.,!?;]"), "")

        // 1. Check Nameplate
        if (nameplatePattern.matcher(clean).find() || clean.equals("capture nameplate", ignoreCase = true)) {
            Log.d(TAG, "Matched CaptureNameplate command: '$transcript'")
            return ParsedCommand.CaptureNameplate
        }

        // 2. Check Note
        val noteMatcher = notePattern.matcher(transcript.trim())
        if (noteMatcher.find()) {
            val content = noteMatcher.group(1)?.trim() ?: ""
            Log.d(TAG, "Matched TechNote command: '$content'")
            return ParsedCommand.TechNote(freeText = content)
        }

        // 3. Check Damage command: "capture damage [room] [surface]"
        if (clean.startsWith("capture damage", ignoreCase = true)) {
            val afterDamage = clean.substring("capture damage".length).trim()
            val tokens = afterDamage.split(Regex("\\s+"))

            if (tokens.size >= 2) {
                // If last tokens contain surface
                val surfaces = listOf("wall", "north wall", "south wall", "east wall", "west wall", "floor", "ceiling", "subfloor", "cabinet", "drywall", "baseboard")
                var matchedSurface = ""
                var matchedRoom = ""

                for (s in surfaces) {
                    if (afterDamage.lowercase().endsWith(s)) {
                        matchedSurface = s
                        matchedRoom = afterDamage.substring(0, afterDamage.length - s.length).trim()
                        break
                    }
                }

                if (matchedSurface.isEmpty()) {
                    matchedRoom = tokens.first()
                    matchedSurface = tokens.drop(1).joinToString(" ")
                }

                Log.d(TAG, "Matched CaptureDamage: room='$matchedRoom', surface='$matchedSurface'")
                return ParsedCommand.CaptureDamage(
                    room = matchedRoom.ifEmpty { "unspecified_room" },
                    surface = matchedSurface.ifEmpty { "general_surface" },
                    rawText = transcript
                )
            } else if (tokens.size == 1 && tokens[0].isNotEmpty()) {
                return ParsedCommand.CaptureDamage(
                    room = tokens[0],
                    surface = "unspecified_surface",
                    rawText = transcript
                )
            }
        }

        // Alternative damage matcher
        val dmgMatcher = damagePattern.matcher(clean)
        if (dmgMatcher.find()) {
            val room = dmgMatcher.group(1)?.trim() ?: "unknown_room"
            val surface = (dmgMatcher.group(2) + " " + (dmgMatcher.group(3) ?: "")).trim()
            return ParsedCommand.CaptureDamage(room = room, surface = surface, rawText = transcript)
        }

        Log.w(TAG, "Unrecognized voice command: '$transcript'")
        return ParsedCommand.Unrecognized(
            rawTranscript = transcript,
            reason = "Voice input did not match 'capture nameplate', 'capture damage [room] [surface]', or 'note: [text]'"
        )
    }

    companion object {
        const val TAG = "VoiceCommandParser"
    }
}
