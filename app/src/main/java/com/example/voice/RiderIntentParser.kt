package com.example.voice

import android.content.Context
import android.util.Log
import com.example.core.RiderLanguage
import org.json.JSONObject

private const val TAG = "RiderIntentParser"

sealed interface RiderIntent {
    data object AcceptOrder : RiderIntent
    data object DeclineOrder : RiderIntent
    data object MarkPickedUp : RiderIntent
    data object MarkDelivered : RiderIntent
    data object ReadOrderBrief : RiderIntent
    data object StartNavigation : RiderIntent
    data object OpenAiSupportMic : RiderIntent
    data object LeavingHomeBriefing : RiderIntent
    data object CallCustomer : RiderIntent
    data class QuickReply(val phraseId: String, val spokenText: String) : RiderIntent
    data class TranslateChatForCustomer(val riderMessage: String) : RiderIntent
    data object CheckCompetition : RiderIntent
    data object PreRidePlan : RiderIntent
    data object EarningsSummary : RiderIntent
    data object TriggerSos : RiderIntent
    data object ConfirmYes : RiderIntent
    data object ConfirmNo : RiderIntent
    data object UndoAction : RiderIntent
    data class AskAiQuestion(val question: String) : RiderIntent
}

data class IntentPhraseBank(
    val languageCode: String,
    val accept: List<String>,
    val decline: List<String>,
    val pickedUp: List<String>,
    val delivered: List<String>,
    val readBrief: List<String>,
    val competition: List<String>,
    val preRidePlan: List<String>,
    val earnings: List<String>,
    val callCustomer: List<String>,
    val chatCustomer: List<String>,
    val sos: List<String>,
    val confirmYes: List<String>,
    val confirmNo: List<String>,
    val undo: List<String>,
    val navigate: List<String> = emptyList(),
    val aiSupport: List<String> = emptyList(),
    val leavingHome: List<String> = emptyList(),
    val quickReplies: Map<String, List<String>>
) {
    companion object {
        fun fromJson(jsonText: String): IntentPhraseBank {
            val obj = JSONObject(jsonText)
            fun listOfKey(key: String): List<String> {
                val arr = obj.optJSONArray(key) ?: return emptyList()
                return (0 until arr.length()).mapNotNull { idx ->
                    arr.optString(idx)?.trim()?.takeIf { it.isNotEmpty() }
                }
            }
            val qrObj = obj.optJSONObject("quick_replies")
            val qrMap = mutableMapOf<String, List<String>>()
            if (qrObj != null) {
                val keys = qrObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val arr = qrObj.optJSONArray(k)
                    if (arr != null) {
                        qrMap[k] = (0 until arr.length()).mapNotNull { i ->
                            arr.optString(i)?.trim()?.takeIf { it.isNotEmpty() }
                        }
                    }
                }
            }
            return IntentPhraseBank(
                languageCode = obj.optString("language", "en"),
                accept = listOfKey("accept"),
                decline = listOfKey("decline"),
                pickedUp = listOfKey("picked_up"),
                delivered = listOfKey("delivered"),
                readBrief = listOfKey("read_brief"),
                competition = listOfKey("competition"),
                preRidePlan = listOfKey("pre_ride_plan"),
                earnings = listOfKey("earnings"),
                callCustomer = listOfKey("call_customer"),
                chatCustomer = listOfKey("chat_customer"),
                sos = listOfKey("sos"),
                confirmYes = listOfKey("confirm_yes"),
                confirmNo = listOfKey("confirm_no"),
                undo = listOfKey("undo"),
                navigate = listOfKey("navigate"),
                aiSupport = listOfKey("ai_support"),
                leavingHome = listOfKey("leaving_home"),
                quickReplies = qrMap
            )
        }
    }
}

/**
 * JSON-driven multilingual intent router across all 12 Indian languages + Hinglish.
 * Phrase files live in `app/src/main/assets/intents/<lang>.json` so native speakers
 * can review and edit commands without modifying Kotlin code.
 */
