package com.example.routing

import com.example.BuildConfig

/**
 * Coordinates with an optional human-readable label (area/restaurant only — never customer PII).
 */
data class GeoPointData(
    val lat: Double,
    val lon: Double,
    val label: String = ""
) {
    val isValid: Boolean
        get() = lat in -90.0..90.0 && lon in -180.0..180.0 && !(lat == 0.0 && lon == 0.0)
}

/**
 * Result returned by any [RouteProvider] (OSRM free public server, Google Routes API, or offline fallback).
 * [isTrafficEstimated] is ALWAYS true unless live traffic telemetry is provided by an authenticated routing API.
 */
data class RouteSummary(
    val points: List<GeoPointData>,
    val distanceKm: Double,
    val estimatedMinutes: Int,
    val trafficLevel: String,          // "Light", "Moderate", "Heavy"
    val trafficDisplayLabel: String,   // e.g. "Moderate (estimated)"
    val isTrafficEstimated: Boolean = true,
    val providerName: String
)

/**
 * Alternate route option returned when the rider asks "is there any other route?".
 */
data class AlternateRouteOption(
    val id: String,
    val label: String,
    val distanceKm: Double,
    val estimatedMinutes: Int,
    val trafficLevel: String,
    val summaryNote: String,
    val isRecommended: Boolean = false,
    val points: List<GeoPointData> = emptyList()
)

/**
 * Pluggable routing interface so the free OSRM public server can be swapped for
 * Google Routes API without changing UI or ViewModel logic.
 */
interface RouteProvider {
    val providerName: String
    suspend fun fetchRoute(waypoints: List<GeoPointData>): Result<RouteSummary>
}

/**
 * Checks whether a real Google Maps API key has been injected via Secrets / BuildConfig.
 * When absent or still a placeholder, the map view automatically falls back to OpenStreetMap (osmdroid).
 */
object MapProviderConfig {
    fun hasValidGoogleMapsKey(): Boolean {
        val key = BuildConfig.MAPS_API_KEY.trim()
        return key.isNotEmpty() &&
            key != "YOUR_GOOGLE_MAPS_API_KEY" &&
            !key.startsWith("MY_") &&
            !key.startsWith("REPLACE_")
    }
}
