package com.example.routing

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.Calendar
import java.util.concurrent.TimeUnit
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Free prototype [RouteProvider] backed by the public OSRM server (`router.project-osrm.org`).
 * Supports both primary route fetching and `alternatives=true` alternate-route comparison
 * ("is there any other route?"), with deterministic offline fallbacks.
 */
class OsrmRouteProvider(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build(),
    private val baseUrl: String = "https://router.project-osrm.org"
) : RouteProvider {

    override val providerName: String = "OSRM (Free Prototype)"

    override suspend fun fetchRoute(waypoints: List<GeoPointData>): Result<RouteSummary> =
        withContext(Dispatchers.IO) {
            val validPoints = waypoints.filter { it.isValid }
            if (validPoints.size < 2) {
                return@withContext Result.failure(IllegalArgumentException("At least 2 valid waypoints are required"))
            }

            val coordPath = validPoints.joinToString(";") { "${it.lon},${it.lat}" }
            val url = "$baseUrl/route/v1/driving/$coordPath?overview=full&geometries=geojson"

            try {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "RiderBolAndroid/1.0")
                    .get()
                    .build()
                client.newCall(request).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (response.isSuccessful && body.isNotBlank()) {
                        val parsed = parseOsrmResponseJson(body, validPoints)
                        if (parsed != null) {
                            return@withContext Result.success(parsed)
                        }
                    }
                }
            } catch (_: Exception) {
                // Fall back to deterministic offline Haversine estimate below.
            }

            Result.success(buildOfflineFallbackRoute(validPoints))
        }

    /**
     * Fetches up to 3 route alternatives (`alternatives=true`) so the rider can ask
     * "is there any other route?" and compare main road vs low-traffic bypass vs shortest cut.
     */
    suspend fun fetchAlternateRoutes(
        waypoints: List<GeoPointData>,
        hourOfDay: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    ): List<AlternateRouteOption> = withContext(Dispatchers.IO) {
        val validPoints = waypoints.filter { it.isValid }
        if (validPoints.size < 2) return@withContext emptyList()

        val coordPath = validPoints.joinToString(";") { "${it.lon},${it.lat}" }
        val url = "$baseUrl/route/v1/driving/$coordPath?overview=full&geometries=geojson&alternatives=true"

        try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "RiderBolAndroid/1.0")
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (response.isSuccessful && body.isNotBlank()) {
                    val parsedList = parseOsrmAlternativesJson(body, validPoints, hourOfDay)
                    if (parsedList.size >= 2) {
                        return@withContext parsedList
                    }
                    if (parsedList.size == 1) {
                        return@withContext expandWithEstimatedAlternatives(parsedList.first(), validPoints)
                    }
                }
            }
        } catch (_: Exception) {
            // Fall back cleanly below.
        }

        val fallback = buildOfflineFallbackRoute(validPoints, hourOfDay)
        val primary = AlternateRouteOption(
            id = "route_main",
            label = "Main Road (Fastest)",
            distanceKm = fallback.distanceKm,
            estimatedMinutes = fallback.estimatedMinutes,
            trafficLevel = fallback.trafficLevel,
            summaryNote = "Direct corridor · ${fallback.trafficLevel} traffic",
            isRecommended = true,
            points = fallback.points
        )
        expandWithEstimatedAlternatives(primary, validPoints)
    }

    companion object {
        fun parseOsrmAlternativesJson(
            jsonText: String,
            fallbackWaypoints: List<GeoPointData> = emptyList(),
            hourOfDay: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        ): List<AlternateRouteOption> {
            return runCatching {
                val root = JSONObject(jsonText)
                if (!root.optString("code").equals("Ok", ignoreCase = true)) return emptyList()
                val routes = root.optJSONArray("routes") ?: return emptyList()
                if (routes.length() == 0) return emptyList()

                val results = mutableListOf<AlternateRouteOption>()
                val count = routes.length().coerceAtMost(3)
                for (rIdx in 0 until count) {
                    val routeObj = routes.getJSONObject(rIdx)
                    val distanceMeters = routeObj.optDouble("distance", 0.0)
                    val durationSeconds = routeObj.optDouble("duration", 0.0)
                    val coords = routeObj.optJSONObject("geometry")?.optJSONArray("coordinates")
                    val polyPoints = mutableListOf<GeoPointData>()
                    if (coords != null) {
                        for (i in 0 until coords.length()) {
                            val pair = coords.optJSONArray(i) ?: continue
                            if (pair.length() >= 2) {
                                polyPoints.add(GeoPointData(lat = pair.optDouble(1), lon = pair.optDouble(0)))
                            }
                        }
                    }
                    val distanceKm = ((distanceMeters / 1000.0) * 10.0).roundToInt() / 10.0
                    val rawMinutes = (durationSeconds / 60.0).roundToInt().coerceAtLeast(3)
                    val (trafficLevel, multiplier) = estimateTrafficForIndianRoads(distanceKm, rawMinutes, hourOfDay)
                    val adjustedMinutes = (rawMinutes * multiplier).roundToInt().coerceAtLeast(rawMinutes)

                    val label = when (rIdx) {
                        0 -> "Route 1 · Main Corridor"
                        1 -> "Route 2 · Bypass / Less Signals"
                        else -> "Route 3 · Alternate Side Road"
                    }
                    results.add(
                        AlternateRouteOption(
                            id = "osrm_alt_$rIdx",
                            label = label,
                            distanceKm = distanceKm,
                            estimatedMinutes = adjustedMinutes,
                            trafficLevel = if (rIdx == 1 && trafficLevel == "Heavy") "Moderate" else trafficLevel,
                            summaryNote = if (rIdx == 0) "Primary OSRM route" else "Live OSRM alternative",
                            isRecommended = rIdx == 0,
                            points = polyPoints.ifEmpty { fallbackWaypoints }
                        )
                    )
                }
                results
            }.getOrDefault(emptyList())
        }

        fun expandWithEstimatedAlternatives(
            primary: AlternateRouteOption,
            waypoints: List<GeoPointData>
        ): List<AlternateRouteOption> {
            val baseKm = primary.distanceKm.coerceAtLeast(1.0)
            val baseMin = primary.estimatedMinutes.coerceAtLeast(6)

            val bypassKm = ((baseKm * 1.12) * 10.0).roundToInt() / 10.0
            val bypassMin = (baseMin * if (primary.trafficLevel == "Heavy") 0.85 else 0.96)
                .roundToInt()
                .coerceAtLeast(5)
            val bypassTraffic = if (primary.trafficLevel == "Heavy") "Moderate" else "Light"

            val shortCutKm = ((baseKm * 0.92) * 10.0).roundToInt() / 10.0
            val shortCutMin = (baseMin * 1.05).roundToInt().coerceAtLeast(5)

            return listOf(
                primary,
                AlternateRouteOption(
                    id = "route_low_traffic",
                    label = "Low-Traffic Bypass",
                    distanceKm = bypassKm,
                    estimatedMinutes = bypassMin,
                    trafficLevel = bypassTraffic,
                    summaryNote = "Avoids main junction signals · estimated $bypassTraffic traffic",
                    isRecommended = bypassMin < baseMin,
                    points = waypoints
                ),
                AlternateRouteOption(
                    id = "route_two_wheeler_short",
                    label = "2-Wheeler Inner Shortcut",
                    distanceKm = shortCutKm,
                    estimatedMinutes = shortCutMin,
                    trafficLevel = "Moderate",
                    summaryNote = "Saves ~${String.format("%.1f", (baseKm - shortCutKm).coerceAtLeast(0.1))} km fuel via inner lanes",
                    isRecommended = false,
                    points = waypoints
                )
            )
        }

        /**
         * Parses an OSRM GeoJSON route response into a [RouteSummary] with explicitly estimated traffic.
         */
        fun parseOsrmResponseJson(
            jsonText: String,
            fallbackWaypoints: List<GeoPointData> = emptyList(),
            hourOfDay: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        ): RouteSummary? {
            return runCatching {
                val root = JSONObject(jsonText)
                if (!root.optString("code").equals("Ok", ignoreCase = true)) return null
                val routes = root.optJSONArray("routes") ?: return null
                if (routes.length() == 0) return null

                val firstRoute = routes.getJSONObject(0)
                val distanceMeters = firstRoute.optDouble("distance", 0.0)
                val durationSeconds = firstRoute.optDouble("duration", 0.0)
                val geometry = firstRoute.optJSONObject("geometry")
                val coords = geometry?.optJSONArray("coordinates")

                val polyPoints = mutableListOf<GeoPointData>()
                if (coords != null) {
                    for (i in 0 until coords.length()) {
                        val pair = coords.optJSONArray(i) ?: continue
                        if (pair.length() >= 2) {
                            val lon = pair.optDouble(0)
                            val lat = pair.optDouble(1)
                            polyPoints.add(GeoPointData(lat = lat, lon = lon))
                        }
                    }
                }

                val distanceKm = ((distanceMeters / 1000.0) * 10.0).roundToInt() / 10.0
                val rawMinutes = (durationSeconds / 60.0).roundToInt().coerceAtLeast(3)
                val (trafficLevel, multiplier) = estimateTrafficForIndianRoads(
                    distanceKm = distanceKm,
                    baseMinutes = rawMinutes,
                    hourOfDay = hourOfDay
                )
                val adjustedMinutes = (rawMinutes * multiplier).roundToInt().coerceAtLeast(rawMinutes)

                RouteSummary(
                    points = polyPoints.ifEmpty { fallbackWaypoints },
                    distanceKm = distanceKm,
                    estimatedMinutes = adjustedMinutes,
                    trafficLevel = trafficLevel,
                    trafficDisplayLabel = "$trafficLevel (estimated)",
                    isTrafficEstimated = true,
                    providerName = "OSRM"
                )
            }.getOrNull()
        }

        fun buildOfflineFallbackRoute(
            waypoints: List<GeoPointData>,
            hourOfDay: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        ): RouteSummary {
            var straightKm = 0.0
            for (i in 0 until waypoints.lastIndex) {
                straightKm += haversineKm(waypoints[i], waypoints[i + 1])
            }
            val roadKm = ((straightKm * 1.32) * 10.0).roundToInt() / 10.0
            val baseMins = ((roadKm / 24.0) * 60.0).roundToInt().coerceAtLeast(5)
            val (trafficLevel, multiplier) = estimateTrafficForIndianRoads(roadKm, baseMins, hourOfDay)
            val estMins = (baseMins * multiplier).roundToInt().coerceAtLeast(baseMins)

            return RouteSummary(
                points = waypoints,
                distanceKm = roadKm,
                estimatedMinutes = estMins,
                trafficLevel = trafficLevel,
                trafficDisplayLabel = "$trafficLevel (estimated)",
                isTrafficEstimated = true,
                providerName = "Offline Estimate"
            )
        }

        fun estimateTrafficForIndianRoads(
            distanceKm: Double,
            baseMinutes: Int,
            hourOfDay: Int
        ): Pair<String, Double> {
            val isPeakHour = hourOfDay in 8..11 || hourOfDay in 17..21
            val avgSpeedKmh = if (baseMinutes > 0) distanceKm / (baseMinutes / 60.0) else 24.0
            return when {
                isPeakHour || avgSpeedKmh < 16.0 -> "Heavy" to 1.35
                hourOfDay in 12..16 || avgSpeedKmh < 24.0 -> "Moderate" to 1.15
                else -> "Light" to 1.0
            }
        }

        fun haversineKm(a: GeoPointData, b: GeoPointData): Double {
            val r = 6371.0
            val dLat = Math.toRadians(b.lat - a.lat)
            val dLon = Math.toRadians(b.lon - a.lon)
            val lat1 = Math.toRadians(a.lat)
            val lat2 = Math.toRadians(b.lat)
            val h = sin(dLat / 2).pow(2) + cos(lat1) * cos(lat2) * sin(dLon / 2).pow(2)
            return 2 * r * asin(sqrt(h.coerceIn(0.0, 1.0)))
        }
    }
}
