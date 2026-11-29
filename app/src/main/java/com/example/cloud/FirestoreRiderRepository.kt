package com.example.cloud

import android.content.Context
import androidx.annotation.Keep
import com.example.R
import com.example.data.OrderRecordEntity
import com.example.data.OrderStatus
import com.example.data.RiderProfileEntity
import com.example.orderbrief.ShiftLedgerReport
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.ServerTimestamp
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

@Keep
@IgnoreExtraProperties
data class CloudRiderProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val cityName: String = "Bengaluru",
    val languageCode: String = "kn",
    val assistantName: String = "Rider Bol",
    val vehicleMode: String = "BIKE",
    val fuelType: String = "PETROL",
    val mileageKmPerUnit: Double = 48.0,
    val currentFuelPercent: Int = 65,
    val selectedPackagesCsv: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudOrderRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val platformName: String = "",
    val packageName: String = "",
    val restaurantName: String = "",
    val pickupArea: String = "",
    val dropArea: String = "",
    val distanceKm: Double = 0.0,
    val estimatedMinutes: Int = 0,
    val trafficLevel: String = "Moderate",
    val grossPayInr: Double = 0.0,
    val fuelCostInr: Double = 0.0,
    val netPayInr: Double = 0.0,
    val competingRidersCount: Int = 0,
    val status: String = OrderStatus.INCOMING.name,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudShiftReport(
    @DocumentId val id: String = "",
    val userId: String = "",
    val deliveriesDone: Int = 0,
    val declinedCount: Int = 0,
    val totalDistanceKm: Double = 0.0,
    val totalGrossInr: Double = 0.0,
    val totalFuelCostInr: Double = 0.0,
    val totalNetProfitInr: Double = 0.0,
    val totalLossInr: Double = 0.0,
    val remainingFuelPercent: Int = 0,
    val remainingRangeKm: Int = 0,
    val appBreakdownSummary: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class CloudChatTurn(
    @DocumentId val id: String = "",
    val userId: String = "",
    val role: String = "user",
    val text: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

/**
 * Named-database Cloud Firestore repository for authenticated Rider Bol partners.
 * - Always binds to `R.string.firestore_database_id`.
 * - Strictly scoped under `/users/{uid}` and its subcollections (`orders`, `shiftReports`, `chatTurns`).
 * - Writes `FieldValue.serverTimestamp()`, enforces schema bounds, logs structured errors via
 *   [handleFirestoreError], and never triggers unauthenticated reads/writes.
 */
class FirestoreRiderRepository(private val db: FirebaseFirestore) {

    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    fun currentUserIdOrNull(): String? = auth.currentUser?.uid?.takeIf { it.isNotBlank() }

    fun observeShiftReports(): Flow<List<CloudShiftReport>> = flow {
        val uid = currentUserIdOrNull()
        if (uid == null) {
            emit(emptyList())
            return@flow
        }
        val path = "users/$uid/shiftReports"
        emitAll(
            db.collection("users").document(uid).collection("shiftReports")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(20)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CloudShiftReport::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun syncRiderProfile(profile: RiderProfileEntity): Result<Unit> {
        val uid = currentUserIdOrNull() ?: return Result.failure(IllegalStateException("Not signed in"))
        val docRef = db.collection("users").document(uid)
        val path = docRef.path
        return try {
            val safeName = profile.name.trim().ifBlank {
                auth.currentUser?.displayName?.trim().orEmpty().ifBlank { "Rider Partner" }
            }.take(80)
            val safeCity = profile.cityName.trim().ifBlank { "Bengaluru" }.take(80)
            val safeLang = profile.languageCode.trim().ifBlank { "kn" }.take(16)
            val safeAssistant = profile.assistantName.trim().ifBlank { "Rider Bol" }.take(32)
            val safeVehicle = profile.vehicleMode.takeIf { it in setOf("BIKE", "SCOOTER", "EV_SCOOTER", "CYCLE") } ?: "BIKE"
            val safeFuel = profile.fuelType.takeIf { it in setOf("PETROL", "ELECTRIC", "CNG", "NONE") } ?: "PETROL"
            val safeMileage = profile.mileageKmPerUnit.coerceIn(0.0, 500.0)
            val safeFuelPct = profile.currentFuelPercent.coerceIn(0, 100)
            val safePackages = profile.selectedPackagesCsv.take(1200)

            val existingSnap = docRef.get().await()
            if (existingSnap.exists()) {
                docRef.update(
                    mapOf(
                        "displayName" to safeName,
                        "cityName" to safeCity,
                        "languageCode" to safeLang,
                        "assistantName" to safeAssistant,
                        "vehicleMode" to safeVehicle,
                        "fuelType" to safeFuel,
                        "mileageKmPerUnit" to safeMileage,
                        "currentFuelPercent" to safeFuelPct,
                        "selectedPackagesCsv" to safePackages,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "displayName" to safeName,
                        "cityName" to safeCity,
                        "languageCode" to safeLang,
                        "assistantName" to safeAssistant,
                        "vehicleMode" to safeVehicle,
                        "fuelType" to safeFuel,
                        "mileageKmPerUnit" to safeMileage,
                        "currentFuelPercent" to safeFuelPct,
                        "selectedPackagesCsv" to safePackages,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun syncOrderRecord(order: OrderRecordEntity, statusOverride: OrderStatus? = null): Result<Unit> {
        val uid = currentUserIdOrNull() ?: return Result.failure(IllegalStateException("Not signed in"))
        val docId = "order_${order.id.coerceAtLeast(1L)}"
        val docRef = db.collection("users").document(uid).collection("orders").document(docId)
        val path = docRef.path
        return try {
            val safeStatus = (statusOverride ?: OrderStatus.fromName(order.status)).name
            val safeTraffic = order.trafficLevel.takeIf { it in setOf("Light", "Moderate", "Heavy") } ?: "Moderate"
            val existingSnap = docRef.get().await()
            if (existingSnap.exists()) {
                val existingStatus = existingSnap.getString("status").orEmpty()
                if (existingStatus == OrderStatus.DELIVERED.name || existingStatus == OrderStatus.DECLINED.name) {
                    return Result.success(Unit)
                }
                docRef.update(
                    mapOf(
                        "status" to safeStatus,
                        "distanceKm" to order.distanceKm.coerceIn(0.0, 500.0),
                        "estimatedMinutes" to order.estimatedMinutes.coerceIn(0, 600),
                        "trafficLevel" to safeTraffic,
                        "fuelCostInr" to order.fuelCostInr.coerceIn(0.0, 25000.0),
                        "netPayInr" to order.netPayInr.coerceIn(-25000.0, 100000.0),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "platformName" to order.platformName.trim().ifBlank { "Delivery App" }.take(64),
                        "packageName" to order.packageName.trim().take(128),
                        "restaurantName" to order.restaurantName.trim().ifBlank { "Pickup Store" }.take(120),
                        "pickupArea" to order.pickupArea.trim().take(160),
                        "dropArea" to order.dropArea.trim().take(160),
                        "distanceKm" to order.distanceKm.coerceIn(0.0, 500.0),
                        "estimatedMinutes" to order.estimatedMinutes.coerceIn(0, 600),
                        "trafficLevel" to safeTraffic,
                        "grossPayInr" to order.grossPayInr.coerceIn(0.0, 100000.0),
                        "fuelCostInr" to order.fuelCostInr.coerceIn(0.0, 25000.0),
                        "netPayInr" to order.netPayInr.coerceIn(-25000.0, 100000.0),
                        "competingRidersCount" to order.competingRidersCount.coerceIn(0, 500),
                        "status" to safeStatus,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun saveClosedShiftReport(
        report: ShiftLedgerReport,
        remainingFuelPercent: Int,
        remainingRangeKm: Int,
        appBreakdownSummary: String
    ): Result<String> {
        var path = "users/${currentUserIdOrNull() ?: "unauthenticated"}/shiftReports"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("shiftReports").document()
            path = docRef.path
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "deliveriesDone" to report.deliveriesDone.coerceIn(0, 1000),
                    "declinedCount" to report.declinedCount.coerceIn(0, 1000),
                    "totalDistanceKm" to report.totalDistanceKm.coerceIn(0.0, 5000.0),
                    "totalGrossInr" to report.totalGrossInr.coerceIn(0.0, 500000.0),
                    "totalFuelCostInr" to report.totalFuelCostInr.coerceIn(0.0, 100000.0),
                    "totalNetProfitInr" to report.netAfterLossesInr.coerceIn(-100000.0, 500000.0),
                    "totalLossInr" to report.totalLossInr.coerceIn(0.0, 100000.0),
                    "remainingFuelPercent" to remainingFuelPercent.coerceIn(0, 100),
                    "remainingRangeKm" to remainingRangeKm.coerceIn(0, 2000),
                    "appBreakdownSummary" to appBreakdownSummary.trim().take(2000),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun appendChatTurn(isUser: Boolean, text: String): Result<Unit> {
        val uid = currentUserIdOrNull() ?: return Result.failure(IllegalStateException("Not signed in"))
        val cleanText = text.trim().take(2000)
        if (cleanText.isBlank()) return Result.success(Unit)
        val docRef = db.collection("users").document(uid).collection("chatTurns").document()
        val path = docRef.path
        return try {
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "role" to if (isUser) "user" else "model",
                    "text" to cleanText,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }
}
