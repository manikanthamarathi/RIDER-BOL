package com.example.voice

import android.util.Log
import com.example.core.CompetitionAssessment
import com.example.core.FuelType
import com.example.core.RiderLanguage
import com.example.core.VehicleEconomics
import com.example.core.VehicleHealthSnapshot
import com.example.core.VehicleMode
import com.example.data.DailyEarningsSummary
import com.example.data.OrderRecordEntity
import com.example.data.RiderProfileEntity
import com.example.data.RiderRepository
import com.example.telemetry.BatteryTelemetry
import com.example.telemetry.WeatherSnapshot
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import kotlin.math.roundToInt

private const val TAG = "RiderAiService"

enum class RiderAiModelMode(
    val modelName: String,
    val label: String,
    val badge: String
) {
    STANDARD_GROUNDED("gemini-3.8-flash", "Smart + Search", "3.8 Flash"),
    FAST_LITE("gemini-3.5-flash-lite", "Fast Lite", "3.5 Lite")
}

data class CopilotChatTurn(
    val isUser: Boolean,
    val text: String,
    val timestampMs: Long = System.currentTimeMillis()
)

data class AiShiftCoachInsight(
    val headline: String,
    val bestNextAction: String,
    val recommendedMinNetPayInr: Int,
    val estimatedHourlyInr: Int,
    val spokenCoaching: String,
    val isOfflineFallback: Boolean = false
)

sealed interface ShiftCoachUiState {
    data object Idle : ShiftCoachUiState
    data object Loading : ShiftCoachUiState
    data class Success(val insight: AiShiftCoachInsight) : ShiftCoachUiState
    data class Error(val message: String, val fallback: AiShiftCoachInsight) : ShiftCoachUiState
}

data class AiDeliveryScreenAnalysis(
    val isRealOrderOffer: Boolean,
    val screenType: String,
    val storeName: String,
    val storePickupAddress: String,
    val customerDropArea: String,
    val orderPayoutInr: Double,
    val totalDistanceKm: Double,
    val estimatedMinutes: Int,
    val acceptButtonText: String,
    val isSlideToAccept: Boolean,
    val declineButtonText: String,
    val confidence: Double
)

sealed interface AiResponseState {
    data object Idle : AiResponseState
    data object Loading : AiResponseState
    data class Streaming(val text: String) : AiResponseState
    data class Success(val text: String, val isOfflineFallback: Boolean = false) : AiResponseState
    data class Error(val message: String, val offlineFallbackText: String? = null) : AiResponseState
}

/**
 * Gemini AI service powered by Firebase AI Logic (`Firebase.ai` with `gemini-3.8-flash` & `gemini-3.5-flash-lite`).
 * - Sends NO customer names, phone numbers, or addresses to Gemini.
 * - Lazily initialized after App Check setup in MainActivity.
 * - Supports multi-turn streaming chat with Google Search grounding, model mode switching,
 *   multimodal audio clip transcription (`audio/mp4`), and structured JSON Shift Coach recommendations.
 */
class RiderAiService {

    private val model by lazy {
        Firebase.ai.generativeModel(modelName = "gemini-3.8-flash")
    }

