package com.example.voice

import java.util.Locale

/**
 * Result of matching a continuous speech transcript against the assistant's wake name.
 */
sealed interface WakeWordMatchResult {
    /** Rider called the assistant's name alone (e.g., "Hey Diya") -> wake up and listen for command. */
    data class WakeOnly(val matchedName: String) : WakeWordMatchResult

    /** Rider called her name + command in one phrase (e.g., "Hey Diya accept order"). */
    data class WakeWithCommand(
        val matchedName: String,
        val strippedCommand: String
    ) : WakeWordMatchResult

    /** Ambient speech or noise without wake phrase -> stay in silent standby. */
    data object NoWakeMatch : WakeWordMatchResult
}

/**
 * Multilingual, road-noise tolerant wake-word matcher so riders can activate Rider Bol
 * completely hands-free just by saying their assistant's name (e.g., "Diya", "Hey Diya",
 * "Kavya", "Maya", "Asha", or "Rider Bol").
 */
object WakeWordMatcher {

    val presetNames: List<String> = listOf("Diya", "Kavya", "Maya", "Asha", "Rider Bol")

    private val greetingPrefixes = listOf(
        "hey", "ok", "okay", "hi", "hello", "oye", "arey", "sun", "suno",
        "ಹೇ", "ಹಲೋ", "हे", "सुनो", "ஹே", "హే", "ഹേ"
    )

    /** Common phonetic & Indian-script recognitions for built-in assistant names. */
    private val presetAliases: Map<String, List<String>> = mapOf(
        "diya" to listOf("diya", "dia", "deeya", "divya", "diyaa", "ದಿಯಾ", "दिया", "दीया", "தியா", "దియా", "ദിയ", "দিয়া", "દિયા"),
        "kavya" to listOf("kavya", "kavia", "kavy", "ಕಾವ್ಯ", "काव्या", "காவ்யா", "కావ్య", "കാവ്യ"),
        "maya" to listOf("maya", "maaya", "miya", "ಮಾಯಾ", "माया", "மாயா", "మాయ", "മായ"),
        "asha" to listOf("asha", "aasha", "ashaa", "ಆಶಾ", "आशा", "ஆஷா", "ఆశ", "ആശ"),
        "rider bol" to listOf("rider bol", "rider ball", "rider bowl", "rider", "bol", "ರೈಡರ್ ಬೋಲ್", "राइडर बोल", "ரைடர் போல்", "రైడర్ బోల్", "റൈഡർ ബോൾ")
    )

    private val universalFallbackAliases = listOf(
        "rider bol", "hey rider", "rider ball", "rider bowl",
        "ರೈಡರ್ ಬೋಲ್", "राइडर बोल", "ரைடர் போல்", "రైడర్ బోల్", "റൈഡർ ബോൾ"
    )

    fun buildAliasesFor(assistantName: String): List<String> {
        val cleaned = assistantName.trim().lowercase(Locale.ROOT).ifBlank { "diya" }
        val specific = presetAliases[cleaned] ?: listOf(cleaned)
        return (specific + universalFallbackAliases)
            .map { it.trim().lowercase(Locale.ROOT) }
            .filter { it.isNotBlank() }
            .distinct()
            .sortedByDescending { it.length }
    }

    /**
     * Checks whether [transcript] invokes the assistant by [assistantName] (or universal "Rider Bol").
     * If a command immediately follows the name, returns [WakeWordMatchResult.WakeWithCommand]
     * with the wake prefix stripped cleanly.
     */
    fun match(transcript: String, assistantName: String): WakeWordMatchResult {
        val raw = transcript.trim()
        if (raw.isBlank()) return WakeWordMatchResult.NoWakeMatch

        val normalized = raw
            .lowercase(Locale.ROOT)
            .replace(Regex("[,!?.:;।]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

        val aliases = buildAliasesFor(assistantName)

        // Check both "<prefix> <alias>" and bare "<alias>"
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
                        matchedName = assistantName.ifBlank { "Diya" },
                        strippedCommand = combinedCommand
                    )
                } else {
                    WakeWordMatchResult.WakeOnly(
                        matchedName = assistantName.ifBlank { "Diya" }
                    )
                }
            }
        }
        return WakeWordMatchResult.NoWakeMatch
    }
}
