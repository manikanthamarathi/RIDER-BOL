package com.example.data

import com.example.core.FuelType
import com.example.core.RiderAppOption
import com.example.core.VehicleEconomics
import com.example.core.VehicleMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

data class DailyEarningsSummary(
    val completedCount: Int,
    val declinedCount: Int,
    val totalGrossInr: Double,
    val totalFuelInr: Double,
    val totalNetInr: Double,
    val totalDistanceKm: Double,
    val totalMinutes: Int
) {
    val netPerKm: Double
        get() = if (totalDistanceKm > 0.0) totalNetInr / totalDistanceKm else 0.0

    val netPerHour: Double
        get() = if (totalMinutes > 0) (totalNetInr / totalMinutes) * 60.0 else 0.0

    val acceptanceRatePercent: Int
        get() {
            val decided = completedCount + declinedCount
            return if (decided > 0) ((completedCount * 100.0) / decided).roundToInt() else 100
        }
}

class RiderRepository(private val database: RiderDatabase) {

    private val profileDao = database.profileDao()
    private val logDao = database.inspectorLogDao()
    private val orderDao = database.orderRecordDao()
    private val orderDetailsDao = database.orderDetailsDao()
    private val customerInfoDao = database.customerInfoDao()
    private val statusHistoryDao = database.deliveryStatusHistoryDao()

    val profileFlow: Flow<RiderProfileEntity> = profileDao.observeProfile().map { entity ->
        entity ?: RiderProfileEntity()
    }

    val inspectorLogsFlow: Flow<List<InspectorLogEntity>> = logDao.observeLogs()

    val activeOrderFlow: Flow<OrderRecordEntity?> = orderDao.observeActiveOrder()

    val activeOrderWithDetailsFlow: Flow<OrderWithFullDetails?> = orderDao.observeActiveOrderWithDetails()

    val allOrdersFlow: Flow<List<OrderRecordEntity>> = orderDao.observeOrders()

    val allOrdersWithDetailsFlow: Flow<List<OrderWithFullDetails>> = orderDao.observeOrdersWithDetails()

    fun observeOrderStatusHistory(orderId: Long): Flow<List<DeliveryStatusHistoryEntity>> =
        statusHistoryDao.observeStatusHistory(orderId)

    fun observeTodayEarnings(): Flow<DailyEarningsSummary> {
        val startOfDay = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        return orderDao.observeOrdersSince(startOfDay).map { orders ->
            val delivered = orders.filter { it.status == OrderStatus.DELIVERED.name }
            val declined = orders.count { it.status == OrderStatus.DECLINED.name }
            DailyEarningsSummary(
                completedCount = delivered.size,
                declinedCount = declined,
                totalGrossInr = delivered.sumOf { it.grossPayInr },
                totalFuelInr = delivered.sumOf { it.fuelCostInr },
                totalNetInr = delivered.sumOf { it.netPayInr },
                totalDistanceKm = delivered.sumOf { it.distanceKm },
                totalMinutes = delivered.sumOf { it.estimatedMinutes }
            )
        }
    }

    suspend fun ensureDefaultProfile(): RiderProfileEntity {
        val existing = profileDao.getProfileOnce()
        if (existing != null) return existing
        val defaultProfile = RiderProfileEntity()
        profileDao.upsertProfile(defaultProfile)
        return defaultProfile
    }

