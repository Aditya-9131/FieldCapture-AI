package com.fieldcapture.app.voice

import android.util.Log
import java.util.regex.Pattern

/**
 * Modular voice command parser designed for hands-free field technician operations.
 *
 * MODULAR ARCHITECTURE FOR LIVE INTERVIEW:
 * Built using a pluggable CommandHandler registry. During the live interview change drill,
 * adding a fourth command like "capture moisture reading [value] [location]" takes only 5 lines of code
 * without modifying the core state machine.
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

        // Modular 4th command for live session interview drill
        data class CaptureMoistureReading(
            val value: Double,
            val unit: String,
            val location: String,
            val rawText: String
        ) : ParsedCommand()

        data class Unrecognized(
            val rawTranscript: String,
            val reason: String
        ) : ParsedCommand()
    }

    interface CommandMatcher {
        fun matches(rawText: String, cleanText: String): ParsedCommand?
    }

    private val matchers = mutableListOf<CommandMatcher>()

    init {
        registerDefaultMatchers()
    }

    fun registerMatcher(matcher: CommandMatcher) {
        matchers.add(matcher)
    }

    private fun registerDefaultMatchers() {
        // 1. Nameplate Matcher
        matchers.add(object : CommandMatcher {
            private val pattern = Pattern.compile(
                "^(?:capture|take|record|shoot)\\s+(?:nameplate|name\\s*plate|model\\s*plate|serial\\s*tag|tag)",
                Pattern.CASE_INSENSITIVE
            )
            override fun matches(rawText: String, cleanText: String): ParsedCommand? {
                if (pattern.matcher(cleanText).find() || cleanText.equals("capture nameplate", ignoreCase = true)) {
                    return ParsedCommand.CaptureNameplate
                }
                return null
            }
        })

        // 2. Damage Matcher: "capture damage [room] [surface]"
        matchers.add(object : CommandMatcher {
            override fun matches(rawText: String, cleanText: String): ParsedCommand? {
                if (cleanText.startsWith("capture damage", ignoreCase = true)) {
                    val afterDamage = cleanText.substring("capture damage".length).trim()
                    val tokens = afterDamage.split(Regex("\\s+"))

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

                    if (matchedSurface.isEmpty() && tokens.size >= 2) {
                        matchedRoom = tokens.first()
                        matchedSurface = tokens.drop(1).joinToString(" ")
                    }

                    return ParsedCommand.CaptureDamage(
                        room = matchedRoom.ifEmpty { "unspecified_room" },
                        surface = matchedSurface.ifEmpty { "general_surface" },
                        rawText = rawText
                    )
                }
                return null
            }
        })

        // 3. Note Matcher: "note: [free text]"
        matchers.add(object : CommandMatcher {
            private val notePattern = Pattern.compile(
                "^(?:note|technician\\s*note|add\\s*note|voice\\s*note)(?:\\s*:\\s*|\\s+)(.+)$",
                Pattern.CASE_INSENSITIVE
            )
            override fun matches(rawText: String, cleanText: String): ParsedCommand? {
                val matcher = notePattern.matcher(rawText.trim())
                if (matcher.find()) {
                    val content = matcher.group(1)?.trim() ?: ""
                    return ParsedCommand.TechNote(freeText = content)
                }
                return null
            }
        })

        // 4. Live Interview Command: "capture moisture reading [value] [location]"
        // Example: "capture moisture reading 34% kitchen subfloor" or "capture moisture reading 28.5 basement north wall"
        matchers.add(object : CommandMatcher {
            private val moisturePattern = Pattern.compile(
                "^(?:capture|record)?\\s*moisture(?:\\s*reading)?\\s+([0-9]+(?:\\.[0-9]+)?)\\s*(%|wme|percent)?\\s+(?:in\\s+|at\\s+|on\\s+)?(.+)$",
                Pattern.CASE_INSENSITIVE
            )
            override fun matches(rawText: String, cleanText: String): ParsedCommand? {
                val matcher = moisturePattern.matcher(cleanText)
                if (matcher.find()) {
                    val valStr = matcher.group(1) ?: "0"
                    val unit = matcher.group(2) ?: "% WME"
                    val location = matcher.group(3)?.trim() ?: "unspecified_location"
                    val numVal = valStr.toDoubleOrNull() ?: 0.0
                    return ParsedCommand.CaptureMoistureReading(
                        value = numVal,
                        unit = unit,
                        location = location,
                        rawText = rawText
                    )
                }
                return null
            }
        })
    }

    fun parse(transcript: String): ParsedCommand {
        // Clean punctuation while preserving decimal numbers (e.g. "34.5%")
        val clean = transcript.trim()
            .replace(Regex("[,!?;:]"), " ")
            .replace(Regex("\\.(?!\\d)"), "")
            .replace(Regex("\\s+"), " ")

        for (matcher in matchers) {
            val result = matcher.matches(transcript, clean)
            if (result != null) {
                Log.d(TAG, "Parsed voice command: $result from '$transcript'")
                return result
            }
        }

        Log.w(TAG, "Unrecognized voice command: '$transcript'")
        return ParsedCommand.Unrecognized(
            rawTranscript = transcript,
            reason = "Voice input did not match registered command schemas"
        )
    }

    companion object {
        const val TAG = "VoiceCommandParser"
    }
}