    private val groundedSearchModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            tools = listOf(Tool.googleSearch())
        )
    }

    private val fastLiteModel by lazy {
        Firebase.ai.generativeModel(modelName = "gemini-3.5-flash-lite")
    }

    private val shiftCoachSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "headline" to Schema.string(description = "Short 4-7 word title for the rider's current shift focus"),
                "bestNextAction" to Schema.string(description = "One concrete, practical recommendation for the next 30-60 minutes"),
                "recommendedMinNetPayInr" to Schema.integer(description = "Suggested minimum net pay in INR per order right now"),
                "estimatedHourlyInr" to Schema.integer(description = "Realistic estimated net earnings per hour in INR"),
                "spokenCoaching" to Schema.string(description = "Concise 2-sentence spoken advice in the rider's language, plain text only")
            )
        )
    }

    private val shiftCoachModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = shiftCoachSchema
            }
        )
    }

    private val deliveryScreenSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "isRealOrderOffer" to Schema.boolean(
                    description = "True ONLY if this screen is an active incoming delivery order offer waiting to be accepted. False for Home, Earnings, Wallet, Cash-in-hand, Incentives, Order History, Settings, or already-accepted deliveries."
                ),
                "screenType" to Schema.enumeration(
                    values = listOf("INCOMING_OFFER", "ACTIVE_PICKUP", "ACTIVE_DROP", "DASHBOARD_OR_EARNINGS", "OTHER"),
                    description = "Classification of the delivery partner app screen"
                ),
                "storeName" to Schema.string(
                    description = "Name of the store, Blinkit dark store, or restaurant to pick up from (empty if not an offer)"
                ),
                "storePickupAddress" to Schema.string(
                    description = "Street/locality pickup address of the store or dark store (no customer PII)"
                ),
                "customerDropArea" to Schema.string(
                    description = "Customer drop neighborhood/area/landmark only (no phone numbers, flat numbers, or full customer names)"
                ),
                "orderPayoutInr" to Schema.double(
                    description = "Payout in INR for THIS single order only (ignore today's total earnings, wallet balance, COD cash to collect, order ID, or timer)"
                ),
                "totalDistanceKm" to Schema.double(
                    description = "Total trip distance in km (sum pickup km + drop km if both shown)"
                ),
                "estimatedMinutes" to Schema.integer(
                    description = "Estimated total delivery duration in minutes"
                ),
                "acceptButtonText" to Schema.string(
                    description = "Exact text of the Accept button or Slide-to-Accept bar on screen"
                ),
                "isSlideToAccept" to Schema.boolean(
                    description = "True if accepting requires sliding/swiping a slider bar instead of a simple tap"
                ),
                "declineButtonText" to Schema.string(
                    description = "Exact text of the Decline/Reject/Deny/Skip button if visible"
                ),
                "confidence" to Schema.double(
                    description = "Confidence from 0.0 to 1.0"
                )
            )
        )
    }

    private val deliveryScreenAnalyzerModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = deliveryScreenSchema
            }
        )
    }

    /**
     * Fast Gemini 3.5 Flash-Lite structured JSON analyzer trained on Indian delivery partner apps
     * (Blinkit Partner, Zomato, Swiggy/Instamart, Zepto, Swish, Rapido, Porter, LoadShare, Ola, Uber).
     * Separates real incoming order offers from Earnings/Wallet/Home dashboards, distinguishes
     * Store/Dark-Store pickup address from Customer drop location, ignores noise numbers (COD,
     * today's earnings, order ID, timers), and identifies exact Accept / Slide-to-Accept controls.
     */
    suspend fun analyzeDeliveryScreenOffer(
        platformName: String,
        packageName: String,
        visibleTexts: List<String>,
        clickableLabels: List<String>,
        cityHint: String
    ): AiDeliveryScreenAnalysis? {
        val safeTexts = visibleTexts
            .map { RiderRepository.sanitizePersonalInfo(it).trim() }
            .filter { it.isNotBlank() }
            .take(36)
        val safeButtons = clickableLabels
            .map { RiderRepository.sanitizePersonalInfo(it).trim() }
            .filter { it.isNotBlank() }
            .take(18)

        if (safeTexts.isEmpty() && safeButtons.isEmpty()) return null

        val prompt = """
            You are an expert screen analyzer trained on Indian delivery partner Android apps:
            Blinkit Delivery Partner (Dark Store pickup -> Customer drop, often Slide-to-Accept), Zomato Delivery, Swiggy / Instamart, Zepto Rider, Swish, Rapido Captain, Porter Partner, LoadShare, Ola Driver, and Uber Driver.

            App: $platformName ($packageName), City: $cityHint
            Clickable controls: ${safeButtons.joinToString(" | ").ifBlank { "None" }}
            Visible screen text (top to bottom):
            ${safeTexts.mapIndexed { idx, line -> "${idx + 1}. $line" }.joinToString("\n")}

            Strict rules:
            1. Set isRealOrderOffer=false for Home/Online/Searching screens, Today's/Weekly Earnings, Wallet/Cash-in-Hand/Floating Cash, Incentives, Rate Card, Order History, Shift Booking, or already-accepted deliveries.
            2. For real incoming offers, NEVER confuse today's earnings, wallet balance, COD/collect cash, bill total, order ID, OTP, item count, or countdown timer with orderPayoutInr.
            3. Clearly separate the Store / Blinkit Dark Store name and pickup address from the Customer drop area/locality.
            4. If pickup distance and drop distance are shown separately (e.g., 0.8 km + 2.1 km or 800 m + 2.1 km), sum them for totalDistanceKm.
            5. Identify exact acceptButtonText and whether it is a slide/swipe bar (isSlideToAccept=true).
            Return strict JSON matching the schema.
        """.trimIndent()

        return try {
            val response = withTimeout(30_000L) {
                deliveryScreenAnalyzerModel.generateContent(prompt)
            }
            val raw = response.text?.trim().orEmpty()
            if (raw.isBlank()) null else parseDeliveryScreenAnalysisJson(raw)
        } catch (e: TimeoutCancellationException) {
            Log.w(TAG, "Gemini delivery screen analysis timed out")
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Gemini delivery screen analysis unavailable: ${e.localizedMessage}")
            null
        }
    }

    /**
     * Multi-turn streaming voice co-pilot powered by Gemini 3.8 Flash (with Google Search grounding)
     * or Gemini 3.5 Flash-Lite for ultra-fast responses.
     */
    fun streamOrderQuestion(
        order: OrderRecordEntity?,
        profile: RiderProfileEntity,
        question: String,
        language: RiderLanguage,
        recentHistory: List<CopilotChatTurn> = emptyList(),
        earnings: DailyEarningsSummary? = null,
        battery: BatteryTelemetry? = null,
        weather: WeatherSnapshot? = null,
        modelMode: RiderAiModelMode = RiderAiModelMode.STANDARD_GROUNDED,
        availableOrdersCount: Int = 0
    ): Flow<AiResponseState> = flow {
        emit(AiResponseState.Loading)
        val sanitizedQuestion = RiderRepository.sanitizePersonalInfo(question)
        val rangeKm = VehicleEconomics.calculateRemainingRangeKm(
            tankCapacityUnits = profile.tankCapacityUnits,
            currentFuelPercent = profile.currentFuelPercent,
            mileageKmPerUnit = profile.mileageKmPerUnit
        ).roundToInt()

        val systemContext = buildString {
            appendLine("You are Rider Bol, a concise, practical hands-free voice co-pilot for Indian delivery riders.")
            appendLine("Reply strictly in ${language.englishName} (${language.nativeName}).")
            appendLine("Keep your answer short (2-3 spoken sentences, max 55 words), plain natural speech with NO markdown, NO bullets, NO asterisks, and NO emojis so Text-to-Speech reads it clearly while riding.")
            appendLine("Context (anonymized): Vehicle=${VehicleMode.fromName(profile.vehicleMode).label}, Fuel=${FuelType.fromName(profile.fuelType).label}, Mileage=${profile.mileageKmPerUnit}, City=${profile.cityName}, FuelPrice=Rs ${profile.fuelPricePerUnit}, FuelLeft=${profile.currentFuelPercent}% (~$rangeKm km), MinNetTarget=Rs ${profile.autoAcceptMinNetPayInr.roundToInt()}, AvailableOrders=$availableOrdersCount.")
            if (earnings != null) {
                appendLine("Today's Earnings: ${earnings.completedCount} delivered, Net Rs ${earnings.totalNetInr.roundToInt()}, Fuel Rs ${earnings.totalFuelInr.roundToInt()}, Distance ${String.format("%.1f", earnings.totalDistanceKm)} km.")
            }
            if (battery != null) {
                appendLine("Battery: ${battery.levelPercent}% (${if (battery.isCharging) "charging" else "on battery"}). Weather: ${weather?.conditionLabel ?: "unknown"} ${weather?.temperatureC?.roundToInt() ?: ""}C.")
            }
            if (order != null) {
                appendLine("Active Order: Platform=${order.platformName}, Restaurant=${order.restaurantName}, Distance=${order.distanceKm} km, ETA=${order.estimatedMinutes} min, Traffic=${order.trafficLevel}, Gross=Rs ${order.grossPayInr.roundToInt()}, Fuel=Rs ${order.fuelCostInr.roundToInt()}, Net=Rs ${order.netPayInr.roundToInt()}, Competing=${order.competingRidersCount}, Status=${order.status}.")
            } else {
                appendLine("Active Order: None currently open.")
            }
        }

        val chatHistory = buildList {
            add(content("user") { text(systemContext) })
            add(content("model") { text("Understood. Ready to help in ${language.englishName} with short spoken answers.") })
            recentHistory.takeLast(6).forEach { turn ->
                val clean = RiderRepository.sanitizePersonalInfo(turn.text).take(240)
                if (clean.isNotBlank()) {
                    add(content(if (turn.isUser) "user" else "model") { text(clean) })
                }
            }
        }

        val selectedModel = when (modelMode) {
            RiderAiModelMode.STANDARD_GROUNDED -> groundedSearchModel
            RiderAiModelMode.FAST_LITE -> fastLiteModel
        }

        val accumulated = StringBuilder()
        try {
            withTimeout(45_000L) {
                val chat = selectedModel.startChat(history = chatHistory)
                chat.sendMessageStream(sanitizedQuestion).collect { chunk ->
                    val piece = chunk.text.orEmpty()
                    if (piece.isNotEmpty()) {
                        accumulated.append(piece)
                        emit(AiResponseState.Streaming(accumulated.toString()))
                    }
                }
            }
            val finalText = accumulated.toString().trim()
            if (finalText.isNotBlank()) {
                emit(AiResponseState.Success(finalText))
            } else {
                emit(
                    AiResponseState.Error(
                        message = "Gemini returned an empty response.",
                        offlineFallbackText = buildOfflineOrderFallback(order, profile)
                    )
                )
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Gemini order Q&A timed out", e)
            emit(
                AiResponseState.Error(
                    message = "AI request timed out — showing offline summary.",
                    offlineFallbackText = buildOfflineOrderFallback(order, profile)
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Gemini order Q&A failed", e)
            emit(
                AiResponseState.Error(
                    message = "Gemini unavailable (${e.localizedMessage ?: "offline"}) — using local summary.",
                    offlineFallbackText = buildOfflineOrderFallback(order, profile)
                )
            )
        }
    }

    /**
     * Multimodal Audio Transcription powered by Gemini 3.8 Flash (`audio/mp4`).
     * Transcribes a rider's recorded custom customer message or a customer's voice clip
     * cleanly into plain text.
     */
    suspend fun transcribeAudioClip(
        audioBytes: ByteArray,
        language: RiderLanguage,
        translateForCustomer: Boolean = false
    ): AiResponseState {
        if (audioBytes.isEmpty()) {
            return AiResponseState.Error("No audio recorded. Please try again.")
        }
        if (audioBytes.size > 19 * 1024 * 1024) {
            return AiResponseState.Error("Audio clip is too large. Keep recordings under 30 seconds.")
        }
        val instruction = if (translateForCustomer) {
            "Listen to this delivery rider audio clip (likely in ${language.englishName} or Indian English). " +
                "Transcribe what was spoken and rewrite it as one short, polite customer delivery message in clear English. " +
                "Return ONLY the final plain text message without quotes or markdown."
        } else {
            "Transcribe this short audio clip accurately. If the speaker is speaking ${language.englishName} (${language.nativeName}) or another Indian language, " +
                "provide the clean spoken transcription in ${language.englishName} (${language.nativeName}). " +
                "Return ONLY the plain text transcription without markdown or timestamps."
        }
        return try {
            val response = withTimeout(45_000L) {
                model.generateContent(
                    content {
                        inlineData(audioBytes, "audio/mp4")
                        text(instruction)
                    }
                )
            }
            val text = response.text?.trim().orEmpty()
            if (text.isNotBlank()) {
                AiResponseState.Success(text)
            } else {
                AiResponseState.Error("Could not detect clear speech in the recording. Please try again.")
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Audio transcription timed out", e)
            AiResponseState.Error("Audio transcription timed out after 45s. Please try a shorter clip.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Audio transcription failed", e)
            AiResponseState.Error("Transcription failed: ${e.localizedMessage ?: "network error"}")
        }
    }

    /**
     * Generates structured JSON Shift Coach recommendations via Gemini `responseSchema`
     * so riders get actionable earnings, fuel, and target-pay guidance in one clean card.
     */
    suspend fun generateShiftCoachInsight(
        earnings: DailyEarningsSummary,
        profile: RiderProfileEntity,
        battery: BatteryTelemetry,
        weather: WeatherSnapshot?,
        vehicleHealth: VehicleHealthSnapshot,
        activeOrder: OrderRecordEntity?,
        language: RiderLanguage
    ): ShiftCoachUiState {
        val rangeKm = VehicleEconomics.calculateRemainingRangeKm(
            tankCapacityUnits = profile.tankCapacityUnits,
            currentFuelPercent = profile.currentFuelPercent,
            mileageKmPerUnit = profile.mileageKmPerUnit
        ).roundToInt()

        val fallback = buildOfflineShiftCoachFallback(
            earnings = earnings,
            profile = profile,
            battery = battery,
            weather = weather,
            rangeKm = rangeKm
        )

        val prompt = """
            Analyze this Indian delivery partner's live shift telemetry and return JSON matching the schema.
            Write headline and bestNextAction in clear simple English (rider-friendly, no jargon).
            Write spokenCoaching strictly in ${language.englishName} (${language.nativeName}) in 2 short spoken sentences (plain text, no markdown).

            City: ${profile.cityName}
            Vehicle: ${VehicleMode.fromName(profile.vehicleMode).label} (${FuelType.fromName(profile.fuelType).label}), Mileage: ${profile.mileageKmPerUnit}, Fuel left: ${profile.currentFuelPercent}% (~$rangeKm km range)
            Current min net pay rule: Rs ${profile.autoAcceptMinNetPayInr.roundToInt()}
            Today's completed orders: ${earnings.completedCount}, Declined: ${earnings.declinedCount}, Net profit: Rs ${earnings.totalNetInr.roundToInt()}, Fuel spent: Rs ${earnings.totalFuelInr.roundToInt()}, Net/km: Rs ${String.format("%.1f", earnings.netPerKm)}
            Battery: ${battery.levelPercent}% (${if (battery.isCharging) "charging" else "on battery"}), Temp: ${battery.temperatureCelsius.roundToInt()}C
            Weather: ${weather?.conditionLabel ?: "Unknown"} ${weather?.temperatureC?.roundToInt() ?: ""}C ${weather?.alertMessage ?: ""}
            Maintenance: ${vehicleHealth.urgency.label} (${vehicleHealth.kmUntilNextService.roundToInt()} km to next service)
            Active Order: ${activeOrder?.let { "${it.platformName}, ${it.distanceKm} km, Net Rs ${it.netPayInr.roundToInt()}, Traffic ${it.trafficLevel}" } ?: "None"}
        """.trimIndent()

        return try {
            val response = withTimeout(45_000L) {
                shiftCoachModel.generateContent(prompt)
            }
            val jsonString = response.text?.trim().orEmpty()
            if (jsonString.isBlank()) {
                return ShiftCoachUiState.Error("AI Shift Coach returned an empty response.", fallback)
            }
            val parsed = parseShiftCoachJson(jsonString, fallback)
            ShiftCoachUiState.Success(parsed)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "AI Shift Coach timed out", e)
            ShiftCoachUiState.Error("AI Shift Coach timed out — showing smart local tips.", fallback)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "AI Shift Coach failed", e)
            ShiftCoachUiState.Error(
                message = "AI Shift Coach offline (${e.localizedMessage ?: "no connection"}).",
                fallback = fallback
            )
        }
    }

    suspend fun generateOrderBrief(
        order: OrderRecordEntity,
        profile: RiderProfileEntity,
        language: RiderLanguage
    ): AiResponseState {
        val prompt = """
            You are Rider Bol, a hands-free voice co-pilot for Indian delivery riders.
            Speak an ultra-clear order brief strictly in ${language.englishName} (${language.nativeName}).
            Include: platform (${order.platformName}), store/pickup (${order.restaurantName}, ${order.pickupArea}), drop area (${order.dropArea}), distance (${order.distanceKm} km), traffic (${order.trafficLevel}), gross pay (Rs ${order.grossPayInr.roundToInt()}), net pay after fuel (Rs ${order.netPayInr.roundToInt()}), time (${order.estimatedMinutes} mins), and ask whether to Accept or Skip based on min net pay target Rs ${profile.autoAcceptMinNetPayInr.roundToInt()}.
            Output plain spoken text only (max 52 words, no markdown or bullets).
        """.trimIndent()
        return runUnaryGeneration(prompt, offlineFallback = buildOfflineOrderFallback(order, profile))
    }

    suspend fun explainCompetitionResult(
        order: OrderRecordEntity,
        assessment: CompetitionAssessment,
        language: RiderLanguage
    ): AiResponseState {
        val prompt = """
            You are Rider Bol speaking to an Indian delivery rider strictly in ${language.englishName} (${language.nativeName}).
            Our offline competition engine already decided:
            Verdict: ${assessment.verdict.label} (Score ${assessment.score}/100).
            Metrics: ${order.platformName}, net pay Rs ${order.netPayInr.roundToInt()} (Rs ${String.format("%.1f", assessment.netPayPerKm)} per km), ${order.distanceKm} km, ${order.estimatedMinutes} mins, ${order.trafficLevel} traffic, ${assessment.competingRidersCount} competing riders nearby.
            Remind the rider that whoever accepts first gets the order.
            Speak a clear 2-sentence explanation matching this exact verdict (${assessment.verdict.label}). Plain spoken text only, no markdown.
        """.trimIndent()
        return runUnaryGeneration(prompt, offlineFallback = assessment.offlineSummary)
    }

    suspend fun translateRiderMessageForCustomer(
        riderText: String,
        riderLanguage: RiderLanguage,
        targetCustomerLanguage: String = "polite English"
    ): AiResponseState {
        val safeText = RiderRepository.sanitizePersonalInfo(riderText)
        val prompt = """
            Translate this short delivery rider message from ${riderLanguage.englishName} (${riderLanguage.nativeName}) into natural, polite $targetCustomerLanguage so it can be spoken aloud to the customer or sent in chat.
            Do not add any quotes, explanations, transliteration notes, or markdown — return ONLY the translated message in $targetCustomerLanguage.
            Message: "$safeText"
        """.trimIndent()
        return runUnaryGeneration(prompt, offlineFallback = safeText)
    }

    suspend fun translateCustomerReplyForRider(
        customerMessage: String,
        riderLanguage: RiderLanguage,
        customerLanguageHint: String = "auto-detected Indian or English language"
    ): AiResponseState {
        val safeText = RiderRepository.sanitizePersonalInfo(customerMessage)
        val prompt = """
            A delivery customer spoke or sent this message (language hint: $customerLanguageHint).
            Translate it accurately into natural, clear spoken ${riderLanguage.englishName} (${riderLanguage.nativeName}) so the delivery rider understands immediately when read aloud.
            Return ONLY the concise spoken translation in ${riderLanguage.nativeName}, plain text, no markdown or quotes.
            Customer message: "$safeText"
        """.trimIndent()
        return runUnaryGeneration(prompt, offlineFallback = safeText)
    }

    suspend fun generateTodayAnalysis(
        earnings: DailyEarningsSummary,
        profile: RiderProfileEntity,
        battery: BatteryTelemetry,
        weather: WeatherSnapshot?,
        vehicleHealth: VehicleHealthSnapshot,
        activeOrder: OrderRecordEntity?,
        connectedAppNames: List<String>,
        language: RiderLanguage
    ): AiResponseState {
        val rangeKm = VehicleEconomics.calculateRemainingRangeKm(
            tankCapacityUnits = profile.tankCapacityUnits,
            currentFuelPercent = profile.currentFuelPercent,
            mileageKmPerUnit = profile.mileageKmPerUnit
        ).roundToInt()
        val weatherSummary = if (weather?.isLive == true) {
            "${weather.conditionLabel}, ${weather.temperatureC.roundToInt()}C" +
                (weather.alertMessage?.let { " ($it)" } ?: "")
        } else {
            "Live weather not loaded yet"
        }
        val activeSummary = if (activeOrder != null) {
            "Active order: ${activeOrder.platformName} at ${activeOrder.restaurantName}, ${activeOrder.distanceKm} km, net pay Rs ${activeOrder.netPayInr.roundToInt()}, status ${activeOrder.status}."
        } else {
            "No active order right now."
        }
        val connectedSummary = connectedAppNames.takeIf { it.isNotEmpty() }?.joinToString(", ") ?: "None selected"

        val prompt = """
            You are Rider Bol, a practical hands-free voice co-pilot for Indian delivery riders.
            The rider asked what is happening today ("what's today's things").
            Analyze the live data below and reply strictly in ${language.englishName} (${language.nativeName}).
            Keep it crisp, practical, and spoken naturally in 3-4 short sentences (max 65 words). Plain text only — NO markdown, NO bullets, NO emojis.

            Rider: ${profile.name.ifBlank { "Rider" }}, City: ${profile.cityName}
            Connected apps: $connectedSummary
            Today's real earnings: ${earnings.completedCount} orders completed, gross Rs ${earnings.totalGrossInr.roundToInt()}, fuel Rs ${earnings.totalFuelInr.roundToInt()}, net profit Rs ${earnings.totalNetInr.roundToInt()} (${String.format("%.1f", earnings.totalDistanceKm)} km).
            $activeSummary
            Phone battery: ${battery.levelPercent}% (${if (battery.isCharging) "charging" else "not charging"}).
            Weather: $weatherSummary.
            Fuel & Vehicle: ${profile.currentFuelPercent}% fuel (~$rangeKm km range), maintenance: ${vehicleHealth.urgency.label} (${vehicleHealth.kmUntilNextService.roundToInt()} km to service).
        """.trimIndent()

        val offlineFallback = "Today in ${profile.cityName}: ${earnings.completedCount} orders done, ₹${earnings.totalNetInr.roundToInt()} net profit. " +
            "Battery ${battery.levelPercent} percent, fuel range $rangeKm km, weather $weatherSummary. $activeSummary"
        return runUnaryGeneration(prompt, offlineFallback = offlineFallback)
    }

    suspend fun generateEndOfDaySummary(
        earnings: DailyEarningsSummary,
        profile: RiderProfileEntity,
        language: RiderLanguage,
        perAppSummary: String = ""
    ): AiResponseState {
        val rangeKm = VehicleEconomics.calculateRemainingRangeKm(
            tankCapacityUnits = profile.tankCapacityUnits,
            currentFuelPercent = profile.currentFuelPercent,
            mileageKmPerUnit = profile.mileageKmPerUnit
        ).roundToInt()
        val prompt = """
            You are Rider Bol giving an encouraging end-of-day voice summary strictly in ${language.englishName} (${language.nativeName}).
            Vehicle: ${VehicleMode.fromName(profile.vehicleMode).label} (${FuelType.fromName(profile.fuelType).label}), Fuel left: ${profile.currentFuelPercent}% (~$rangeKm km).
            Today's stats: ${earnings.completedCount} orders completed, ${earnings.declinedCount} declined, gross pay Rs ${earnings.totalGrossInr.roundToInt()}, fuel cost Rs ${earnings.totalFuelInr.roundToInt()}, net profit Rs ${earnings.totalNetInr.roundToInt()}, distance ${String.format("%.1f", earnings.totalDistanceKm)} km, net per km Rs ${String.format("%.1f", earnings.netPerKm)}.
            Per-app breakdown: ${perAppSummary.ifBlank { "Not split by app yet" }}.
            Give a crisp 3-sentence spoken recap including per-app earnings, fuel left, and one helpful tip for tomorrow. No markdown or symbols.
        """.trimIndent()
        val offlineEod = "Today you completed ${earnings.completedCount} orders across ${String.format("%.1f", earnings.totalDistanceKm)} km for ₹${earnings.totalGrossInr.roundToInt()} gross, ₹${earnings.totalFuelInr.roundToInt()} fuel, leaving ₹${earnings.totalNetInr.roundToInt()} net profit with ${profile.currentFuelPercent}% (~$rangeKm km) fuel left."
        return runUnaryGeneration(prompt, offlineFallback = offlineEod)
    }

    private suspend fun runUnaryGeneration(
        prompt: String,
        offlineFallback: String
    ): AiResponseState {
        return try {
            val response = withTimeout(45_000L) {
                model.generateContent(prompt)
            }
            val text = response.text?.trim().orEmpty()
            if (text.isNotBlank()) {
                AiResponseState.Success(text)
            } else {
                AiResponseState.Error(
                    message = "Gemini returned an empty response — showing offline summary.",
                    offlineFallbackText = offlineFallback
                )
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Gemini call timed out", e)
            AiResponseState.Error(
                message = "Gemini timed out — showing offline summary.",
                offlineFallbackText = offlineFallback
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Gemini generation failed", e)
            AiResponseState.Error(
                message = "Gemini unavailable (${e.localizedMessage ?: "offline"}) — showing offline summary.",
                offlineFallbackText = offlineFallback
            )
        }
    }

    private fun buildOfflineOrderFallback(
        order: OrderRecordEntity?,
        profile: RiderProfileEntity
    ): String {
        if (order == null) {
            return "No active order right now. Open your connected delivery app or ask Rider Bol for today's update."
        }
        val meetsRule = order.netPayInr >= profile.autoAcceptMinNetPayInr && order.distanceKm <= profile.autoAcceptMaxKm
        val recommendation = if (meetsRule) "Meets your target — good to accept." else "Below your target — consider skipping."
        return "${order.platformName}: ${order.distanceKm} km, ${order.estimatedMinutes} mins, ${order.trafficLevel} traffic. Gross ₹${order.grossPayInr.roundToInt()}, fuel ₹${order.fuelCostInr.roundToInt()}, net ₹${order.netPayInr.roundToInt()}. $recommendation"
    }

    companion object {
        internal fun parseShiftCoachJson(
            rawJson: String,
            fallback: AiShiftCoachInsight
        ): AiShiftCoachInsight {
            val json = JSONObject(rawJson)
            return AiShiftCoachInsight(
                headline = json.optString("headline").ifBlank { fallback.headline },
                bestNextAction = json.optString("bestNextAction").ifBlank { fallback.bestNextAction },
                recommendedMinNetPayInr = json.optInt("recommendedMinNetPayInr", fallback.recommendedMinNetPayInr)
                    .coerceIn(20, 500),
                estimatedHourlyInr = json.optInt("estimatedHourlyInr", fallback.estimatedHourlyInr)
                    .coerceIn(80, 1200),
                spokenCoaching = json.optString("spokenCoaching").ifBlank { fallback.spokenCoaching },
                isOfflineFallback = false
            )
        }

        internal fun parseDeliveryScreenAnalysisJson(rawJson: String): AiDeliveryScreenAnalysis? {
            return runCatching {
                val json = JSONObject(rawJson)
                AiDeliveryScreenAnalysis(
                    isRealOrderOffer = json.optBoolean("isRealOrderOffer", false),
                    screenType = json.optString("screenType", "OTHER"),
                    storeName = RiderRepository.sanitizePersonalInfo(json.optString("storeName", "")).trim(),
                    storePickupAddress = RiderRepository.sanitizePersonalInfo(json.optString("storePickupAddress", "")).trim(),
                    customerDropArea = RiderRepository.sanitizePersonalInfo(json.optString("customerDropArea", "")).trim(),
                    orderPayoutInr = json.optDouble("orderPayoutInr", 0.0).takeIf { !it.isNaN() && it in 0.0..2000.0 } ?: 0.0,
                    totalDistanceKm = json.optDouble("totalDistanceKm", 0.0).takeIf { !it.isNaN() && it in 0.0..80.0 } ?: 0.0,
                    estimatedMinutes = json.optInt("estimatedMinutes", 0).coerceIn(0, 180),
                    acceptButtonText = json.optString("acceptButtonText", "").trim(),
                    isSlideToAccept = json.optBoolean("isSlideToAccept", false),
                    declineButtonText = json.optString("declineButtonText", "").trim(),
                    confidence = json.optDouble("confidence", 0.0).coerceIn(0.0, 1.0)
                )
            }.getOrNull()
        }

        internal fun buildOfflineShiftCoachFallback(
            earnings: DailyEarningsSummary,
            profile: RiderProfileEntity,
            battery: BatteryTelemetry,
            weather: WeatherSnapshot?,
            rangeKm: Int
        ): AiShiftCoachInsight {
            val minTarget = profile.autoAcceptMinNetPayInr.roundToInt().coerceAtLeast(35)
            val estHourly = if (earnings.completedCount > 0 && earnings.netPerKm > 0) {
                (earnings.netPerKm * 18.0).roundToInt().coerceIn(140, 480)
            } else {
                220
            }
            val (headline, action) = when {
                battery.isLowBattery ->
                    "Charge phone before peak orders" to "Battery is at ${battery.levelPercent}%. Plug into your bike charger so GPS and voice stay live."
                rangeKm < 35 ->
                    "Quick fuel top-up recommended" to "Only ~$rangeKm km range left. Refuel before taking orders over 4 km."
                weather?.alertMessage != null ->
                    "Ride safe — weather surge active" to "${weather.alertMessage} Prioritize shorter high-net orders near your zone."
                else ->
                    "Target short ₹$minTarget+ net trips" to "Stay near busy restaurant clusters in ${profile.cityName} and filter orders above ₹$minTarget net after fuel."
            }
            return AiShiftCoachInsight(
                headline = headline,
                bestNextAction = action,
                recommendedMinNetPayInr = minTarget,
                estimatedHourlyInr = estHourly,
                spokenCoaching = "$headline. $action",
                isOfflineFallback = true
            )
        }
    }
}