    suspend fun saveProfile(profile: RiderProfileEntity) {
        val mode = VehicleMode.fromName(profile.vehicleMode)
        val coercedFuel = mode.coerceFuel(FuelType.fromName(profile.fuelType))
        profileDao.upsertProfile(
            profile.copy(
                id = 1,
                fuelType = coercedFuel.name,
                mileageKmPerUnit = coercedFuel.clampMileage(profile.mileageKmPerUnit),
                tankCapacityUnits = coercedFuel.clampTank(profile.tankCapacityUnits),
                currentFuelPercent = profile.currentFuelPercent.coerceIn(0, 100),
                fuelPricePerUnit = profile.fuelPricePerUnit.coerceIn(1.0, 500.0),
                roadNoiseSuppressionLevel = profile.roadNoiseSuppressionLevel.coerceIn(1, 3),
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun insertInspectorLog(log: InspectorLogEntity) {
        // Never persist raw customer phone numbers, OTPs, names, or addresses in Room.
        logDao.insertLog(
            log.copy(
                title = sanitizePersonalInfo(log.title),
                bodyText = sanitizePersonalInfo(log.bodyText),
                actionLabels = sanitizePersonalInfo(log.actionLabels),
                viewHierarchy = sanitizePersonalInfo(log.viewHierarchy)
            )
        )
    }

    suspend fun clearInspectorLogs() {
        logDao.clearAllLogs()
    }

    suspend fun insertOrder(order: OrderRecordEntity): Long {
        return saveOrderWithFullDetails(order = order)
    }

    /**
     * Atomically stores an order alongside its offline [DeliveryOrderDetailsEntity],
     * privacy-masked [DeliveryCustomerInfoEntity], and initial [DeliveryStatusHistoryEntity] entry
     * so riders always have full local access even without mobile signal.
     */
    suspend fun saveOrderWithFullDetails(
        order: OrderRecordEntity,
        details: DeliveryOrderDetailsEntity? = null,
        customerInfo: DeliveryCustomerInfoEntity? = null,
        source: String = "LOCAL",
        screenType: String = "",
        statusNote: String = ""
    ): Long {
        val sanitizedOrder = order.copy(
            dropArea = sanitizePersonalInfo(order.dropArea),
            customerLastMessage = sanitizePersonalInfo(order.customerLastMessage)
        )
        val orderId = orderDao.insertOrder(sanitizedOrder)

        val resolvedDetails = (details ?: DeliveryOrderDetailsEntity(
            orderId = orderId,
            storeName = sanitizedOrder.restaurantName,
            storePickupAddress = sanitizedOrder.pickupArea,
            offlineNotes = sanitizedOrder.restaurantsOnRoute
        )).copy(
            orderId = orderId,
            storeName = sanitizePersonalInfo(details?.storeName ?: sanitizedOrder.restaurantName),
            storePickupAddress = sanitizePersonalInfo(details?.storePickupAddress ?: sanitizedOrder.pickupArea),
            storeLandmark = sanitizePersonalInfo(details?.storeLandmark.orEmpty()),
            itemSummary = sanitizePersonalInfo(details?.itemSummary.orEmpty()),
            offlineNotes = sanitizePersonalInfo(details?.offlineNotes ?: sanitizedOrder.restaurantsOnRoute),
            updatedAt = System.currentTimeMillis()
        )
        orderDetailsDao.upsertDetails(resolvedDetails)

        val resolvedCustomer = (customerInfo ?: DeliveryCustomerInfoEntity(
            orderId = orderId,
            dropLocality = sanitizedOrder.dropArea,
            lastCustomerMessage = sanitizedOrder.customerLastMessage
        )).copy(
            orderId = orderId,
            maskedCustomerAlias = sanitizePersonalInfo(customerInfo?.maskedCustomerAlias ?: "Customer")
                .ifBlank { "Customer" },
            dropLocality = sanitizePersonalInfo(customerInfo?.dropLocality ?: sanitizedOrder.dropArea),
            dropLandmark = sanitizePersonalInfo(customerInfo?.dropLandmark.orEmpty()),
            dropInstructions = sanitizePersonalInfo(customerInfo?.dropInstructions.orEmpty()),
            lastCustomerMessage = sanitizePersonalInfo(customerInfo?.lastCustomerMessage ?: sanitizedOrder.customerLastMessage),
            updatedAt = System.currentTimeMillis()
        )
        customerInfoDao.upsertCustomerInfo(resolvedCustomer)

        statusHistoryDao.insertStatusEntry(
            DeliveryStatusHistoryEntity(
                orderId = orderId,
                status = sanitizedOrder.status,
                screenType = screenType,
                source = source,
                note = statusNote.ifBlank { "${sanitizedOrder.platformName} order saved offline" },
                latitude = sanitizedOrder.pickupLat,
                longitude = sanitizedOrder.pickupLon,
                syncedToCloud = false
            )
        )
        return orderId
    }

    suspend fun getOrderWithDetails(orderId: Long): OrderWithFullDetails? =
        orderDao.getOrderWithDetailsById(orderId)

    suspend fun upsertOrderDetails(details: DeliveryOrderDetailsEntity) {
        orderDetailsDao.upsertDetails(
            details.copy(
                storeName = sanitizePersonalInfo(details.storeName),
                storePickupAddress = sanitizePersonalInfo(details.storePickupAddress),
                storeLandmark = sanitizePersonalInfo(details.storeLandmark),
                itemSummary = sanitizePersonalInfo(details.itemSummary),
                offlineNotes = sanitizePersonalInfo(details.offlineNotes),
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun upsertCustomerInfo(info: DeliveryCustomerInfoEntity) {
        customerInfoDao.upsertCustomerInfo(
            info.copy(
                maskedCustomerAlias = sanitizePersonalInfo(info.maskedCustomerAlias).ifBlank { "Customer" },
                dropLocality = sanitizePersonalInfo(info.dropLocality),
                dropLandmark = sanitizePersonalInfo(info.dropLandmark),
                dropInstructions = sanitizePersonalInfo(info.dropInstructions),
                lastCustomerMessage = sanitizePersonalInfo(info.lastCustomerMessage),
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun updateOrder(order: OrderRecordEntity) {
        orderDao.updateOrder(
            order.copy(
                dropArea = sanitizePersonalInfo(order.dropArea),
                customerLastMessage = sanitizePersonalInfo(order.customerLastMessage)
            )
        )
    }

    suspend fun updateOrderStatus(
        orderId: Long,
        status: OrderStatus,
        source: String = "LOCAL",
        note: String = "",
        latitude: Double = 0.0,
        longitude: Double = 0.0
    ) {
        val completedAt = if (status == OrderStatus.DELIVERED || status == OrderStatus.DECLINED) {
            System.currentTimeMillis()
        } else {
            null
        }
        orderDao.updateOrderStatus(orderId, status.name, completedAt)
        statusHistoryDao.insertStatusEntry(
            DeliveryStatusHistoryEntity(
                orderId = orderId,
                status = status.name,
                source = source,
                note = note.ifBlank { "Status changed to ${status.label}" },
                latitude = latitude,
                longitude = longitude,
                syncedToCloud = false
            )
        )
    }

    suspend fun updateCustomerMessage(orderId: Long, message: String) {
        val safe = sanitizePersonalInfo(message)
        orderDao.updateCustomerMessage(orderId, safe)
        val existingCustomer = customerInfoDao.getCustomerInfoForOrder(orderId)
        if (existingCustomer != null) {
            customerInfoDao.updateLastCustomerMessage(orderId, safe, System.currentTimeMillis())
        } else {
            val order = orderDao.getOrderById(orderId)
            if (order != null) {
                customerInfoDao.upsertCustomerInfo(
                    DeliveryCustomerInfoEntity(
                        orderId = orderId,
                        dropLocality = sanitizePersonalInfo(order.dropArea),
                        lastCustomerMessage = safe
                    )
                )
            }
        }
    }

    suspend fun getUnsyncedStatusEntries(): List<DeliveryStatusHistoryEntity> =
        statusHistoryDao.getUnsyncedStatusEntries()

    suspend fun markStatusEntrySynced(entryId: Long) =
        statusHistoryDao.markEntrySynced(entryId)

    suspend fun buildSanitizedInspectorExport(): String {
        val logs = logDao.getAllLogsOnce()
        if (logs.isEmpty()) {
            return "Rider Bol Inspector Log\nNo events recorded yet."
        }
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val sb = StringBuilder()
        sb.appendLine("=== RIDER BOL INSPECTOR LOG (SANITIZED) ===")
        sb.appendLine("Entries: ${logs.size}")
        sb.appendLine("Note: Phone numbers, OTPs, customer names, and street/pincode addresses are auto-masked. Please still double-check before sharing.")
        sb.appendLine()
        logs.forEach { log ->
            sb.appendLine("[${sdf.format(Date(log.timestamp))}] [${log.sourceType}] ${log.appLabel} (${log.packageName})")
            if (log.title.isNotBlank()) sb.appendLine("  Title: ${sanitizePersonalInfo(log.title)}")
            if (log.bodyText.isNotBlank()) sb.appendLine("  Body: ${sanitizePersonalInfo(log.bodyText)}")
            if (log.actionLabels.isNotBlank()) sb.appendLine("  Actions: ${sanitizePersonalInfo(log.actionLabels)}")
            if (log.viewHierarchy.isNotBlank()) sb.appendLine("  Tree: ${sanitizePersonalInfo(log.viewHierarchy)}")
            sb.appendLine("---")
        }
        return sb.toString()
    }

    suspend fun buildAdapterRulesDraftJson(): String {
        val logs = logDao.getAllLogsOnce()
        return buildRulesDraftFromLogs(logs)
    }

    companion object {
        private val phoneRegex = Regex("(\\+91[\\s-]?)?\\b[6-9]\\d{9}\\b")
        private val otpRegex = Regex("\\b(OTP|otp|code|pin|verification)[:\\s#-]*\\d{4,6}\\b", RegexOption.IGNORE_CASE)
        private val nameFieldRegex = Regex(
            "(?:customer|deliver\\s+to|recipient|ordered\\s+by|name)\\s*[:\\-]\\s*[A-Za-z][A-Za-z .]{1,32}",
            RegexOption.IGNORE_CASE
        )
        private val addressLineRegex = Regex(
            "(?:flat|apt|apartment|house|door|floor|plot|no\\.?|#)\\s*[^,\\n]{2,40}",
            RegexOption.IGNORE_CASE
        )
        private val pincodeRegex = Regex("\\b[1-9]\\d{5}\\b")

        fun sanitizePersonalInfo(raw: String): String {
            return raw
                .replace(phoneRegex, "[REDACTED_PHONE]")
                .replace(otpRegex, "[REDACTED_OTP]")
                .replace(nameFieldRegex, "[REDACTED_NAME]")
                .replace(addressLineRegex, "[REDACTED_ADDRESS]")
                .replace(pincodeRegex, "[REDACTED_PIN]")
        }

        fun buildRulesDraftFromLogs(logs: List<InspectorLogEntity>): String {
            val firstPkg = logs.firstOrNull()?.packageName.orEmpty()
            val firstLabel = logs.firstOrNull()?.appLabel.orEmpty().ifBlank { "Custom Rider App" }
            val screenClasses = logs.filter { it.sourceType == "ACCESSIBILITY" }
                .map { it.title }
                .filter { it.isNotBlank() }
                .distinct()
                .take(12)
            val allButtons = logs.flatMap { it.actionLabels.split("|") }
                .map { sanitizePersonalInfo(it).trim() }
                .filter { it.isNotBlank() }
                .distinct()
            val viewIdRegex = Regex("#([A-Za-z0-9_]+)")
            val extractedViewIds = logs.flatMap { log ->
                viewIdRegex.findAll(log.viewHierarchy).map { it.groupValues[1] }.toList()
            }.distinct().take(20)

            fun matchingLabels(vararg hints: String): JSONArray {
                val arr = JSONArray()
                allButtons.filter { btn ->
                    hints.any { hint -> btn.contains(hint, ignoreCase = true) }
                }.forEach { arr.put(it) }
                return arr
            }

            fun actionEntry(vararg hints: String): JSONObject = JSONObject().apply {
                put("labels", matchingLabels(*hints))
                put("viewIds", JSONArray())
            }

            val root = JSONObject().apply {
                put("appId", firstLabel.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_'))
                put("displayName", firstLabel)
                put("status", if (logs.isEmpty()) "needs_inspector_log" else "draft_from_inspector")
                put("verified", false)
                put("packageName", firstPkg)
                put("notes", "Draft generated from ${logs.size} sanitized Inspector log entries. Review and verify viewIds before shipping.")
                put("notificationPatterns", JSONArray().apply {
                    logs.filter { it.sourceType == "NOTIFICATION" }
                        .map { sanitizePersonalInfo(it.title) }
                        .filter { it.isNotBlank() }
                        .distinct()
                        .take(8)
                        .forEach { put(it) }
                })
                put("screenClassNames", JSONArray(screenClasses))
                put("discoveredViewIds", JSONArray(extractedViewIds))
                put("actions", JSONObject().apply {
                    put("accept", actionEntry("accept", "confirm", "take", "slide"))
                    put("decline", actionEntry("decline", "reject", "skip", "deny"))
                    put("picked_up", actionEntry("pick", "collected", "start delivery"))
                    put("delivered", actionEntry("deliver", "complete", "drop"))
                    put("call_customer", actionEntry("call", "dial", "phone"))
                    put("chat_customer", actionEntry("chat", "message"))
                    put("send_chat", actionEntry("send", "reply"))
                })
            }
            return root.toString(2)
        }

        fun calculateFuelCost(distanceKm: Double, profile: RiderProfileEntity): Double {
            return VehicleEconomics.calculateFuelCostInr(
                distanceKm = distanceKm,
                mileageKmPerUnit = profile.mileageKmPerUnit,
                fuelPricePerUnit = profile.fuelPricePerUnit
            )
        }

        fun parseSelectedPackages(csv: String): Set<String> =
            csv.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()

        fun parseCustomApps(serialized: String): List<RiderAppOption> {
            if (serialized.isBlank()) return emptyList()
            return serialized.split(";").mapNotNull { entry ->
                val parts = entry.split("|")
                if (parts.size >= 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                    RiderAppOption(
                        id = "custom_${parts[1]}",
                        name = parts[0].trim(),
                        packageName = parts[1].trim(),
                        category = parts.getOrNull(2)?.ifBlank { "Custom" } ?: "Custom",
                        isBuiltIn = false,
                        needsInspectorLog = false
                    )
                } else null
            }
        }

        fun serializeCustomApps(apps: List<RiderAppOption>): String =
            apps.joinToString(";") { "${it.name.replace("|", "").replace(";", "")}|${it.packageName.replace("|", "").replace(";", "")}|${it.category}" }
    }
}
