package com.example.voice

import android.util.Log
import com.example.connector.LiveDeliveryScreenContext
import com.example.core.RiderLanguage
import com.example.data.OrderRecordEntity
import com.example.data.OrderWithFullDetails
import com.example.data.RiderProfileEntity
import com.example.data.RiderRepository
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Tool
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlin.math.roundToInt

private const val TAG = "GeminiFallbackClient"

data class GeminiFallbackReply(
    val spokenText: String,
    val isOfflineFallback: Boolean,
    val errorMessage: String? = null
)

/**
 * Human-like conversational voice copilot powered by Firebase AI Logic
 * (`gemini-3.8-flash` primary with `gemini-3.5-flash-lite` fast fallback + optional Google Search grounding).
 *
 * - Runs with ZERO client-side API keys (authenticated automatically via Firebase App Check).
 * - Sees the rider's LIVE Blinkit/delivery app screen (`LiveDeliveryScreenContext`),
 *   full offline Room order details (`OrderWithFullDetails`), and recent conversation turns.
 * - Speaks naturally like a calm, friendly human co-rider over Bluetooth in the rider's language,
 *   and always provides an accurate screen- and order-aware offline answer in zero-signal zones.
 */
class GeminiFallbackClient {

    private val primaryModel by lazy {
        Firebase.ai.generativeModel(modelName = "gemini-3.8-flash")
    }

