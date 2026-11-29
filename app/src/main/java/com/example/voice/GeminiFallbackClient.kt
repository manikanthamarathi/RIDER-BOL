package com.example.voice

import android.util.Log
import com.example.core.RiderLanguage
import com.example.data.OrderRecordEntity
import com.example.data.RiderProfileEntity
import com.example.data.RiderRepository
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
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
 * Ultra-fast multilingual voice fallback client powered by Firebase AI Logic (`gemini-3.5-flash-lite`).
 *
 * - Runs with ZERO client-side API keys (authenticated automatically via Firebase App Check).
 * - Invoked when the offline intent router cannot match a natural spoken rider query or
 *   when the rider wants quick conversational help in their regional language.
 * - Always returns a plain-speech reply (no markdown/bullets/emojis) optimized for immediate TTS,
 *   plus a helpful deterministic offline reply if the phone is in a zero-signal zone.
 */
class GeminiFallbackClient {

    private val flashLiteModel by lazy {
        Firebase.ai.generativeModel(modelName = "gemini-3.5-flash-lite")
    }

    suspend fun replyToUnknownUtterance(
        utterance: String,
        language: RiderLanguage,
        profile: RiderProfileEntity,
        activeOrder: OrderRecordEntity?
    ): GeminiFallbackReply {
        val safeUtterance = RiderRepository.sanitizePersonalInfo(utterance.trim())
        val offlineReply = buildLocalizedOfflineReply(language, activeOrder, profile)
        if (safeUtterance.isBlank()) {
            return GeminiFallbackReply(
                spokenText = offlineReply,
                isOfflineFallback = true
            )
        }

        val orderSummary = if (activeOrder != null) {
            "Active order: ${activeOrder.platformName}, ${activeOrder.restaurantName}, " +
                "${activeOrder.distanceKm} km, gross Rs ${activeOrder.grossPayInr.roundToInt()}, " +
                "fuel Rs ${activeOrder.fuelCostInr.roundToInt()}, net Rs ${activeOrder.netPayInr.roundToInt()}, " +
                "status ${activeOrder.status}."
        } else {
            "No active order right now."
        }

        val prompt = """
            You are Rider Bol, a friendly, ultra-fast hands-free voice assistant for Indian delivery riders.
            Reply strictly in ${language.englishName} (${language.nativeName}).
            Use simple everyday spoken words a rider understands while driving — max 2 short sentences (under 36 words).
            Output PLAIN SPEECH ONLY: no markdown, no asterisks, no bullet points, no emojis.
            Rider city: ${profile.cityName}. Fuel left: ${profile.currentFuelPercent}%. Min net pay rule: Rs ${profile.autoAcceptMinNetPayInr.roundToInt()}.
            $orderSummary
            Rider said: "$safeUtterance"
        """.trimIndent()

        return try {
            val response = withTimeout(35_000L) {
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
                    errorMessage = "Gemini Flash-Lite returned an empty reply."
                )
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Gemini Flash-Lite timed out", e)
            GeminiFallbackReply(
                spokenText = offlineReply,
                isOfflineFallback = true,
                errorMessage = "Voice AI timed out — using offline reply."
            )
        } catch (e: CancellationException) {
            throw e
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
            profile: RiderProfileEntity
        ): String {
            if (activeOrder != null) {
                val net = activeOrder.netPayInr.roundToInt()
                val dist = String.format("%.1f", activeOrder.distanceKm)
                return when (language) {
                    RiderLanguage.KANNADA ->
                        "${activeOrder.platformName} ಆರ್ಡರ್ ${dist} ಕಿಲೋಮೀಟರ್, ನೆಟ್ ಲಾಭ ${net} ರೂಪಾಯಿ. ಹೌದು ಅಥವಾ ಬೇಡ ಎಂದು ಹೇಳಿ."
                    RiderLanguage.HINDI ->
                        "${activeOrder.platformName} ऑर्डर ${dist} किलोमीटर है, नेट कमाई ${net} रुपये। हां या नहीं बोलें।"
                    RiderLanguage.TAMIL ->
                        "${activeOrder.platformName} ஆர்டர் ${dist} கிமீ, நிகர லாபம் ${net} ரூபாய். சரி அல்லது வேண்டாம் சொல்லுங்கள்."
                    RiderLanguage.TELUGU ->
                        "${activeOrder.platformName} ఆర్డర్ ${dist} కిమీ, నికర లాభం ${net} రూపాయలు. అవును లేదా కాదు చెప్పండి."
                    else ->
                        "${activeOrder.platformName} order is $dist km with ₹$net net pay. Say Accept, Decline, or Navigate."
                }
            }
            val wake = profile.assistantName.ifBlank { WakeWordMatcher.DEFAULT_WAKE_NAME }
            return when (language) {
                RiderLanguage.KANNADA ->
                    "ನಾನು $wake, ಸಿದ್ಧನಾಗಿದ್ದೇನೆ. ಇಂದಿನ ಪ್ಲಾನ್, ಸಂಪಾದನೆ, ಅಥವಾ ನ್ಯಾವಿಗೇಟ್ ಎಂದು ಕೇಳಿ."
                RiderLanguage.HINDI ->
                    "मैं $wake तैयार हूं। आज की कमाई, प्लान, या नेविगेट बोलें।"
                RiderLanguage.TAMIL ->
                    "நான் $wake தயாராக உள்ளேன். இன்றைய வருமானம் அல்லது நேவிகேட் என்று கேளுங்கள்."
                RiderLanguage.TELUGU ->
                    "నేను $wake సిద్ధంగా ఉన్నాను. ఈరోజు సంపాదన లేదా నావిగేట్ అని అడగండి."
                else ->
                    "$wake is ready. Say today's plan, earnings, read order, or navigate."
            }
        }
    }
}
