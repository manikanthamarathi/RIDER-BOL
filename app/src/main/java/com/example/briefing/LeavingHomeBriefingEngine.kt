package com.example.briefing

import com.example.core.FuelType
import com.example.core.IndianCityFuelTable
import com.example.core.RiderLanguage
import com.example.core.VehicleEconomics
import com.example.data.OrderRecordEntity
import com.example.data.RiderProfileEntity
import com.example.routing.GeoPointData
import com.example.routing.RouteSummary
import com.example.telemetry.BatteryTelemetry
import com.example.telemetry.WeatherSnapshot
import kotlin.math.roundToInt

enum class BriefingTriggerSource(val label: String) {
    VOICE_COMMAND("Voice (“I'm leaving”)"),
    START_DAY_BUTTON("Start Day Button"),
    HOME_GEOFENCE_EXIT("Home Geofence Exit")
}

data class LeavingHomeBriefingSnapshot(
    val triggerSource: BriefingTriggerSource,
    val language: RiderLanguage,
    val batteryPercent: Int,
    val isCharging: Boolean,
    val weatherSummary: String,
    val weatherAlert: String?,
    val fuelPercent: Int,
    val remainingRangeKm: Int,
    val fuelUnitLabel: String,
    val firstPickupLabel: String,
    val routeDistanceKm: Double?,
    val routeEtaMinutes: Int?,
    val trafficDisplayLabel: String,
    val isTrafficEstimated: Boolean,
    val spokenScript: String,
    val generatedAtMillis: Long = System.currentTimeMillis()
)

/**
 * Builds the Leaving Home Daily Route Briefing in the rider's language, combining:
 * 1. Phone battery & charging state
 * 2. Live Open-Meteo weather
 * 3. Remaining fuel % and range from vehicle mileage
 * 4. Estimated traffic on the route to the first pickup area
 */
object LeavingHomeBriefingEngine {

    fun resolveHomePoint(profile: RiderProfileEntity): GeoPointData {
        if (profile.homeLat != 0.0 && profile.homeLon != 0.0) {
            return GeoPointData(
                lat = profile.homeLat,
                lon = profile.homeLon,
                label = profile.homeLabel.ifBlank { "Home (${profile.cityName})" }
            )
        }
        val city = IndianCityFuelTable.findByCityName(profile.cityName)
        return GeoPointData(
            lat = city.lat,
            lon = city.lon,
            label = "Home · ${city.city}"
        )
    }

    fun resolveFirstPickupPoint(
        activeOrder: OrderRecordEntity?,
        profile: RiderProfileEntity
    ): GeoPointData {
        if (activeOrder != null && activeOrder.pickupLat != 0.0 && activeOrder.pickupLon != 0.0) {
            return GeoPointData(
                lat = activeOrder.pickupLat,
                lon = activeOrder.pickupLon,
                label = "${activeOrder.restaurantName} (${activeOrder.pickupArea})"
            )
        }
        val home = resolveHomePoint(profile)
        // Default nearby commercial pickup hub ~2.4 km northeast of city/home center when no active order exists yet.
        return GeoPointData(
            lat = home.lat + 0.018,
            lon = home.lon + 0.015,
            label = activeOrder?.pickupArea?.takeIf { it.isNotBlank() } ?: "${profile.cityName} Pickup Hub"
        )
    }

    fun resolveDropPoint(activeOrder: OrderRecordEntity?): GeoPointData? {
        if (activeOrder == null) return null
        if (activeOrder.dropLat != 0.0 && activeOrder.dropLon != 0.0) {
            return GeoPointData(
                lat = activeOrder.dropLat,
                lon = activeOrder.dropLon,
                label = "Drop · ${activeOrder.dropArea}"
            )
        }
        return null
    }

    fun buildBriefing(
        triggerSource: BriefingTriggerSource,
        profile: RiderProfileEntity,
        battery: BatteryTelemetry,
        weather: WeatherSnapshot?,
        activeOrder: OrderRecordEntity?,
        routeSummary: RouteSummary?
    ): LeavingHomeBriefingSnapshot {
        val language = RiderLanguage.fromCode(profile.languageCode)
        val fuelType = FuelType.fromName(profile.fuelType)
        val rangeKm = VehicleEconomics.calculateRemainingRangeKm(
            tankCapacityUnits = profile.tankCapacityUnits,
            currentFuelPercent = profile.currentFuelPercent,
            mileageKmPerUnit = profile.mileageKmPerUnit
        ).roundToInt()

        val chargingText = if (battery.isCharging) "charging" else "not charging"
        val weatherSummary = if (weather != null && weather.isLive) {
            "${weather.conditionLabel}, ${weather.temperatureC.roundToInt()}°C" +
                if (weather.rainMm > 0.1) ", rain ${String.format("%.1f", weather.rainMm)} mm" else ""
        } else {
            "Weather offline — check skies before riding"
        }

        val pickupPoint = resolveFirstPickupPoint(activeOrder, profile)
        val trafficLabel = routeSummary?.trafficDisplayLabel ?: "Moderate (estimated)"
        val isEstimated = routeSummary?.isTrafficEstimated ?: true
        val distanceText = routeSummary?.let { "${String.format("%.1f", it.distanceKm)} km" } ?: "nearby"
        val etaText = routeSummary?.let { "${it.estimatedMinutes} minutes" } ?: "about 15 minutes"

        val spokenScript = buildLocalizedSpokenBrief(
            language = language,
            riderName = profile.name.ifBlank { "Rider" },
            batteryPercent = battery.levelPercent,
            chargingText = chargingText,
            weatherSummary = weatherSummary,
            weatherAlert = weather?.alertMessage,
            fuelPercent = profile.currentFuelPercent,
            rangeKm = rangeKm,
            pickupName = pickupPoint.label,
            distanceText = distanceText,
            etaText = etaText,
            trafficLabel = trafficLabel
        )

        return LeavingHomeBriefingSnapshot(
            triggerSource = triggerSource,
            language = language,
            batteryPercent = battery.levelPercent,
            isCharging = battery.isCharging,
            weatherSummary = weatherSummary,
            weatherAlert = weather?.alertMessage,
            fuelPercent = profile.currentFuelPercent,
            remainingRangeKm = rangeKm,
            fuelUnitLabel = fuelType.label,
            firstPickupLabel = pickupPoint.label,
            routeDistanceKm = routeSummary?.distanceKm,
            routeEtaMinutes = routeSummary?.estimatedMinutes,
            trafficDisplayLabel = trafficLabel,
            isTrafficEstimated = isEstimated,
            spokenScript = spokenScript
        )
    }

