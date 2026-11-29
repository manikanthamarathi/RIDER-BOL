package com.example.copilot

import com.example.core.MaintenanceUrgency
import com.example.core.RiderLanguage
import com.example.core.VehicleEconomics
import com.example.core.VehicleHealthSnapshot
import com.example.data.OrderRecordEntity
import com.example.data.OrderStatus
import com.example.data.RiderProfileEntity
import com.example.telemetry.BatteryTelemetry
import com.example.telemetry.WeatherSnapshot
import kotlin.math.roundToInt

enum class CustomerMessageCategory(val badge: String) {
    ETA_CHECK("ETA Check"),
    ADDRESS_DIRECTION("Address / Directions"),
    LEAVE_AT_GATE("Gate / Door Drop"),
    CALL_REQUEST("Call Requested"),
    OTP_PIN("OTP / Delivery PIN"),
    THANKS_ACK("Acknowledgement"),
    GENERAL("Customer Note")
}

data class ClassifiedCustomerMessage(
    val category: CustomerMessageCategory,
    val suggestedReplyText: String,
    val autoSendEligible: Boolean,
    val spokenSummary: String
)

/**
 * Classifies incoming customer chat notifications (English + Hinglish + Indian scripts)
 * and suggests safe, polite replies while never exposing customer phone numbers.
 */
object CustomerMessageClassifier {

    private fun containsWholeWordOrPhrase(lowerPadded: String, term: String): Boolean {
        val w = term.trim().lowercase()
        if (w.isEmpty()) return false
        return if (w.length <= 5 && w.all { it.isLetter() && it.code < 128 }) {
            Regex("(?<![a-z])${Regex.escape(w)}(?![a-z])").containsMatchIn(lowerPadded)
        } else {
            lowerPadded.contains(w)
        }
    }

    fun classify(sanitizedMessage: String, etaMinutes: Int = 10): ClassifiedCustomerMessage {
        val lower = " ${sanitizedMessage.lowercase()} "
        val eta = etaMinutes.coerceIn(2, 60)

        return when {
            listOf("otp", "pin", "code", "ओटीपी", "ಓಟಿಪಿ").any { containsWholeWordOrPhrase(lower, it) } ->
                ClassifiedCustomerMessage(
                    category = CustomerMessageCategory.OTP_PIN,
                    suggestedReplyText = "Thank you, I will confirm the OTP at delivery.",
                    autoSendEligible = false,
                    spokenSummary = "Customer shared a delivery OTP or PIN note."
                )

            listOf("call me", "call", "ring", "phone", "कॉल", "ಕಾಲ್").any { containsWholeWordOrPhrase(lower, it) } ->
                ClassifiedCustomerMessage(
                    category = CustomerMessageCategory.CALL_REQUEST,
                    suggestedReplyText = "Calling you via the delivery app now.",
                    autoSendEligible = false,
                    spokenSummary = "Customer asked for a call. Say Call Customer to dial safely through the app."
                )

            listOf("gate", "security", "guard", "door", "bell", "leave at", "drop at", "गेट", "ಗೇಟ್").any {
                containsWholeWordOrPhrase(lower, it)
            } ->
                ClassifiedCustomerMessage(
                    category = CustomerMessageCategory.LEAVE_AT_GATE,
                    suggestedReplyText = "Sure, I will hand it over at the gate/door as requested.",
                    autoSendEligible = true,
                    spokenSummary = "Customer gave a gate or doorstep drop instruction."
                )

            listOf("where", "eta", "how long", "kitna time", "kab", "location", "reached", "ఎంత టైమ్", "ಎಷ್ಟು ಹೊತ್ತು").any {
                containsWholeWordOrPhrase(lower, it)
            } ->
                ClassifiedCustomerMessage(
                    category = CustomerMessageCategory.ETA_CHECK,
                    suggestedReplyText = "On the way! I will reach in about $eta minutes.",
                    autoSendEligible = true,
                    spokenSummary = "Customer is asking for your arrival time."
                )

            listOf("left", "right", "floor", "tower", "block", "flat", "landmark", "lane", "address", "building").any {
                containsWholeWordOrPhrase(lower, it)
            } ->
                ClassifiedCustomerMessage(
                    category = CustomerMessageCategory.ADDRESS_DIRECTION,
                    suggestedReplyText = "Got the directions, thank you. Reaching shortly.",
                    autoSendEligible = true,
                    spokenSummary = "Customer sent directions or landmark details."
                )

            listOf("ok", "okay", "thanks", "thank you", "thx", "fine", "sure", "ठीक", "ಸರಿ").any {
                containsWholeWordOrPhrase(lower, it)
            } ->
                ClassifiedCustomerMessage(
                    category = CustomerMessageCategory.THANKS_ACK,
                    suggestedReplyText = "Thank you!",
                    autoSendEligible = false,
                    spokenSummary = "Customer acknowledged your message."
                )

            else ->
                ClassifiedCustomerMessage(
                    category = CustomerMessageCategory.GENERAL,
                    suggestedReplyText = "Got it, reaching shortly.",
                    autoSendEligible = false,
                    spokenSummary = "New customer message received."
                )
        }
    }
}