    private val groundedSearchModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            tools = listOf(Tool.googleSearch())
        )
    }

    private val flashLiteModel by lazy {
        Firebase.ai.generativeModel(modelName = "gemini-3.5-flash-lite")
    }

    suspend fun replyToUnknownUtterance(
        utterance: String,
        language: RiderLanguage,
        profile: RiderProfileEntity,
        activeOrder: OrderRecordEntity?,
        liveScreen: LiveDeliveryScreenContext? = null,
        orderDetails: OrderWithFullDetails? = null,
        recentTurns: List<CopilotChatTurn> = emptyList(),
        useGoogleSearchGrounding: Boolean = false
    ): GeminiFallbackReply {
        val safeUtterance = RiderRepository.sanitizePersonalInfo(utterance.trim())
        val offlineReply = buildLocalizedOfflineReply(
            language = language,
            activeOrder = activeOrder ?: orderDetails?.order,
            profile = profile,
            liveScreen = liveScreen,
            orderDetails = orderDetails,
            utterance = safeUtterance
        )
        if (safeUtterance.isBlank()) {
            return GeminiFallbackReply(
                spokenText = offlineReply,
                isOfflineFallback = true
            )
        }

        val order = activeOrder ?: orderDetails?.order
        val details = orderDetails?.details
        val customer = orderDetails?.customerInfo
        val historyCount = orderDetails?.statusHistory?.size ?: 0

        val orderBlock = if (order != null) {
            buildString {
                append("Active offline order record: ")
                append("Platform=${order.platformName}, ")
                append("Store=${details?.storeName?.ifBlank { order.restaurantName } ?: order.restaurantName}, ")
                append("Pickup=${details?.storePickupAddress?.ifBlank { order.pickupArea } ?: order.pickupArea}, ")
                append("DropArea=${customer?.dropLocality?.ifBlank { order.dropArea } ?: order.dropArea}, ")
                append("Distance=${String.format("%.1f", order.distanceKm)} km, ")
                append("ETA=${order.estimatedMinutes} min, ")
                append("Gross=Rs ${order.grossPayInr.roundToInt()}, ")
                append("Fuel=Rs ${order.fuelCostInr.roundToInt()}, ")
                append("Net=Rs ${order.netPayInr.roundToInt()}, ")
                append("Status=${order.status}")
                if (details != null && details.itemCount > 0) {
                    append(", Items=${details.itemCount}")
                }
                if (details?.isCashOnDelivery == true && details.codAmountInr > 0.0) {
                    append(", COD=Rs ${details.codAmountInr.roundToInt()}")
                }
                if (customer != null && customer.dropInstructions.isNotBlank()) {
                    append(", DeliveryNote=${RiderRepository.sanitizePersonalInfo(customer.dropInstructions)}")
                }
                if (historyCount > 0) {
                    append(", StatusUpdatesLogged=$historyCount")
                }
                append(".")
            }
        } else {
            "No active order saved right now."
        }

        val liveScreenBlock = if (liveScreen != null) {
            buildString {
                append("Live delivery app currently visible on rider's phone: ")
                append("App=${liveScreen.appLabel}, ")
                append("DetectedScreen=${liveScreen.subScreen.humanTitle}, ")
                append(
                    "DutyState=${
                        when (liveScreen.isOnlineStatus) {
                            true -> "Online"
                            false -> "Offline"
                            null -> "Unknown"
                        }
                    }. "
                )
                append("ScreenSummary=${liveScreen.humanScreenSummary} ")
                if (!liveScreen.goOnlineButtonLabel.isNullOrBlank()) {
                    append("GoOnlineControl='${liveScreen.goOnlineButtonLabel}' (slide=${liveScreen.isOnlineToggleSlide}). ")
                }
                if (!liveScreen.goOfflineButtonLabel.isNullOrBlank()) {
                    append("GoOfflineControl='${liveScreen.goOfflineButtonLabel}'. ")
                }
                if (liveScreen.nearbyStores.isNotEmpty()) {
                    val storesText = liveScreen.nearbyStores.take(4).joinToString("; ") { it.toSpokenPhrase() }
                    append("NearbyStoresVisibleOnScreen=[$storesText]. ")
                }
                val topTexts = liveScreen.visibleTexts.take(10).joinToString(" | ")
                if (topTexts.isNotBlank()) {
                    append("VisibleScreenTexts=[$topTexts]. ")
                }
                val topButtons = liveScreen.clickableLabels.take(8).joinToString(", ")
                if (topButtons.isNotBlank()) {
                    append("VisibleButtons=[$topButtons].")
                }
            }
        } else {
            "No live delivery app screen scanned yet (rider may be inside Rider Bol or hasn't opened Blinkit/delivery app yet)."
        }

        val conversationHistoryBlock = if (recentTurns.isNotEmpty()) {
            recentTurns.takeLast(5).joinToString("\n") { turn ->
                val speaker = if (turn.isUser) "Rider" else "You"
                "$speaker: ${RiderRepository.sanitizePersonalInfo(turn.text)}"
            }
        } else {
            "(New conversation)"
        }

        val assistantName = profile.assistantName.ifBlank { WakeWordMatcher.DEFAULT_WAKE_NAME }
        val prompt = """
            You are $assistantName, a warm, sharp, human-sounding riding partner talking hands-free to an Indian delivery rider over helmet Bluetooth.
            Respond strictly in ${language.englishName} (${language.nativeName}).
            How to speak:
            - Sound like a real, helpful human co-rider — natural everyday tone, contractions, warm and reassuring, never robotic or stiff.
            - Answer the rider's exact question directly in 1 to 3 short spoken sentences (under 55 words).
            - Output PLAIN SPOKEN TEXT ONLY: no markdown, no asterisks, no bullet points, no numbering, no emojis.
            - If the rider asks which screen they are on, what store is near, or about their order, use the exact Live Screen and Offline Order data below.
            - If they ask to go online or accept/decline an order, confirm clearly what you see on screen or tell them you can do it.

            Rider profile: City=${profile.cityName}, Fuel=${profile.currentFuelPercent}%, MinNetPayRule=Rs ${profile.autoAcceptMinNetPayInr.roundToInt()}.
            $orderBlock
            $liveScreenBlock

            Recent conversation:
            $conversationHistoryBlock

            Rider just said: "$safeUtterance"
        """.trimIndent()

        // Try primary Gemini 3.8 Flash (with Google Search grounding if asked about nearby stores/local area),
        // then automatically fall back to Gemini 3.5 Flash-Lite, and finally to our screen-aware offline reply.
        val chosenPrimary = if (useGoogleSearchGrounding) groundedSearchModel else primaryModel
        return try {
            val response = withTimeout(22_000L) {
                chosenPrimary.generateContent(prompt)
            }
            val text = response.text?.trim().orEmpty()
            if (text.isNotBlank()) {
                GeminiFallbackReply(
                    spokenText = cleanForTts(text),
                    isOfflineFallback = false
                )
            } else {
                tryFlashLiteFallback(prompt, offlineReply)
            }
        } catch (e: CancellationException) {
            if (e is TimeoutCancellationException) {
                Log.w(TAG, "Primary Gemini 3.8 Flash timed out, trying 3.5 Flash-Lite")
                tryFlashLiteFallback(prompt, offlineReply)
            } else {
                throw e
            }
        } catch (e: Exception) {
            Log.w(TAG, "Primary Gemini 3.8 Flash failed (${e.localizedMessage}), trying 3.5 Flash-Lite")
            tryFlashLiteFallback(prompt, offlineReply)
        }
    }

    private suspend fun tryFlashLiteFallback(
        prompt: String,
        offlineReply: String
    ): GeminiFallbackReply {
        return try {
            val response = withTimeout(15_000L) {
                flashLiteModel.generateContent(prompt)
            }
            val text = response.text?.trim().orEmpty()
            if (text.isNotBlank()) {
                GeminiFallbackReply(
                    spokenText = cleanForTts(text),
                    isOfflineFallback = false
                )
            } else {
                GeminiFallbackReply(
                    spokenText = offlineReply,
                    isOfflineFallback = true,
                    errorMessage = "Voice AI returned an empty reply — using offline screen reply."
                )
            }
        } catch (e: CancellationException) {
            if (e is TimeoutCancellationException) {
                GeminiFallbackReply(
                    spokenText = offlineReply,
                    isOfflineFallback = true,
                    errorMessage = "Voice AI timed out — using offline reply."
                )
            } else {
                throw e
            }
        } catch (e: Exception) {
            Log.e(TAG, "Gemini Flash-Lite fallback failed", e)
            GeminiFallbackReply(
                spokenText = offlineReply,
                isOfflineFallback = true,
                errorMessage = "Voice AI offline (${e.localizedMessage ?: "no signal"})."
            )
        }
    }

    companion object {
        internal fun cleanForTts(raw: String): String {
            return raw
                .replace(Regex("[*_`#•]+"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
        }

        internal fun buildLocalizedOfflineReply(
            language: RiderLanguage,
            activeOrder: OrderRecordEntity?,
            profile: RiderProfileEntity,
            liveScreen: LiveDeliveryScreenContext? = null,
            orderDetails: OrderWithFullDetails? = null,
            utterance: String = ""
        ): String {
            val lower = utterance.lowercase()

            // Screen-aware offline answer when rider asks which screen or which store is near
            if (liveScreen != null) {
                if (lower.contains("store") || lower.contains("near") || lower.contains("hub") || lower.contains("dark")) {
                    val stores = liveScreen.nearbyStores
                    if (stores.isNotEmpty()) {
                        val top = stores.take(2).joinToString(" and ") { it.toSpokenPhrase() }
                        return when (language) {
                            RiderLanguage.HINDI ->
                                "${liveScreen.appLabel} पर सबसे पास के स्टोर हैं $top।"
                            RiderLanguage.KANNADA ->
                                "${liveScreen.appLabel} ನಲ್ಲಿ ಹತ್ತಿರದ ಸ್ಟೋರ್‌ಗಳು $top."
                            else ->
                                "On ${liveScreen.appLabel}, the closest stores I see are $top."
                        }
                    }
                }
                if (lower.contains("screen") || lower.contains("page") || lower.contains("online") || lower.contains("offline")) {
                    return liveScreen.humanScreenSummary
                }
            }

            if (activeOrder != null) {
                val store = orderDetails?.details?.storeName?.ifBlank { activeOrder.restaurantName }
                    ?: activeOrder.restaurantName
                val drop = orderDetails?.customerInfo?.dropLocality?.ifBlank { activeOrder.dropArea }
                    ?: activeOrder.dropArea
                val net = activeOrder.netPayInr.roundToInt()
                val dist = String.format("%.1f", activeOrder.distanceKm)
                val codHint = orderDetails?.details?.takeIf { it.isCashOnDelivery && it.codAmountInr > 0.0 }
                    ?.let { " Cash on delivery ₹${it.codAmountInr.roundToInt()}." }
                    ?: ""
                return when (language) {
                    RiderLanguage.KANNADA ->
                        "${activeOrder.platformName} ಆರ್ಡರ್ $store ನಿಂದ $drop ಗೆ, $dist ಕಿಲೋಮೀಟರ್, ನೆಟ್ ಲಾಭ $net ರೂಪಾಯಿ. ಹೌದು ಅಥವಾ ಬೇಡ ಎಂದು ಹೇಳಿ."
                    RiderLanguage.HINDI ->
                        "${activeOrder.platformName} ऑर्डर $store से $drop तक $dist किलोमीटर है, नेट कमाई $net रुपये। हां या नहीं बोलें।"
                    RiderLanguage.TAMIL ->
                        "${activeOrder.platformName} ஆர்டர் $store இருந்து $drop வரை $dist கிமீ, நிகர லாபம் $net ரூபாய். சரி அல்லது வேண்டாம் சொல்லுங்கள்."
                    RiderLanguage.TELUGU ->
                        "${activeOrder.platformName} ఆర్డర్ $store నుండి $drop వరకు $dist కిమీ, నికర లాభం $net రూపాయలు. అవును లేదా కాదు చెప్పండి."
                    else ->
                        "You have a ${activeOrder.platformName} order from $store to $drop, $dist km with ₹$net net pay.$codHint Say Accept, Decline, or Navigate."
                }
            }

            if (liveScreen != null) {
                return liveScreen.humanScreenSummary
            }

            val wake = profile.assistantName.ifBlank { WakeWordMatcher.DEFAULT_WAKE_NAME }
            return when (language) {
                RiderLanguage.KANNADA ->
                    "ನಾನು $wake, ಸಿದ್ಧನಾಗಿದ್ದೇನೆ. ಯಾವ ಸ್ಕ್ರೀನ್, ಹತ್ತಿರದ ಸ್ಟೋರ್, ಆನ್‌ಲೈನ್ ಆಗು, ಅಥವಾ ಇಂದಿನ ಪ್ಲಾನ್ ಎಂದು ಕೇಳಿ."
                RiderLanguage.HINDI ->
                    "मैं $wake तैयार हूं। कौनसी स्क्रीन है, पास वाला स्टोर, ऑनलाइन करो, या आज की कमाई पूछें।"
                RiderLanguage.TAMIL ->
                    "நான் $wake தயாராக உள்ளேன். இன்றைய வருமானம், ஆன்லைன் போ, அல்லது நேவிகேட் என்று கேளுங்கள்."
                RiderLanguage.TELUGU ->
                    "నేను $wake సిద్ధంగా ఉన్నాను. ఈరోజు సంపాదన, ఆన్‌లైన్ లోకి వెళ్ళు, లేదా నావిగేట్ అని అడగండి."
                else ->
                    "Hey, $wake is ready. You can ask which screen is open, which store is near, say Go Online, or check your orders."
            }
        }
    }
}
