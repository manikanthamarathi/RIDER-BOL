package com.example.earnings

import com.example.core.FuelType
import com.example.core.VehicleMode
import java.util.UUID
import kotlin.math.roundToInt

/**
 * Vehicle energy & profit breakdown covering Petrol Bike, Scooter, CNG Auto, EV, and Cycle.
 */
data class RideProfitBreakdown(
    val grossPayInr: Double,
    val distanceKm: Double,
    val energyCostInr: Double,
    val netProfitInr: Double,
    val netPerKmInr: Double,
    val isLossRide: Boolean,
    val vehicleLabel: String
)

enum class SupportTicketCategory(val label: String) {
    WRONG_FILL("Wrong Fill / Wrong Item"),
    MISSING_PAYOUT("Missing Payout / Tip"),
    WAIT_TIME_PENALTY("Long Wait Penalty"),
    CUSTOMER_NO_SHOW("Customer No-Show"),
    APP_GLITCH("Delivery App Issue"),
    FUEL_DISPUTE("Distance / Fuel Mismatch")
}

enum class SupportTicketStatus(val label: String) {
    OPEN("Open"),
    RESOLVED("Resolved")
}

data class RiderSupportTicket(
    val id: String = UUID.randomUUID().toString().take(8).uppercase(),
    val platformName: String,
    val category: SupportTicketCategory,
    val lossAmountInr: Double,
    val note: String,
    val status: SupportTicketStatus = SupportTicketStatus.OPEN,
    val createdAtMs: Long = System.currentTimeMillis()
) {
    fun buildShareableReport(riderCity: String): String {
        return buildString {
            appendLine("Rider Bol Support Ticket #$id")
            appendLine("Platform: $platformName | City: $riderCity")
            appendLine("Issue: ${category.label}")
            if (lossAmountInr > 0.0) {
                appendLine("Disputed / Loss Amount: ₹${lossAmountInr.roundToInt()}")
            }
            if (note.isNotBlank()) {
                appendLine("Details: $note")
            }
            appendLine("Status: ${status.label}")
        }.trim()
    }
}

object RideProfitCalculator {

    /**
     * Computes exact net profit after energy cost across Petrol Bike, Scooter, CNG Auto,
     * EV (kWh), and Cycle (zero energy cost).
     */
    fun calculate(
        grossPayInr: Double,
        distanceKm: Double,
        vehicleMode: VehicleMode,
        fuelType: FuelType,
        mileageKmPerUnit: Double,
        fuelPricePerUnit: Double
    ): RideProfitBreakdown {
        val energyCost = if (vehicleMode == VehicleMode.CYCLE || fuelType == FuelType.NONE) {
            0.0
        } else if (distanceKm > 0.0 && mileageKmPerUnit > 0.0 && fuelPricePerUnit > 0.0) {
            (((distanceKm / mileageKmPerUnit) * fuelPricePerUnit) * 100.0).roundToInt() / 100.0
        } else {
            0.0
        }
        val net = ((grossPayInr - energyCost) * 100.0).roundToInt() / 100.0
        val netPerKm = if (distanceKm > 0.0) ((net / distanceKm) * 10.0).roundToInt() / 10.0 else 0.0

        return RideProfitBreakdown(
            grossPayInr = grossPayInr,
            distanceKm = distanceKm,
            energyCostInr = energyCost,
            netProfitInr = net,
            netPerKmInr = netPerKm,
            isLossRide = net <= 0.0,
            vehicleLabel = if (vehicleMode == VehicleMode.CYCLE) "Cycle (₹0 fuel)" else "${vehicleMode.label} (${fuelType.label})"
        )
    }
}
