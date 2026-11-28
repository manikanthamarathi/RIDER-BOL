package com.example.voice

import android.util.Log
import com.example.core.CompetitionAssessment
import com.example.core.FuelType
import com.example.core.RiderLanguage
import com.example.core.VehicleMode
import com.example.data.DailyEarningsSummary
import com.example.data.OrderRecordEntity
import com.example.data.RiderProfileEntity
import com.example.data.RiderRepository
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout
import kotlin.math.roundToInt

private const val TAG = "RiderAiService"

sealed interface AiResponseState {
    data object Idle : AiResponseState
    data object Loading : AiResponseState
    data class Streaming(val text: String) : AiResponseState
    data class Success(val text: String, val isOfflineFallback: Boolean = false) : AiResponseState
    data class Error(val message: String, val offlineFallbackText: String? = null) : AiResponseState
}

/**
 * Gemini AI service powered by Firebase AI Logic (`Firebase.ai` with `gemini-3.8-flash`).
 * - Sends NO customer names, phone numbers, or addresses to Gemini.
 * - Lazily initialized after App Check setup in MainActivity.
 * - Surfaces authentic Gemini errors AND supplies deterministic offline template fallbacks
 *   built from the active order / earnings data so riders are never left stranded offline.
 */
class RiderAiService {

    private val model by lazy {
        Firebase.ai.generativeModel(modelName = "gemini-3.8-flash")
    }

    fun streamOrderQuestion(
        order: OrderRecordEntity?,
        profile: RiderProfileEntity,
        question: String,
        language: RiderLanguage
    ): Flow<AiResponseState> = flow {
        emit(AiResponseState.Loading)
        val sanitizedQuestion = RiderRepository.sanitizePersonalInfo(question)
        val prompt = buildString {
            appendLine("You are Rider Bol, a concise hands-free voice co-pilot for Indian delivery riders.")
            appendLine("Reply strictly in ${language.englishName} (${language.nativeName}).")
            appendLine("Keep your answer short (2-3 spoken sentences, max 50 words), plain conversational text with NO markdown, NO bullet points, and NO asterisks so Text-to-Speech reads it naturally while riding.")
            appendLine()
            appendLine("Vehicle=${VehicleMode.fromName(profile.vehicleMode).label}, Fuel=${FuelType.fromName(profile.fuelType).label}, Mileage=${profile.mileageKmPerUnit}, City=${profile.cityName}, FuelPrice=Rs ${profile.fuelPricePerUnit}, TargetMinNetPay=Rs ${profile.autoAcceptMinNetPayInr}.")
            if (order != null) {
                appendLine("Order Metrics (anonymized): Platform=${order.platformName}, Distance=${order.distanceKm} km, Time=${order.estimatedMinutes} min, Traffic=${order.trafficLevel}, RestaurantsOnRoute=${order.restaurantsOnRoute}, GrossPay=Rs ${order.grossPayInr}, FuelCost=Rs ${order.fuelCostInr}, NetPayAfterFuel=Rs ${order.netPayInr}, CompetingRiders=${order.competingRidersCount}, Status=${order.status}.")
            } else {
                appendLine("Active Order: None currently open.")
            }
            appendLine("Rider asks: $sanitizedQuestion")
        }

        val accumulated = StringBuilder()
        try {
            withTimeout(45_000L) {
                model.generateContentStream(prompt).collect { chunk ->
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
                    message = "Gemini timed out — using offline order summary.",
                    offlineFallbackText = buildOfflineOrderFallback(order, profile)
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Gemini order Q&A failed", e)
            emit(
                AiResponseState.Error(
                    message = "Gemini offline (${e.localizedMessage ?: "no connection"}) — using local summary.",
                    offlineFallbackText = buildOfflineOrderFallback(order, profile)
                )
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
            Include: platform (${order.platformName}), distance (${order.distanceKm} km), traffic (${order.trafficLevel}), restaurants on route (${order.restaurantsOnRoute}), gross pay (Rs ${order.grossPayInr.roundToInt()}), net pay after fuel (Rs ${order.netPayInr.roundToInt()}), time (${order.estimatedMinutes} mins), and a quick Accept or Skip verdict based on min net pay target Rs ${profile.autoAcceptMinNetPayInr.roundToInt()}.
            Output plain spoken text only (max 45 words, no markdown or bullets).
        """.trimIndent()
        return runUnaryGeneration(prompt, offlineFallback = buildOfflineOrderFallback(order, profile))
    }

    /**
     * Competition score and verdict are already computed deterministically offline by [CompetitionScorer].
     * Gemini is used ONLY to turn that deterministic result into a natural spoken explanation.
     */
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
            Translate this short delivery rider message from ${riderLanguage.englishName} into natural, polite $targetCustomerLanguage to send in a delivery app chat.
            Do not add any quotes, explanations, or markdown — return ONLY the translated message ready to send.
            Message: "$safeText"
        """.trimIndent()
        return runUnaryGeneration(prompt, offlineFallback = safeText)
    }

    suspend fun translateCustomerReplyForRider(
        customerMessage: String,
        riderLanguage: RiderLanguage
    ): AiResponseState {
        val safeText = RiderRepository.sanitizePersonalInfo(customerMessage)
        val prompt = """
            Translate this customer delivery message into clear spoken ${riderLanguage.englishName} (${riderLanguage.nativeName}) so it can be read aloud to a riding delivery partner.
            Return ONLY the concise spoken translation, plain text, no markdown.
            Customer message: "$safeText"
        """.trimIndent()
        return runUnaryGeneration(prompt, offlineFallback = safeText)
    }

    suspend fun generateEndOfDaySummary(
        earnings: DailyEarningsSummary,
        profile: RiderProfileEntity,
        language: RiderLanguage
    ): AiResponseState {
        val prompt = """
            You are Rider Bol giving an encouraging end-of-day voice summary strictly in ${language.englishName} (${language.nativeName}).
            Vehicle: ${VehicleMode.fromName(profile.vehicleMode).label} (${FuelType.fromName(profile.fuelType).label}).
            Today's stats: ${earnings.completedCount} orders completed, ${earnings.declinedCount} declined, gross pay Rs ${earnings.totalGrossInr.roundToInt()}, fuel cost Rs ${earnings.totalFuelInr.roundToInt()}, net profit Rs ${earnings.totalNetInr.roundToInt()}, distance ${String.format("%.1f", earnings.totalDistanceKm)} km, net per km Rs ${String.format("%.1f", earnings.netPerKm)}.
            Give a crisp 2-3 sentence spoken recap with one helpful tip for tomorrow. No markdown or symbols.
        """.trimIndent()
        val offlineEod = "Today you completed ${earnings.completedCount} orders for ₹${earnings.totalGrossInr.roundToInt()} gross, ₹${earnings.totalFuelInr.roundToInt()} fuel, leaving ₹${earnings.totalNetInr.roundToInt()} net profit at ₹${String.format("%.1f", earnings.netPerKm)} per kilometer."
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
            return "No active order right now. Tap Test Order or wait for a live delivery alert."
        }
        val meetsRule = order.netPayInr >= profile.autoAcceptMinNetPayInr && order.distanceKm <= profile.autoAcceptMaxKm
        val recommendation = if (meetsRule) "Meets your target — good to accept." else "Below your target — consider skipping."
        return "${order.platformName}: ${order.distanceKm} km, ${order.estimatedMinutes} mins, ${order.trafficLevel} traffic. Gross ₹${order.grossPayInr.roundToInt()}, fuel ₹${order.fuelCostInr.roundToInt()}, net ₹${order.netPayInr.roundToInt()}. $recommendation"
    }
}
