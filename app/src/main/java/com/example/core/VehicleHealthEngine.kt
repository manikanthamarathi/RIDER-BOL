package com.example.core

import com.example.data.RiderProfileEntity
import kotlin.math.roundToInt

enum class MaintenanceUrgency(val label: String) {
    HEALTHY("Road Ready"),
    SERVICE_SOON("Service Soon"),
    SERVICE_DUE("Service Overdue")
}

data class VehicleHealthSnapshot(
    val vehicleLabel: String,
    val odometerKm: Double,
    val kmSinceLastService: Double,
    val kmUntilNextService: Double,
    val serviceIntervalKm: Int,
    val serviceProgressFraction: Float,
    val urgency: MaintenanceUrgency,
    val tyreCheckNote: String,
    val brakeOilNote: String,
    val evBatteryHealthPercent: Int?,
    val spokenAlert: String
)

/**
 * Deterministic on-device Vehicle Health & Maintenance monitor tailored for Indian delivery
 * bikes, scooters, autos, and EVs.
 */
object VehicleHealthEngine {

    fun defaultServiceIntervalKm(mode: VehicleMode, fuel: FuelType): Int {
        if (fuel == FuelType.ELECTRIC) return 5000
        return when (mode) {
            VehicleMode.BIKE -> 3000
            VehicleMode.SCOOTER -> 3000
            VehicleMode.AUTO -> 5000
            VehicleMode.CAR -> 7500
            VehicleMode.CYCLE -> 1500
        }
    }

    fun evaluate(profile: RiderProfileEntity): VehicleHealthSnapshot {
        val mode = VehicleMode.fromName(profile.vehicleMode)
        val fuel = FuelType.fromName(profile.fuelType)
        val interval = profile.serviceIntervalKm.coerceIn(1000, 15000)
        val odo = profile.odometerKm.coerceAtLeast(0.0)
        val lastService = profile.lastServiceOdometerKm.coerceIn(0.0, odo)
        val sinceService = (odo - lastService).coerceAtLeast(0.0)
        val remaining = (interval - sinceService).coerceAtLeast(0.0)
        val progress = (sinceService / interval.toDouble()).toFloat().coerceIn(0f, 1f)

        val urgency = when {
            sinceService >= interval -> MaintenanceUrgency.SERVICE_DUE
            remaining <= 400.0 -> MaintenanceUrgency.SERVICE_SOON
            else -> MaintenanceUrgency.HEALTHY
        }

        val isEv = fuel == FuelType.ELECTRIC
        val evHealth = if (isEv) profile.evBatteryHealthPercent.coerceIn(50, 100) else null

        val tyreNote = when {
            sinceService >= interval * 0.85 -> "Check tyre tread & air pressure before shift"
            else -> "Tyre pressure check every 7 days recommended"
        }

        val brakeOilNote = if (isEv) {
            "Brake pads & charger port check at ${remaining.roundToInt()} km"
        } else {
            when (urgency) {
                MaintenanceUrgency.SERVICE_DUE -> "Engine oil & brake service overdue by ${(sinceService - interval).roundToInt()} km"
                MaintenanceUrgency.SERVICE_SOON -> "Engine oil & chain lube due in ${remaining.roundToInt()} km"
                MaintenanceUrgency.HEALTHY -> "Oil & brake pads healthy · ${remaining.roundToInt()} km to next service"
            }
        }

        val spoken = buildString {
            append("${mode.label} odometer is ${odo.roundToInt()} kilometers. ")
            when (urgency) {
                MaintenanceUrgency.SERVICE_DUE -> {
                    append("Maintenance alert: service is overdue by ${(sinceService - interval).roundToInt()} kilometers. Please schedule oil and brake service soon. ")
                }
                MaintenanceUrgency.SERVICE_SOON -> {
                    append("Service is due in ${remaining.roundToInt()} kilometers. Plan an oil and brake check this week. ")
                }
                MaintenanceUrgency.HEALTHY -> {
                    append("Vehicle health is good. Next service is in ${remaining.roundToInt()} kilometers. ")
                }
            }
            if (evHealth != null) {
                append("EV battery health is $evHealth percent.")
            }
        }.trim()

        return VehicleHealthSnapshot(
            vehicleLabel = "${mode.label} (${fuel.label})",
            odometerKm = odo,
            kmSinceLastService = sinceService,
            kmUntilNextService = remaining,
            serviceIntervalKm = interval,
            serviceProgressFraction = progress,
            urgency = urgency,
            tyreCheckNote = tyreNote,
            brakeOilNote = brakeOilNote,
            evBatteryHealthPercent = evHealth,
            spokenAlert = spoken
        )
    }
}
