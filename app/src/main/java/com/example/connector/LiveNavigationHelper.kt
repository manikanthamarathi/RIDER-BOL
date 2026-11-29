package com.example.connector

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.core.VehicleMode

/**
 * Zero-API-key Google Maps two-wheeler / cycle / auto turn-by-turn navigation launcher.
 * Uses `google.navigation:q=...&mode=l` for bikes & scooters, `mode=b` for cycles,
 * and `mode=d` for autos & cars, with automatic fallback to `geo:` intent.
 */
object LiveNavigationHelper {

    fun modeCodeFor(vehicleMode: VehicleMode): String = when (vehicleMode) {
        VehicleMode.BIKE, VehicleMode.SCOOTER -> "l" // Two-wheeler mode
        VehicleMode.CYCLE -> "b"                     // Bicycle mode
        VehicleMode.AUTO, VehicleMode.CAR -> "d"     // Driving mode
    }

    fun buildNavigationUri(
        destinationQuery: String,
        vehicleMode: VehicleMode = VehicleMode.BIKE
    ): Uri {
        val encoded = Uri.encode(destinationQuery.trim())
        val mode = modeCodeFor(vehicleMode)
        return Uri.parse("google.navigation:q=$encoded&mode=$mode")
    }

    fun buildCoordinateNavigationUri(
        latitude: Double,
        longitude: Double,
        vehicleMode: VehicleMode = VehicleMode.BIKE
    ): Uri {
        val mode = modeCodeFor(vehicleMode)
        return Uri.parse("google.navigation:q=$latitude,$longitude&mode=$mode")
    }

    fun launchTwoWheelerNavigation(
        context: Context,
        destinationQuery: String,
        vehicleMode: VehicleMode = VehicleMode.BIKE
    ): Boolean {
        val clean = destinationQuery.trim()
        if (clean.isBlank()) return false

        val primaryIntent = Intent(Intent.ACTION_VIEW, buildNavigationUri(clean, vehicleMode)).apply {
            setPackage("com.google.android.apps.maps")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return launchWithFallback(context, primaryIntent, clean)
    }

    fun launchCoordinateNavigation(
        context: Context,
        latitude: Double,
        longitude: Double,
        label: String = "",
        vehicleMode: VehicleMode = VehicleMode.BIKE
    ): Boolean {
        val primaryIntent = Intent(
            Intent.ACTION_VIEW,
            buildCoordinateNavigationUri(latitude, longitude, vehicleMode)
        ).apply {
            setPackage("com.google.android.apps.maps")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val geoFallback = if (label.isNotBlank()) "$latitude,$longitude(${Uri.encode(label)})" else "$latitude,$longitude"
        return launchWithFallback(context, primaryIntent, geoFallback)
    }

    private fun launchWithFallback(
        context: Context,
        primaryIntent: Intent,
        fallbackQuery: String
    ): Boolean {
        return try {
            context.startActivity(primaryIntent)
            true
        } catch (_: ActivityNotFoundException) {
            val genericNav = Intent(Intent.ACTION_VIEW, primaryIntent.data).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(genericNav)
                true
            } catch (_: ActivityNotFoundException) {
                val geoIntent = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("geo:0,0?q=${Uri.encode(fallbackQuery)}")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching {
                    context.startActivity(geoIntent)
                    true
                }.getOrDefault(false)
            }
        } catch (_: Exception) {
            false
        }
    }
}
