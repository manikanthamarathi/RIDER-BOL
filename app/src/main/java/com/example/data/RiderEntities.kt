package com.example.data

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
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
    val voiceMatchEnabled: Boolean = true,
    val roadNoiseSuppressionLevel: Int = 2, // 1 = Balanced, 2 = Street/Traffic, 3 = Highway/Wind
    val calibratedVoiceFloorRms: Double = 460.0,
    val calibratedVoiceZcrMin: Double = 0.03,
    val calibratedVoiceZcrMax: Double = 0.34,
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

/**
 * Normalized offline order details entity storing Blinkit/Zomato/Swiggy/Zepto store address,
 * item count, COD flag, split pickup/drop km, and accept-gesture metadata for full offline access.
 */
@Entity(
    tableName = "delivery_order_details",
    foreignKeys = [
        ForeignKey(
            entity = OrderRecordEntity::class,
            parentColumns = ["id"],
            childColumns = ["orderId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["orderId"], unique = true)]
)
data class DeliveryOrderDetailsEntity(
    @PrimaryKey(autoGenerate = true) val detailId: Long = 0,
    val orderId: Long,
    val externalOrderRef: String = "",
    val storeName: String = "",
    val storePickupAddress: String = "",
    val storeLandmark: String = "",
    val itemSummary: String = "",
    val itemCount: Int = 0,
    val isCashOnDelivery: Boolean = false,
    val codAmountInr: Double = 0.0,
    val pickupDistanceKm: Double = 0.0,
    val dropDistanceKm: Double = 0.0,
    val isSlideToAccept: Boolean = false,
    val acceptButtonLabel: String = "",
    val aiConfidence: Float = 0f,
    val offlineNotes: String = "",
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * Privacy-safe offline customer info entity storing masked alias, drop locality/landmark,
 * delivery instructions, and communication preferences (never stores unmasked PII/phones/OTPs).
 */
@Entity(
    tableName = "delivery_customer_info",
    foreignKeys = [
        ForeignKey(
            entity = OrderRecordEntity::class,
            parentColumns = ["id"],
            childColumns = ["orderId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["orderId"], unique = true)]
)
data class DeliveryCustomerInfoEntity(
    @PrimaryKey(autoGenerate = true) val customerInfoId: Long = 0,
    val orderId: Long,
    val maskedCustomerAlias: String = "Customer",
    val dropLocality: String = "",
    val dropLandmark: String = "",
    val dropInstructions: String = "",
    val preferredLanguage: String = "en",
    val hasMaskedCallSupport: Boolean = true,
    val lastCustomerMessage: String = "",
    val updatedAt: Long = System.currentTimeMillis()
)

/**
 * Append-only delivery status audit & offline sync timeline for every order transition
 * (INCOMING -> ACCEPTED -> PICKED_UP -> DELIVERED / DECLINED).
 */
@Entity(
    tableName = "delivery_status_history",
    foreignKeys = [
        ForeignKey(
            entity = OrderRecordEntity::class,
            parentColumns = ["id"],
            childColumns = ["orderId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["orderId"]), Index(value = ["recordedAt"])]
)
data class DeliveryStatusHistoryEntity(
    @PrimaryKey(autoGenerate = true) val statusEntryId: Long = 0,
    val orderId: Long,
    val status: String,
    val screenType: String = "",
    val source: String = "LOCAL", // "ACCESSIBILITY", "VOICE", "AI", "MANUAL", "OFFLINE_QUEUE"
    val note: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val syncedToCloud: Boolean = false,
    val recordedAt: Long = System.currentTimeMillis()
)

/**
 * Relational Room projection joining an [OrderRecordEntity] with its offline
 * [DeliveryOrderDetailsEntity], [DeliveryCustomerInfoEntity], and [DeliveryStatusHistoryEntity] list.
 */
data class OrderWithFullDetails(
    @Embedded val order: OrderRecordEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "orderId"
    )
    val details: DeliveryOrderDetailsEntity? = null,
    @Relation(
        parentColumn = "id",
        entityColumn = "orderId"
    )
    val customerInfo: DeliveryCustomerInfoEntity? = null,
    @Relation(
        parentColumn = "id",
        entityColumn = "orderId"
    )
    val statusHistory: List<DeliveryStatusHistoryEntity> = emptyList()
)