enum class SituationSeverity { INFO, CAUTION, CRITICAL }

data class RiderSituationPlan(
    val headline: String,
    val recommendation: String,
    val severity: SituationSeverity,
    val spokenCue: String
)

/**
 * Deterministic real-time shift situation planner combining battery, fuel range, weather,
 * vehicle maintenance, and active order economics.
 */
object SituationPlanner {

    fun evaluate(
        profile: RiderProfileEntity,
        activeOrder: OrderRecordEntity?,
        battery: BatteryTelemetry,
        weather: WeatherSnapshot?,
        vehicleHealth: VehicleHealthSnapshot
    ): RiderSituationPlan {
        val fuelRangeKm = VehicleEconomics.calculateRemainingRangeKm(
            tankCapacityUnits = profile.tankCapacityUnits,
            currentFuelPercent = profile.currentFuelPercent,
            mileageKmPerUnit = profile.mileageKmPerUnit
        )

        if (battery.isOverheating) {
            return RiderSituationPlan(
                headline = "Phone Overheating (${battery.temperatureCelsius.roundToInt()}°C)",
                recommendation = "Remove phone from direct sun or unplug fast charger before taking long routes.",
                severity = SituationSeverity.CRITICAL,
                spokenCue = "Warning: phone temperature is high. Shade your phone mount before the next trip."
            )
        }

        if (battery.isLowBattery) {
            return RiderSituationPlan(
                headline = "Low Battery (${battery.levelPercent}%)",
                recommendation = "Connect bike charger or power bank now so continuous voice & GPS stay online.",
                severity = SituationSeverity.CRITICAL,
                spokenCue = "Battery is at ${battery.levelPercent} percent. Plug into your bike charger soon."
            )
        }

        if (activeOrder != null && fuelRangeKm < activeOrder.distanceKm + 8.0) {
            return RiderSituationPlan(
                headline = "Fuel Range Tight (${fuelRangeKm.roundToInt()} km left)",
                recommendation = "Refuel or top up right after this ${String.format("%.1f", activeOrder.distanceKm)} km trip.",
                severity = SituationSeverity.CRITICAL,
                spokenCue = "Fuel range is only ${fuelRangeKm.roundToInt()} kilometers. Plan a quick fuel stop."
            )
        }

        if (weather?.alertMessage != null) {
            return RiderSituationPlan(
                headline = "Weather Alert: ${weather.conditionLabel}",
                recommendation = weather.alertMessage,
                severity = SituationSeverity.CAUTION,
                spokenCue = weather.alertMessage
            )
        }

        if (vehicleHealth.urgency == MaintenanceUrgency.SERVICE_DUE) {
            return RiderSituationPlan(
                headline = "Vehicle Service Overdue",
                recommendation = vehicleHealth.brakeOilNote,
                severity = SituationSeverity.CAUTION,
                spokenCue = vehicleHealth.spokenAlert
            )
        }

        if (activeOrder != null) {
            val status = OrderStatus.fromName(activeOrder.status)
            val assistant = profile.assistantName.ifBlank { "Rider Bol" }
            val nextHint = when (status) {
                OrderStatus.INCOMING -> "Say \"Accept\" or \"Decline\" hands-free — Net ₹${activeOrder.netPayInr.roundToInt()}."
                OrderStatus.ACCEPTED -> "Head to ${activeOrder.restaurantName}. Say \"Hey $assistant navigate\" for directions."
                OrderStatus.PICKED_UP -> "Delivering to ${activeOrder.dropArea}. Say \"Delivered\" when done."
                else -> "Ready for your next order in ${profile.cityName}."
            }
            return RiderSituationPlan(
                headline = "Active Trip Co-Pilot (${activeOrder.platformName})",
                recommendation = nextHint,
                severity = SituationSeverity.INFO,
                spokenCue = nextHint
            )
        }

        val assistant = profile.assistantName.ifBlank { "Rider Bol" }
        val lang = RiderLanguage.fromCode(profile.languageCode)
        return RiderSituationPlan(
            headline = "All Systems Road-Ready",
            recommendation = "Battery ${battery.levelPercent}% · Range ${fuelRangeKm.roundToInt()} km · Say \"$assistant\" anytime (${lang.nativeName}).",
            severity = SituationSeverity.INFO,
            spokenCue = "All systems ready. Battery ${battery.levelPercent} percent and ${fuelRangeKm.roundToInt()} kilometers range."
        )
    }
}
