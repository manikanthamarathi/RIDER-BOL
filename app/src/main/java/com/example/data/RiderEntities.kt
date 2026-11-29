package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.core.FuelType
import com.example.core.RiderAppsCatalog
import com.example.core.RiderLanguage
import com.example.core.VehicleMode

@Entity(tableName = "rider_profile")
data class RiderProfileEntity(
    @PrimaryKey val id: Int = 1,
    val name: String = "",
    val phoneNumber: String = "",
    val isAuthenticated: Boolean = false,
    val hasCompletedIntro: Boolean = false,
    val languageCode: String = RiderLanguage.KANNADA.code,
    val vehicleMode: String = VehicleMode.BIKE.name,
    val fuelType: String = FuelType.PETROL.name,
    val mileageKmPerUnit: Double = 48.0,
    val tankCapacityUnits: Double = 11.0,
    val currentFuelPercent: Int = 65,
    val cityName: String = "Bengaluru",
    val fuelPricePerUnit: Double = 102.92,
    val autoAcceptEnabled: Boolean = false,
    val autoAcceptMinNetPayInr: Double = 45.0,
    val autoAcceptMaxKm: Double = 6.0,
    val sosContactName: String = "Emergency 112",
    val sosContactPhone: String = "112",
    val selectedPackagesCsv: String = RiderAppsCatalog.defaultSelectedPackages.joinToString(","),
    val customAppsSerialized: String = "",
    val darkThemeEnabled: Boolean = false,
    val homeLabel: String = "",
    val homeLat: Double = 0.0,
    val homeLon: Double = 0.0,
    val homeGeofenceEnabled: Boolean = false,
    val geofenceConsentAccepted: Boolean = false,
    val automationConsentAccepted: Boolean = false,
    val assistantName: String = "Rider Bol",
    val wakeWordEnabled: Boolean = true,
    val odometerKm: Double = 12450.0,
    val lastServiceOdometerKm: Double = 10200.0,
    val serviceIntervalKm: Int = 3000,
    val evBatteryHealthPercent: Int = 96,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "inspector_logs")
data class InspectorLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long = System.currentTimeMillis(),
    val sourceType: String, // "NOTIFICATION" or "ACCESSIBILITY"
    val packageName: String,
    val appLabel: String,
    val title: String,
    val bodyText: String,
    val actionLabels: String,
    val viewHierarchy: String
)

enum class OrderStatus(val label: String) {
    INCOMING("Incoming"),
    ACCEPTED("Accepted"),
    PICKED_UP("Picked Up"),
    DELIVERED("Delivered"),
    DECLINED("Declined");

    companion object {
        fun fromName(name: String): OrderStatus =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: INCOMING
    }
}

@Entity(tableName = "order_records")
data class OrderRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val platformName: String,
    val packageName: String,
    val restaurantName: String,
    val pickupArea: String,
    val dropArea: String,
    val distanceKm: Double,
    val estimatedMinutes: Int,
    val trafficLevel: String, // "Light", "Moderate", "Heavy"
    val restaurantsOnRoute: String,
    val grossPayInr: Double,
    val fuelCostInr: Double,
    val netPayInr: Double,
    val competingRidersCount: Int,
    val status: String = OrderStatus.INCOMING.name,
    val isSimulatedSample: Boolean = false,
    val customerLastMessage: String = "",
    val pickupLat: Double = 0.0,
    val pickupLon: Double = 0.0,
    val dropLat: Double = 0.0,
    val dropLon: Double = 0.0,
    val createdAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null
)