    private fun buildLocalizedSpokenBrief(
        language: RiderLanguage,
        riderName: String,
        batteryPercent: Int,
        chargingText: String,
        weatherSummary: String,
        weatherAlert: String?,
        fuelPercent: Int,
        rangeKm: Int,
        pickupName: String,
        distanceText: String,
        etaText: String,
        trafficLabel: String
    ): String {
        val alertSuffix = weatherAlert?.let { " $it" }.orEmpty()
        return when (language) {
            RiderLanguage.KANNADA ->
                "ನಮಸ್ಕಾರ $riderName. ದಿನದ ಪ್ಲಾನ್ ಸಿದ್ಧವಾಗಿದೆ. ಫೋನ್ ಬ್ಯಾಟರಿ $batteryPercent ಶೇಕಡಾ, $chargingText. ಹವಾಮಾನ: $weatherSummary.$alertSuffix ಇಂಧನ $fuelPercent ಶೇಕಡಾ, ಸುಮಾರು $rangeKm ಕಿಲೋಮೀಟರ್ ರೇಂಜ್ ಇದೆ. ಮೊದಲ ಪಿಕ್‌ಅಪ್ $pickupName ಗೆ $distanceText, ಸುಮಾರು $etaText. ಅಂದಾಜು ಟ್ರಾಫಿಕ್: $trafficLabel. ಸುರಕ್ಷಿತವಾಗಿ ರೈಡ್ ಮಾಡಿ."
            RiderLanguage.HINDI ->
                "नमस्ते $riderName। आज का रूट ब्रीफ तैयार है। फोन बैटरी $batteryPercent प्रतिशत, $chargingText। मौसम: $weatherSummary।$alertSuffix फ्यूल $fuelPercent प्रतिशत, लगभग $rangeKm किलोमीटर रेंज है। पहले पिकअप $pickupName तक $distanceText, लगभग $etaText। अनुमानित ट्रैफिक: $trafficLabel। सुरक्षित राइड करें।"
            RiderLanguage.TAMIL ->
                "வணக்கம் $riderName. இன்றைய பயண விவரம் தயார். போன் பேட்டரி $batteryPercent சதவீதம், $chargingText. வானிலை: $weatherSummary.$alertSuffix எரிபொருள் $fuelPercent சதவீதம், சுமார் $rangeKm கிலோமீட்டர் ரேஞ்ச் உள்ளது. முதல் பிக்-அப் $pickupName வரை $distanceText, சுமார் $etaText. மதிப்பிடப்பட்ட போக்குவரத்து: $trafficLabel. பாதுகாப்பாக செல்லுங்கள்."
            RiderLanguage.TELUGU ->
                "నమస్కారం $riderName. ఈరోజు రూట్ బ్రీఫ్ సిద్ధంగా ఉంది. ఫోన్ బ్యాటరీ $batteryPercent శాతం, $chargingText. వాతావరణం: $weatherSummary.$alertSuffix ఇంధనం $fuelPercent శాతం, సుమారు $rangeKm కిలోమీటర్ల రేంజ్ ఉంది. మొదటి పికప్ $pickupName కు $distanceText, సుమారు $etaText. అంచనా ట్రాఫిక్: $trafficLabel. జాగ్రత్తగా రైడ్ చేయండి."
            RiderLanguage.MALAYALAM ->
                "നമസ്കാരം $riderName. ഇന്നത്തെ റൂട്ട് ബ്രീഫ് തയ്യാറാണ്. ഫോൺ ബാറ്ററി $batteryPercent ശതമാനം, $chargingText. കാലാവസ്ഥ: $weatherSummary.$alertSuffix ഇന്ധനം $fuelPercent ശതമാനം, ഏകദേശം $rangeKm കിലോമീറ്റർ റേഞ്ച് ഉണ്ട്. ആദ്യ പിക്കപ്പ് $pickupName ലേക്ക് $distanceText, ഏകദേശം $etaText. ഏകദേശ ട്രാഫിക്: $trafficLabel. സുരക്ഷിതമായി യാത്ര ചെയ്യൂ."
            else ->
                "Good ride $riderName. Today's briefing: Phone battery is $batteryPercent percent and $chargingText. Weather is $weatherSummary.$alertSuffix Fuel is $fuelPercent percent with about $rangeKm kilometers range. Route to $pickupName is $distanceText, about $etaText, with $trafficLabel traffic. Ride safe."
        }
    }
}
