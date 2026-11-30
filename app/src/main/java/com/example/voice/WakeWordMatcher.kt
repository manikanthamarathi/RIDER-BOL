package com.example.voice

import java.util.Locale
import kotlin.math.min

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
 * Multilingual, road-noise tolerant wake-word matcher with phonetic + Levenshtein fuzzy matching.
 * Defaults to "Rider Bol" and lets the rider optionally set any custom wake name they prefer.
 * Resilient to Indian accents, regional-script ASR output, and street/helmet noise
 * (e.g., "radar bol", "writer bol", "raider ball", "rider bolo", "ride a ball", "राइडर बॉल", "ರೈಡರ್ ಬಾಲ್").
 */
object WakeWordMatcher {

    const val DEFAULT_WAKE_NAME: String = "Rider Bol"

    private val greetingPrefixes = listOf(
        "hey", "ok", "okay", "hi", "hello", "oye", "oi", "yo", "arey", "arre", "sun", "suno",
        "bro", "bhai", "yaar", "boss",
        "ಹೇ", "ಹಲೋ", "हे", "सुनो", "ஹே", "హే", "ഹേ"
    )

    private val universalFallbackAliases = listOf(
        // Exact & common Indian English / Hinglish ASR transcriptions of "Rider Bol"
        "rider bol", "rider bolo", "rider ball", "rider bowl", "rider bold", "rider goal",
        "rider poll", "rider pole", "rider paul", "rider call", "rider bull", "rider bro",
        "rider boy", "rider bone", "rider boat", "rider bell", "rider bill", "rider wall",
        "rider role", "rider roll", "rider soul", "rider gold", "rider hold", "rider board",
        "rider mole", "rider bhol", "rider baal", "rider boal", "rider bo",
        "riders bol", "riders ball", "riders bowl", "rider's bol", "rider's ball",
        "ride a ball", "ride a bowl", "ride or ball", "right or ball",
        "raider bol", "raider ball", "raider bowl", "raider bolo",
        "radar bol", "radar ball", "radar bowl",
        "writer bol", "writer ball", "writer bowl",
        "righter bol", "ryder bol", "ryder ball", "lighter bol", "spider bol",
        "riderbol", "riderball", "raiderbol",
        // Natural short greetings directly addressing Rider
        "hey rider", "ok rider", "okay rider", "hello rider", "hi rider",
        "suno rider", "oye rider", "yo rider", "arey rider",
        // Native Indian scripts & common ASR phonetic spellings
        "ರೈಡರ್ ಬೋಲ್", "ರೈಡರ್ ಬಾಲ್", "ರೈಡರ್ ಬೌಲ್", "ರೈಡರ್ ಬೋಳ್", "ರೈಡರ್ ಬೋಲೋ",
        "राइडर बोल", "राइडर बॉल", "राइडर बोलो", "राइडर बाल", "रायडर बोल",
        "ரைடர் போல்", "ரைடர் பால்", "ரைடர் போலு",
        "రైడర్ బోల్", "రైడర్ బాల్", "రైడర్ బోలో",
        "റൈഡർ ബോൾ", "റൈഡർ ബാൽ",
        "রাইডার বোল", "রাইডার বল",
        "રાઇડર બોલ", "રાઇડર બૉલ",
        "ਰਾਈਡਰ ਬੋਲ", "ਰਾਈਡਰ ਬਾਲ",
        "ରାଇଡର ବୋଲ"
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
     * Pass 1: Fast exact & phonetic alias regex matching across English, Hinglish, and 12 Indian scripts.
     * Pass 2: Road-noise fuzzy token matching (Levenshtein distance) on both the custom assistant name
     *         and "rider bol" so muffled helmet/traffic speech still wakes reliably.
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

        // Pass 1: Fast exact & phonetic alias regex match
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

        // Pass 2: Road-noise fuzzy token matching on the target assistant name AND universal "rider bol"
        val tokens = normalized.split(" ").filter { it.isNotBlank() }
        val targetPhrases = listOf(resolvedName.lowercase(Locale.ROOT), "rider bol").distinct()
        for (targetPhrase in targetPhrases) {
            val targetTokens = targetPhrase.split(" ").filter { it.isNotBlank() }
            if (targetTokens.isEmpty() || tokens.size < targetTokens.size) continue
            for (start in 0..(tokens.size - targetTokens.size)) {
                val window = tokens.subList(start, start + targetTokens.size)
                val allTokensFuzzyMatch = window.indices.all { idx ->
                    isFuzzyTokenMatch(
                        spoken = window[idx],
                        target = targetTokens[idx],
                        allowRelaxedSecondToken = (targetTokens.size == 2 && idx == 1)
                    )
                }
                if (allTokensFuzzyMatch) {
                    val before = tokens.subList(0, start).filter { it !in greetingPrefixes }
                    val after = tokens.subList(start + targetTokens.size, tokens.size)
                    val combined = (if (after.isNotEmpty()) after else before).joinToString(" ").trim()
                    return if (combined.isNotBlank()) {
                        WakeWordMatchResult.WakeWithCommand(
                            matchedName = resolvedName,
                            strippedCommand = combined
                        )
                    } else {
                        WakeWordMatchResult.WakeOnly(matchedName = resolvedName)
                    }
                }
            }
        }

        return WakeWordMatchResult.NoWakeMatch
    }

