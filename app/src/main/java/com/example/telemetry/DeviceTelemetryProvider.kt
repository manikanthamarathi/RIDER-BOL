package com.example.telemetry

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.BatteryManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.core.CityFuelRates
import com.example.core.IndianCityFuelTable
import com.squareup.moshi.Json
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query
import java.util.Locale
import java.util.concurrent.TimeUnit

private const val TAG = "RiderTelemetry"

data class BatteryTelemetry(
    val levelPercent: Int,
    val isCharging: Boolean,
    val temperatureCelsius: Float
) {
    val isLowBattery: Boolean get() = levelPercent <= 20 && !isCharging
    val isOverheating: Boolean get() = temperatureCelsius >= 41.0f
}

data class WeatherSnapshot(
    val temperatureC: Double,
    val rainMm: Double,
    val windKmh: Double,
    val conditionLabel: String,
    val alertMessage: String?,
    val isLive: Boolean
)

data class DetectedCityResult(
    val cityRates: CityFuelRates,
    val lat: Double,
    val lon: Double,
    val sourceNote: String
)

data class OpenMeteoResponse(
    @Json(name = "current") val current: OpenMeteoCurrent?
)

data class OpenMeteoCurrent(
    @Json(name = "temperature_2m") val temperature2m: Double?,
    @Json(name = "rain") val rain: Double?,
    @Json(name = "wind_speed_10m") val windSpeed10m: Double?,
    @Json(name = "weather_code") val weatherCode: Int?
)

interface OpenMeteoApi {
    @GET("v1/forecast")
    suspend fun getCurrentWeather(
        @Query("latitude") latitude: Double,
        @Query("longitude") longitude: Double,
        @Query("current") current: String = "temperature_2m,rain,wind_speed_10m,weather_code"
    ): OpenMeteoResponse
}

class DeviceTelemetryProvider(private val context: Context) {

    private val weatherApi: OpenMeteoApi by lazy {
        val moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
        val client = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .build()
        Retrofit.Builder()
            .baseUrl("https://api.open-meteo.com/")
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(OpenMeteoApi::class.java)
    }

