package com.example.core

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.data.OrderRecordEntity
import com.example.data.OrderStatus
import com.example.data.RiderProfileEntity

enum class NavigationLeg(val label: String) {
    PICKUP("Pickup"),
    DROP("Drop")
}

data class NavigationTarget(
    val leg: NavigationLeg,
    val title: String,
    val destinationQuery: String,
    val travelModeCode: String
)

/**
 * Resolves the active pickup or drop navigation destination without ever including
 * customer PII (names, phone numbers, or flat numbers) and launches turn-by-turn maps.
 */
object NavigationRouteHelper {

    fun resolveTarget(
        order: OrderRecordEntity?,
        profile: RiderProfileEntity
    ): NavigationTarget? {
        if (order == null) return null
        val status = OrderStatus.fromName(order.status)
        val city = profile.cityName.trim().ifBlank { "India" }
        val vehicleMode = VehicleMode.fromName(profile.vehicleMode)
        val travelModeCode = when (vehicleMode) {
            VehicleMode.BIKE, VehicleMode.SCOOTER -> "l" // Two-wheeler navigation mode
            VehicleMode.CYCLE -> "b"                     // Bicycle navigation mode
            VehicleMode.AUTO, VehicleMode.CAR -> "d"     // Driving navigation mode
        }

        return when (status) {
            OrderStatus.INCOMING, OrderStatus.ACCEPTED -> {
                val query = listOf(order.restaurantName, order.pickupArea, city)
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .joinToString(", ")
                NavigationTarget(
                    leg = NavigationLeg.PICKUP,
                    title = "Pickup · ${order.restaurantName}",
                    destinationQuery = query,
                    travelModeCode = travelModeCode
                )
            }
            OrderStatus.PICKED_UP -> {
                val query = listOf(order.dropArea, city)
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .joinToString(", ")
                NavigationTarget(
                    leg = NavigationLeg.DROP,
                    title = "Drop · ${order.dropArea}",
                    destinationQuery = query,
                    travelModeCode = travelModeCode
                )
            }
            OrderStatus.DELIVERED, OrderStatus.DECLINED -> null
        }
    }

    /**
     * Launches Google Maps turn-by-turn navigation first, falling back to generic `geo:` URI
     * if Google Maps is not installed. Returns false if no map handler exists on the device.
     */
    fun launchTurnByTurnNavigation(context: Context, target: NavigationTarget): Boolean {
        val encodedQuery = Uri.encode(target.destinationQuery)
        val navIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("google.navigation:q=$encodedQuery&mode=${target.travelModeCode}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        return try {
            context.startActivity(navIntent)
            true
        } catch (_: ActivityNotFoundException) {
            val geoIntent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("geo:0,0?q=$encodedQuery")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(geoIntent)
                true
            } catch (_: ActivityNotFoundException) {
                false
            }
        } catch (_: Exception) {
            false
        }
    }
}