    /**
     * Checks all N-best SpeechRecognizer candidates and returns the strongest wake-word match,
     * preferring WakeWithCommand when the rider spoke a command right after the wake phrase.
     */
    fun matchBestCandidate(
        candidates: List<String>,
        assistantName: String
    ): Pair<String, WakeWordMatchResult> {
        val cleaned = candidates.map { it.trim() }.filter { it.isNotBlank() }
        if (cleaned.isEmpty()) return "" to WakeWordMatchResult.NoWakeMatch
        var fallbackWakeOnly: Pair<String, WakeWordMatchResult>? = null
        for (candidate in cleaned) {
            when (val res = match(candidate, assistantName)) {
                is WakeWordMatchResult.WakeWithCommand -> return candidate to res
                is WakeWordMatchResult.WakeOnly -> if (fallbackWakeOnly == null) {
                    fallbackWakeOnly = candidate to res
                }
                WakeWordMatchResult.NoWakeMatch -> Unit
            }
        }
        return fallbackWakeOnly ?: (cleaned.first() to WakeWordMatchResult.NoWakeMatch)
    }

    /**
     * Picks the best ASR N-best candidate, preferring any candidate that cleanly matches the
     * wake phrase when traffic noise blurs #0.
     */
    fun pickBestCandidate(candidates: List<String>, assistantName: String): String {
        val cleaned = candidates.map { it.trim() }.filter { it.isNotBlank() }
        if (cleaned.isEmpty()) return ""
        cleaned.firstOrNull { match(it, assistantName) !is WakeWordMatchResult.NoWakeMatch }?.let { return it }
        return cleaned.first()
    }

    private fun isFuzzyTokenMatch(
        spoken: String,
        target: String,
        allowRelaxedSecondToken: Boolean = false
    ): Boolean {
        if (spoken == target) return true
        // Allow truncated 2-char "bo"/"po" right after matched "rider" (e.g. noisy ASR clipping)
        if (allowRelaxedSecondToken && target == "bol" && spoken in setOf("bo", "po", "vo", "go")) {
            return true
        }
        if (spoken.length < 3 || target.length < 3) return false
        val maxDist = when {
            target.length >= 6 -> 2
            target.length == 5 -> 2
            allowRelaxedSecondToken && target == "bol" -> 2
            else -> 1
        }
        // Require same first letter or phonetic equivalent (r/w/l for rider/writer/lighter, b/p/v/w/g/c for bol)
        val firstOk = spoken.first() == target.first() ||
            (target.startsWith("b") && spoken.first() in setOf('p', 'v', 'w', 'g', 'c')) ||
            (target.startsWith("r") && spoken.first() in setOf('w', 'l'))
        if (!firstOk) return false
        return levenshtein(spoken, target) <= maxDist
    }

    internal fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        val prev = IntArray(b.length + 1) { it }
        val curr = IntArray(b.length + 1)
        for (i in 1..a.length) {
            curr[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = min(min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
            }
            System.arraycopy(curr, 0, prev, 0, b.length + 1)
        }
        return prev[b.length]
    }
}