    fun readBatteryTelemetry(): BatteryTelemetry {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val percent = if (level >= 0 && scale > 0) (level * 100) / scale else 100
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val tempTenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 300) ?: 300
        return BatteryTelemetry(
            levelPercent = percent.coerceIn(0, 100),
            isCharging = charging,
            temperatureCelsius = tempTenths / 10.0f
        )
    }

    fun hasLocationPermission(): Boolean {
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return coarse || fine
    }

    @SuppressLint("MissingPermission")
    suspend fun getCurrentCoordinates(
        fallbackLat: Double,
        fallbackLon: Double,
        fallbackLabel: String
    ): com.example.routing.GeoPointData = withContext(Dispatchers.IO) {
        if (!hasLocationPermission()) {
            return@withContext com.example.routing.GeoPointData(fallbackLat, fallbackLon, fallbackLabel)
        }
        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val providers = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )
        var best: Location? = null
        for (provider in providers) {
            runCatching {
                val loc = locationManager?.getLastKnownLocation(provider)
                if (loc != null && (best == null || loc.time > best!!.time)) {
                    best = loc
                }
            }
        }
        val resolved = best
        if (resolved != null) {
            com.example.routing.GeoPointData(resolved.latitude, resolved.longitude, "Live GPS")
        } else {
            com.example.routing.GeoPointData(fallbackLat, fallbackLon, fallbackLabel)
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun detectCityFromLocation(fallbackCityName: String): DetectedCityResult = withContext(Dispatchers.IO) {
        val fallbackRates = IndianCityFuelTable.findByCityName(fallbackCityName)
        if (!hasLocationPermission()) {
            return@withContext DetectedCityResult(
                cityRates = fallbackRates,
                lat = fallbackRates.lat,
                lon = fallbackRates.lon,
                sourceNote = "Using saved city (grant Location to auto-detect)"
            )
        }

        try {
            val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            val providers = listOf(
                LocationManager.NETWORK_PROVIDER,
                LocationManager.GPS_PROVIDER,
                LocationManager.PASSIVE_PROVIDER
            )
            var bestLocation: Location? = null
            for (provider in providers) {
                runCatching {
                    val loc = locationManager?.getLastKnownLocation(provider)
                    if (loc != null && (bestLocation == null || loc.time > bestLocation!!.time)) {
                        bestLocation = loc
                    }
                }
            }

            val loc = bestLocation ?: return@withContext DetectedCityResult(
                cityRates = fallbackRates,
                lat = fallbackRates.lat,
                lon = fallbackRates.lon,
                sourceNote = "GPS fix unavailable — using ${fallbackRates.city}"
            )

            var geocodedCity: String? = null
            if (Geocoder.isPresent()) {
                runCatching {
                    val geocoder = Geocoder(context, Locale.getDefault())
                    @Suppress("DEPRECATION")
                    val addresses = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                        geocoder.getFromLocation(loc.latitude, loc.longitude, 1)
                    } else {
                        geocoder.getFromLocation(loc.latitude, loc.longitude, 1)
                    }
                    geocodedCity = addresses?.firstOrNull()?.locality
                        ?: addresses?.firstOrNull()?.subAdminArea
                }
            }

            val rates = if (!geocodedCity.isNullOrBlank()) {
                IndianCityFuelTable.findByCityName(geocodedCity)
            } else {
                IndianCityFuelTable.findNearest(loc.latitude, loc.longitude)
            }

            DetectedCityResult(
                cityRates = rates,
                lat = loc.latitude,
                lon = loc.longitude,
                sourceNote = "Detected ${rates.city} via location"
            )
        } catch (e: Exception) {
            Log.e(TAG, "City detection failed", e)
            DetectedCityResult(
                cityRates = fallbackRates,
                lat = fallbackRates.lat,
                lon = fallbackRates.lon,
                sourceNote = "Manual city fallback: ${fallbackRates.city}"
            )
        }
    }

    suspend fun fetchLiveWeather(lat: Double, lon: Double): WeatherSnapshot = withContext(Dispatchers.IO) {
        try {
            val response = weatherApi.getCurrentWeather(latitude = lat, longitude = lon)
            val cur = response.current
            val temp = cur?.temperature2m ?: 30.0
            val rain = cur?.rain ?: 0.0
            val wind = cur?.windSpeed10m ?: 10.0
            val code = cur?.weatherCode ?: 0

            val condition = when {
                rain > 2.5 || code in 61..99 -> "Rainy"
                rain > 0.1 || code in 51..60 -> "Light Drizzle"
                code in 1..3 -> "Partly Cloudy"
                else -> "Clear Skies"
            }

            val alert = when {
                rain > 0.5 || code in 61..99 -> "Rain Alert: Carry rain gear, watch slippery roads, expect order surge!"
                temp >= 37.0 -> "Heat Alert (${temp.toInt()}°C): Hydrate every hour and avoid direct sun phone mount."
                wind >= 35.0 -> "High Wind Alert (${wind.toInt()} km/h): Ride carefully on flyovers."
                else -> null
            }

            WeatherSnapshot(
                temperatureC = temp,
                rainMm = rain,
                windKmh = wind,
                conditionLabel = condition,
                alertMessage = alert,
                isLive = true
            )
        } catch (e: Exception) {
            Log.w(TAG, "Open-Meteo weather fetch failed: ${e.message}")
            WeatherSnapshot(
                temperatureC = 0.0,
                rainMm = 0.0,
                windKmh = 0.0,
                conditionLabel = "Offline",
                alertMessage = "Live weather unavailable offline. Check skies before heading out.",
                isLive = false
            )
        }
    }
}