class RiderIntentRouter(
    private val banksByCode: Map<String, IntentPhraseBank>
) {

    fun getPhraseBank(language: RiderLanguage): IntentPhraseBank? =
        banksByCode[language.code] ?: banksByCode["en"]

    fun parse(
        rawInput: String,
        language: RiderLanguage,
        awaitingConfirmation: Boolean = false
    ): RiderIntent {
        val text = rawInput.trim()
        val lower = text.lowercase()

        // Active banks: rider's selected language + English + Hinglish fallback
        val activeBanks = listOfNotNull(
            banksByCode[language.code],
            banksByCode["en"],
            banksByCode["hinglish"]
        ).distinctBy { it.languageCode }

        fun longestMatchLength(selector: (IntentPhraseBank) -> List<String>): Int =
            activeBanks
                .flatMap { selector(it) }
                .filter { phrase -> phrase.isNotBlank() && lower.contains(phrase.lowercase()) }
                .maxOfOrNull { it.length } ?: 0

        // SOS always takes top priority regardless of state.
        if (longestMatchLength { it.sos } > 0) return RiderIntent.TriggerSos

        // When Rider Bol just asked "Accept this order? Say yes or no", prioritize confirmation!
        if (awaitingConfirmation) {
            val yesLen = longestMatchLength { it.confirmYes }
            val noLen = longestMatchLength { it.confirmNo }
            if (yesLen > 0 || noLen > 0) {
                return if (yesLen >= noLen) RiderIntent.ConfirmYes else RiderIntent.ConfirmNo
            }
        }

        // Gather all candidate matches and pick the longest (most specific) phrase match.
        // This avoids substring collisions across agglutinative Indian languages
        // (e.g., Tamil "எடுத்துவிட்டேன்" [picked up] vs "எடு" [accept]).
        val candidates = mutableListOf<Pair<Int, RiderIntent>>()

        fun addCandidate(length: Int, intent: RiderIntent) {
            if (length > 0) candidates.add(length to intent)
        }

        addCandidate(longestMatchLength { it.undo }, RiderIntent.UndoAction)

        for (bank in activeBanks) {
            for ((phraseId, keywords) in bank.quickReplies) {
                val bestQrLen = keywords
                    .filter { kw -> kw.isNotBlank() && lower.contains(kw.lowercase()) }
                    .maxOfOrNull { it.length } ?: 0
                addCandidate(bestQrLen, RiderIntent.QuickReply(phraseId, text))
            }
        }

        addCandidate(longestMatchLength { it.accept }, RiderIntent.AcceptOrder)
        addCandidate(longestMatchLength { it.decline }, RiderIntent.DeclineOrder)
        addCandidate(longestMatchLength { it.pickedUp }, RiderIntent.MarkPickedUp)
        addCandidate(longestMatchLength { it.delivered }, RiderIntent.MarkDelivered)
        addCandidate(longestMatchLength { it.navigate }, RiderIntent.StartNavigation)
        if (!lower.contains("?")) {
            addCandidate(longestMatchLength { it.callCustomer }, RiderIntent.CallCustomer)
        }
        addCandidate(longestMatchLength { it.competition }, RiderIntent.CheckCompetition)
        addCandidate(longestMatchLength { it.earnings }, RiderIntent.EarningsSummary)
        addCandidate(longestMatchLength { it.preRidePlan }, RiderIntent.PreRidePlan)
        addCandidate(longestMatchLength { it.leavingHome }, RiderIntent.LeavingHomeBriefing)
        addCandidate(longestMatchLength { it.readBrief }, RiderIntent.ReadOrderBrief)

        val matchedAiSupportPrefix = activeBanks
            .flatMap { it.aiSupport }
            .filter { kw -> kw.isNotBlank() && lower.contains(kw.lowercase()) }
            .maxByOrNull { it.length }
        if (matchedAiSupportPrefix != null) {
            val remainder = text
                .replace(matchedAiSupportPrefix, "", ignoreCase = true)
                .trim(' ', ',', ':', '-', '—')
            if (remainder.length >= 3) {
                addCandidate(
                    matchedAiSupportPrefix.length + remainder.length,
                    RiderIntent.AskAiQuestion(remainder)
                )
            } else {
                addCandidate(matchedAiSupportPrefix.length, RiderIntent.OpenAiSupportMic)
            }
        }

        val matchedChatPrefix = activeBanks
            .flatMap { it.chatCustomer }
            .filter { kw -> kw.isNotBlank() && lower.contains(kw.lowercase()) }
            .maxByOrNull { it.length }
        if (matchedChatPrefix != null) {
            val cleaned = text.replace(matchedChatPrefix, "", ignoreCase = true).trim().ifBlank { text }
            addCandidate(matchedChatPrefix.length, RiderIntent.TranslateChatForCustomer(cleaned))
        }

        candidates.maxByOrNull { it.first }?.let { return it.second }

        if (longestMatchLength { it.confirmYes } > 0) return RiderIntent.ConfirmYes
        if (longestMatchLength { it.confirmNo } > 0) return RiderIntent.ConfirmNo

        return RiderIntent.AskAiQuestion(text)
    }

    companion object {
        val supportedAssetFiles: List<String> =
            RiderLanguage.entries.map { it.code } + "hinglish"

        fun fromAssets(context: Context): RiderIntentRouter {
            val map = mutableMapOf<String, IntentPhraseBank>()
            for (code in supportedAssetFiles) {
                try {
                    val json = context.assets.open("intents/$code.json")
                        .bufferedReader()
                        .use { it.readText() }
                    map[code] = IntentPhraseBank.fromJson(json)
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to load intents/$code.json", e)
                }
            }
            return RiderIntentRouter(map)
        }
    }
}
