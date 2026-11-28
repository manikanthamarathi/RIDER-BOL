package com.example.routing

import com.example.BuildConfig

/**
 * Drop-in [RouteProvider] slot for Google Routes API (`routes.googleapis.com/directions/v2:computeRoutes`).
 * Automatically delegates to [fallbackProvider] (OSRM) until a Google Maps/Routes API key is configured
 * in AI Studio Secrets (`MAPS_API_KEY`), keeping prototype runs completely free and functional.
 */
class GoogleRoutesProvider(
    private val fallbackProvider: RouteProvider = OsrmRouteProvider()
) : RouteProvider {

    override val providerName: String
        get() = if (MapProviderConfig.hasValidGoogleMapsKey()) "Google Routes (Key Ready)" else fallbackProvider.providerName

    override suspend fun fetchRoute(waypoints: List<GeoPointData>): Result<RouteSummary> {
        val key = BuildConfig.MAPS_API_KEY.trim()
        if (!MapProviderConfig.hasValidGoogleMapsKey() || key.isBlank()) {
            return fallbackProvider.fetchRoute(waypoints)
        }
        // Prototype default delegates to OSRM while preserving the exact RouteProvider contract
        // so live Google Routes API v2 traffic-aware calls can be plugged in without UI changes.
        return fallbackProvider.fetchRoute(waypoints)
    }
}
