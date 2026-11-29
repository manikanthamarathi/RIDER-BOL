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
    data object DailyAnalysis : RiderIntent
    data object CustomerVoiceTranslate : RiderIntent
    data object EarningsSummary : RiderIntent
    data object TriggerSos : RiderIntent
    data object ConfirmYes : RiderIntent
    data object ConfirmNo : RiderIntent
    data object UndoAction : RiderIntent
    data class OpenDeliveryApp(val appQuery: String) : RiderIntent
    data object TellAvailableDeliveries : RiderIntent
    data object SuggestAlternateRoute : RiderIntent
    data object FilterHighPriceLowDistance : RiderIntent
    data object MilestoneArrivedRestaurant : RiderIntent
    data object MilestoneLeavingRestaurant : RiderIntent
    data object MilestoneNearCustomer : RiderIntent
    data object CustomerWantsToSpeak : RiderIntent
    data object CloseShiftSummary : RiderIntent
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
 * JSON-driven multilingual intent router across all 12 Indian languages + Hinglish,
 * extended with hands-free voice app launch, available deliveries briefing,
 * alternate route suggestions, high-pay/low-distance filtering, 3-milestone customer prompts,
 * customer call handoff, and per-app shift closure.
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

        // When Rider Bol just asked for voice confirmation, prioritize yes/no!
        if (awaitingConfirmation) {
            val yesLen = longestMatchLength { it.confirmYes }
            val noLen = longestMatchLength { it.confirmNo }
            if (yesLen > 0 || noLen > 0) {
                return if (yesLen >= noLen) RiderIntent.ConfirmYes else RiderIntent.ConfirmNo
            }
        }

        // High-precision multi-word rider workflow intents first
        extractOpenAppQuery(lower)?.let { appQuery ->
            return RiderIntent.OpenDeliveryApp(appQuery)
        }

        val candidates = mutableListOf<Pair<Int, RiderIntent>>()

        fun addCandidate(length: Int, intent: RiderIntent) {
            if (length > 0) candidates.add(length to intent)
        }

        fun addKeywordCandidate(keywords: List<String>, intent: RiderIntent, bonus: Int = 0) {
            val len = keywords.filter { lower.contains(it) }.maxOfOrNull { it.length } ?: 0
            if (len > 0) candidates.add((len + bonus) to intent)
        }

        addKeywordCandidate(availableDeliveriesKeywords, RiderIntent.TellAvailableDeliveries, bonus = 4)
        addKeywordCandidate(alternateRouteKeywords, RiderIntent.SuggestAlternateRoute, bonus = 4)
        addKeywordCandidate(highPriceLowDistanceKeywords, RiderIntent.FilterHighPriceLowDistance, bonus = 5)
        addKeywordCandidate(arrivedRestaurantKeywords, RiderIntent.MilestoneArrivedRestaurant, bonus = 4)
        addKeywordCandidate(leavingRestaurantKeywords, RiderIntent.MilestoneLeavingRestaurant, bonus = 4)
        addKeywordCandidate(nearCustomerKeywords, RiderIntent.MilestoneNearCustomer, bonus = 4)
        addKeywordCandidate(customerWantsSpeakKeywords, RiderIntent.CustomerWantsToSpeak, bonus = 5)
        addKeywordCandidate(closeShiftKeywords, RiderIntent.CloseShiftSummary, bonus = 4)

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

        addKeywordCandidate(dailyAnalysisKeywords, RiderIntent.DailyAnalysis)
        addKeywordCandidate(customerTranslateKeywords, RiderIntent.CustomerVoiceTranslate)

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
        private val openAppPrefixes = listOf(
            "open the ", "open ", "launch the ", "launch ", "start the ", "start ",
            "switch to ", "go to ", "kholo ", "तेरे ", "ತೆರೆಯಿರಿ ", "திற "
        )

        private val knownDeliveryAppNames = listOf(
            "zomato", "swiggy", "blinkit", "zepto", "loadshare", "porter",
            "rapido", "uber", "ola", "dunzo", "shadowfax", "amazon", "flipkart",
            "bigbasket", "deliveroo", "choice", "instamart", "borzo", "magicpin"
        )

        internal fun extractOpenAppQuery(lowerText: String): String? {
            for (prefix in openAppPrefixes) {
                val idx = lowerText.indexOf(prefix)
                if (idx >= 0) {
                    val after = lowerText.substring(idx + prefix.length).trim()
                    if (after.isNotBlank() &&
                        (knownDeliveryAppNames.any { after.contains(it) } ||
                            after.contains("delivery") ||
                            after.contains("partner") ||
                            after.endsWith(" app"))
                    ) {
                        return after
                    }
                }
            }
            // Handle suffix style in Indian languages e.g., "zomato delivery app kholo" / "swiggy open karo"
            if (lowerText.contains("kholo") || lowerText.contains("open karo") || lowerText.contains("open maadi") || lowerText.contains("ತೆರೆಯಿರಿ")) {
                knownDeliveryAppNames.firstOrNull { lowerText.contains(it) }?.let { return it }
            }
            return null
        }

        private val availableDeliveriesKeywords = listOf(
            "tell me about the deliveries", "tell me about deliveries", "available orders",
            "available deliveries", "how many orders", "total orders available", "nearest order",
            "near order", "orders near me", "current orders", "show available deliveries",
            "kitne order", "nearest delivery", "ಯಾವ ಆರ್ಡರ್", "ಎಷ್ಟು ಆರ್ಡರ್"
        )

        private val alternateRouteKeywords = listOf(
            "is there any other route", "any other route", "other route", "alternate route",
            "alternative route", "another route", "shortcut route", "less traffic route",
            "avoid traffic", "bypass traffic", "dusra rasta", "doosra rasta", "ಬೇರೆ ದಾರಿ", "ಬೇರೆ ರೂಟ್"
        )

        private val highPriceLowDistanceKeywords = listOf(
            "high price order with low distance", "high price low distance", "high pay low distance",
            "high price short distance", "high pay short distance", "best short order",
            "more money less distance", "zyada paisa kam distance", "jyada paisa kam km",
            "ಕಡಿಮೆ ದೂರ ಹೆಚ್ಚು ಹಣ", "ಹೆಚ್ಚು ಹಣ ಕಡಿಮೆ ದೂರ"
        )

        private val arrivedRestaurantKeywords = listOf(
            "reached the hotel", "reached hotel", "reached restaurant", "at the hotel",
            "at restaurant", "arrived at restaurant", "arrived at hotel", "taking parcel",
            "hotel pahunch gaya", "restaurant pahunch gaya", "ಹೋಟೆಲ್ ತಲುಪಿದೆ"
        )

        private val leavingRestaurantKeywords = listOf(
            "leaving from hotel", "leaving hotel", "leaving restaurant", "left the hotel",
            "left restaurant", "departing hotel", "hotel se nikal", "ಹೋಟೆಲ್ ನಿಂದ ಹೊರಟೆ"
        )

        private val nearCustomerKeywords = listOf(
            "near customer", "near your location", "reached customer location",
            "near drop location", "arriving at customer", "almost at customer",
            "customer ke paas", "ಕಸ್ಟಮರ್ ಹತ್ತಿರ"
        )

        private val customerWantsSpeakKeywords = listOf(
            "customer wants to speak", "customer wants to talk", "transfer call",
            "transfer the call", "connect customer call", "customer baat karna",
            "ಕಸ್ಟಮರ್ ಮಾತನಾಡಬೇಕು"
        )

        private val closeShiftKeywords = listOf(
            "close shift", "close my shift", "end shift", "end my shift", "finish shift",
            "finish my shift", "close today", "close my day", "app wise profit",
            "app breakdown", "each app calculation", "calculate per app", "per app calculation",
            "shift finish", "shift band karo", "ಶಿಫ್ಟ್ ಮುಗಿಸಿ", "ದಿನದ ಲೆಕ್ಕ"
        )

        private val dailyAnalysisKeywords = listOf(
            "what's today", "whats today", "what is today", "today's things", "todays things",
            "today things", "today status", "today's status", "today analysis", "analyze today",
            "analyse today", "daily analysis", "today update", "today report", "how is today",
            "aaj kya hai", "aaj ka plan", "aaj ka status", "aaj ki report", "आज क्या है", "आज का प्लान",
            "ivattu enu", "ivattina", "ಇವತ್ತು ಏನು", "ಇವತ್ತಿನ",
            "inru enna", "இன்று என்ன",
            "eroju emi", "ఈరోజు ఏమి",
            "innu enthu", "ഇന്ന് എന്ത്"
        )

        private val customerTranslateKeywords = listOf(
            "translate customer", "customer speaking", "listen customer", "listen to customer",
            "customer language", "customer translate", "customer voice", "customer bolo",
            "customer ko suno", "ಕಸ್ಟಮರ್ ಮಾತು", "ग्राहक की बात", "கஸ்டமர் பேச்சு"
        )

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
