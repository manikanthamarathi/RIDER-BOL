package com.example.voice

import java.util.Locale

/**
 * Result of matching a continuous speech transcript against the assistant's wake name.
 */
sealed interface WakeWordMatchResult {
    /** Rider called the assistant's name alone (e.g., "Rider Bol" or custom name) -> wake up and listen for command. */
    data class WakeOnly(val matchedName: String) : WakeWordMatchResult

    /** Rider called the name + command in one phrase (e.g., "Rider Bol what's today's things"). */
    data class WakeWithCommand(
        val matchedName: String,
        val strippedCommand: String
    ) : WakeWordMatchResult

    /** Ambient speech or noise without wake phrase -> stay in silent standby. */
    data object NoWakeMatch : WakeWordMatchResult
}

/**
 * Multilingual, road-noise tolerant wake-word matcher.
 * Defaults to "Rider Bol" and lets the rider optionally set any custom wake name they prefer.
 */
object WakeWordMatcher {

    const val DEFAULT_WAKE_NAME: String = "Rider Bol"

    private val greetingPrefixes = listOf(
        "hey", "ok", "okay", "hi", "hello", "oye", "arey", "sun", "suno",
        "ಹೇ", "ಹಲೋ", "हे", "सुनो", "ஹே", "హే", "ഹേ"
    )

    private val universalFallbackAliases = listOf(
        "rider bol", "rider ball", "rider bowl", "rider bold", "rider goal", "hey rider",
        "ರೈಡರ್ ಬೋಲ್", "राइडर बोल", "ரைடர் போல்", "రైడర్ బోల్", "റൈഡർ ബോൾ",
        "রাইডার বোল", "રાઇડર બોલ", "ਰਾਈਡਰ ਬੋਲ", "ରାଇଡର ବୋଲ"
    )

    fun buildAliasesFor(assistantName: String): List<String> {
        val cleaned = assistantName.trim().lowercase(Locale.ROOT).ifBlank { DEFAULT_WAKE_NAME.lowercase(Locale.ROOT) }
        val customList = if (cleaned == "rider bol") {
            emptyList()
        } else {
            listOf(cleaned)
        }
        return (customList + universalFallbackAliases)
            .map { it.trim().lowercase(Locale.ROOT) }
            .filter { it.isNotBlank() }
            .distinct()
            .sortedByDescending { it.length }
    }

    /**
     * Checks whether [transcript] invokes the assistant by [assistantName] (default "Rider Bol").
     * If a command immediately follows the name, returns [WakeWordMatchResult.WakeWithCommand]
     * with the wake prefix stripped cleanly.
     */
    fun match(transcript: String, assistantName: String): WakeWordMatchResult {
        val raw = transcript.trim()
        if (raw.isBlank()) return WakeWordMatchResult.NoWakeMatch

        val resolvedName = assistantName.trim().ifBlank { DEFAULT_WAKE_NAME }
        val normalized = raw
            .lowercase(Locale.ROOT)
            .replace(Regex("[,!?.:;।]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        val aliases = buildAliasesFor(resolvedName)

        for (alias in aliases) {
            val regex = Regex("(?:^|\\s)(?:(?:${greetingPrefixes.joinToString("|")})\\s+)?${Regex.escape(alias)}(?:\\s|$)")
            val matchResult = regex.find(normalized)
            if (matchResult != null) {
                val remainder = normalized.substring(matchResult.range.last + 1).trim()
                val leadingContext = normalized.substring(0, matchResult.range.first).trim()
                val combinedCommand = when {
                    remainder.isNotBlank() -> remainder
                    leadingContext.isNotBlank() && leadingContext !in greetingPrefixes -> leadingContext
                    else -> ""
                }
                return if (combinedCommand.isNotBlank()) {
                    WakeWordMatchResult.WakeWithCommand(
                        matchedName = resolvedName,
                        strippedCommand = combinedCommand
                    )
                } else {
                    WakeWordMatchResult.WakeOnly(
                        matchedName = resolvedName
                    )
                }
            }
        }
        return WakeWordMatchResult.NoWakeMatch
    }
}
