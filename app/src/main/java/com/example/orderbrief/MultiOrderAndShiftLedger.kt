package com.example.orderbrief

import com.example.core.FuelType
import com.example.core.RiderLanguage
import com.example.core.VehicleEconomics
import com.example.core.VehicleMode
import com.example.data.OrderRecordEntity
import com.example.data.OrderStatus
import com.example.data.RiderProfileEntity
import com.example.earnings.RideProfitCalculator
import kotlin.math.abs
import kotlin.math.roundToInt

enum class OrderRankingStrategy(val label: String) {
    HIGH_PAY_SHORT_DIST("High Pay · Short"),
    BEST_PROFIT("Best Profit"),
    NEAREST("Nearest"),
    FARTHEST("Farthest"),
    LINEAR("Linear Route")
}

enum class FuelWarningLevel(val label: String) {
    SAFE("Fuel OK"),
    TIGHT_REFUEL_AFTER("Refuel After"),
    INSUFFICIENT_RANGE("Low Fuel Warning")
}

data class PreAcceptFuelWarning(
    val level: FuelWarningLevel,
    val remainingRangeKm: Double,
    val requiredRangeWithBufferKm: Double,
    val headline: String,
    val spokenWarning: String
)

data class RankedOrderOffer(
    val rank: Int,
    val order: OrderRecordEntity,
    val netProfitInr: Double,
    val netPerKmInr: Double,
    val fuelWarning: PreAcceptFuelWarning
)

data class ShiftLossEntry(
    val id: Long = System.currentTimeMillis(),
    val platformName: String,
    val reason: String,
    val amountInr: Double,
    val isWrongFill: Boolean
)

/**
 * Per-delivery-app breakdown shown when the rider closes their shift
 * (e.g., Zomato vs Swiggy vs Blinkit vs Zepto vs LoadShare).
 */
data class AppShiftBreakdown(
    val platformName: String,
    val ordersCount: Int,
    val totalDistanceKm: Double,
    val totalGrossInr: Double,
    val totalFuelCostInr: Double,
    val totalNetProfitInr: Double
) {
    val netPerKmInr: Double
        get() = if (totalDistanceKm > 0.0) totalNetProfitInr / totalDistanceKm else 0.0
}

data class ShiftLedgerReport(
    val deliveriesDone: Int,
    val declinedCount: Int,
    val totalGrossInr: Double,
    val totalFuelCostInr: Double,
    val totalNetProfitInr: Double,
    val totalLossInr: Double,
    val netAfterLossesInr: Double,
    val wrongFillsCount: Int,
    val totalDistanceKm: Double,
    val perAppBreakdowns: List<AppShiftBreakdown> = emptyList(),
    val remainingFuelPercent: Int = 0,
    val remainingRangeKm: Int = 0
) {
    fun buildPerAppSummaryLine(): String {
        if (perAppBreakdowns.isEmpty()) return "No completed deliveries logged yet."
        return perAppBreakdowns.joinToString(" | ") { app ->
            "${app.platformName}: ${app.ordersCount} orders, ${String.format("%.1f", app.totalDistanceKm)} km, " +
                "fuel Rs ${app.totalFuelCostInr.roundToInt()}, net Rs ${app.totalNetProfitInr.roundToInt()}"
        }
    }

    fun buildSpokenSummary(language: RiderLanguage): String {
        val net = netAfterLossesInr.roundToInt()
        val fuel = totalFuelCostInr.roundToInt()
        val loss = totalLossInr.roundToInt()
        val km = String.format("%.1f", totalDistanceKm)
        val appDetails = if (perAppBreakdowns.isNotEmpty()) {
            perAppBreakdowns.joinToString(". ") { app ->
                "${app.platformName}: ${app.ordersCount} orders, ${String.format("%.1f", app.totalDistanceKm)} km, net ₹${app.totalNetProfitInr.roundToInt()}"
            }
        } else {
            ""
        }

        return when (language) {
            RiderLanguage.KANNADA ->
                "ಶಿಫ್ಟ್ ಮುಕ್ತಾಯ ವರದಿ: ಒಟ್ಟು $deliveriesDone ಆರ್ಡರ್‌ಗಳು, $km ಕಿಲೋಮೀಟರ್. " +
                    "ಪೆಟ್ರೋಲ್ ವೆಚ್ಚ $fuel ರೂಪಾಯಿ, ಉಳಿದ ಇಂಧನ $remainingFuelPercent ಶೇಕಡಾ (~$remainingRangeKm ಕಿಮೀ). " +
                    "ಒಟ್ಟು ನೆಟ್ ಲಾಭ $net ರೂಪಾಯಿ, ನಷ್ಟ $loss ರೂಪಾಯಿ." +
                    if (appDetails.isNotBlank()) " ಆ್ಯಪ್ ಪ್ರಕಾರ: $appDetails." else ""
            RiderLanguage.HINDI ->
                "शिफ्ट क्लोज रिपोर्ट: कुल $deliveriesDone ऑर्डर, $km किलोमीटर। " +
                    "फ्यूल खर्च $fuel रुपये, बचा फ्यूल $remainingFuelPercent प्रतिशत (~$remainingRangeKm किमी)। " +
                    "कुल नेट प्रॉफिट $net रुपये, नुकसान $loss रुपये।" +
                    if (appDetails.isNotBlank()) " ऐप के हिसाब से: $appDetails।" else ""
            RiderLanguage.TAMIL ->
                "ஷிப்ட் அறிக்கை: $deliveriesDone டெலிவரி, $km கிமீ. எரிபொருள் $fuel ரூபாய், மீதமுள்ள எரிபொருள் $remainingFuelPercent% (~$remainingRangeKm கிமீ). " +
                    "நிகர லாபம் $net ரூபாய், நஷ்டம் $loss ரூபாய்." +
                    if (appDetails.isNotBlank()) " ஆப் வாரியாக: $appDetails." else ""
            RiderLanguage.TELUGU ->
                "షిఫ్ట్ నివేదిక: $deliveriesDone డెలివరీలు, $km కిమీ. ఇంధనం $fuel రూపాయలు, మిగిలిన ఇంధనం $remainingFuelPercent% (~$remainingRangeKm కిమీ). " +
                    "నికర లాభం $net రూపాయలు, నష్టం $loss రూపాయలు." +
                    if (appDetails.isNotBlank()) " యాప్ వారీగా: $appDetails." else ""
            else ->
                "Shift closed: $deliveriesDone deliveries across $km km. Fuel cost ₹$fuel, fuel left $remainingFuelPercent% (~$remainingRangeKm km range). " +
                    "Total net profit ₹$net, loss ₹$loss." +
                    if (appDetails.isNotBlank()) " By app: $appDetails." else ""
        }
    }
}

/**
 * Multi-order queue ranker (`HIGH_PAY_SHORT_DIST`, `BEST_PROFIT`, `NEAREST`, `FARTHEST`, `LINEAR`),
 * pre-accept fuel range safety check, and end-of-shift per-app profit/fuel/loss ledger.
 */
object MultiOrderAndShiftLedger {

    private const val FUEL_SAFETY_BUFFER_MULTIPLIER = 1.35

    fun evaluatePreAcceptFuelWarning(
        orderDistanceKm: Double,
        profile: RiderProfileEntity,
        extraQueuedDistanceKm: Double = 0.0
    ): PreAcceptFuelWarning {
        val vehicleMode = VehicleMode.fromName(profile.vehicleMode)
        val fuelType = FuelType.fromName(profile.fuelType)

        if (vehicleMode == VehicleMode.CYCLE || fuelType == FuelType.NONE) {
            return PreAcceptFuelWarning(
                level = FuelWarningLevel.SAFE,
                remainingRangeKm = 999.0,
                requiredRangeWithBufferKm = orderDistanceKm,
                headline = "Cycle mode · ₹0 fuel cost",
                spokenWarning = ""
            )
        }

        val remainingRange = VehicleEconomics.calculateRemainingRangeKm(
            tankCapacityUnits = profile.tankCapacityUnits,
            currentFuelPercent = profile.currentFuelPercent,
            mileageKmPerUnit = profile.mileageKmPerUnit
        )
        val totalTripKm = (orderDistanceKm.coerceAtLeast(0.0) + extraQueuedDistanceKm.coerceAtLeast(0.0))
        val requiredWithBuffer = ((totalTripKm * FUEL_SAFETY_BUFFER_MULTIPLIER) * 10.0).roundToInt() / 10.0

        return when {
            remainingRange < requiredWithBuffer -> {
                val rem = remainingRange.roundToInt()
                val req = requiredWithBuffer.roundToInt()
                PreAcceptFuelWarning(
                    level = FuelWarningLevel.INSUFFICIENT_RANGE,
                    remainingRangeKm = remainingRange,
                    requiredRangeWithBufferKm = requiredWithBuffer,
                    headline = "Low fuel: ~$rem km left for ${String.format("%.1f", totalTripKm)} km trip",
                    spokenWarning = "Fuel warning! Only $rem kilometers range left, needs $req kilometers with buffer. Refuel before accepting."
                )
            }
            remainingRange - totalTripKm < 20.0 -> {
                val remAfter = (remainingRange - totalTripKm).coerceAtLeast(0.0).roundToInt()
                PreAcceptFuelWarning(
                    level = FuelWarningLevel.TIGHT_REFUEL_AFTER,
                    remainingRangeKm = remainingRange,
                    requiredRangeWithBufferKm = requiredWithBuffer,
                    headline = "Tight fuel: ~$remAfter km left after drop",
                    spokenWarning = "Fuel will drop to $remAfter kilometers after this trip. Plan a refuel soon."
                )
            }
            else -> {
                PreAcceptFuelWarning(
                    level = FuelWarningLevel.SAFE,
                    remainingRangeKm = remainingRange,
                    requiredRangeWithBufferKm = requiredWithBuffer,
                    headline = "Fuel OK (~${remainingRange.roundToInt()} km range)",
                    spokenWarning = ""
                )
            }
        }
    }

    fun rankOffers(
        offers: List<OrderRecordEntity>,
        strategy: OrderRankingStrategy,
        profile: RiderProfileEntity,
        maxDistanceFilterKm: Double? = null,
        minNetPayFilterInr: Double? = null
    ): List<RankedOrderOffer> {
        if (offers.isEmpty()) return emptyList()
        val vehicleMode = VehicleMode.fromName(profile.vehicleMode)
        val fuelType = FuelType.fromName(profile.fuelType)

        val enriched = offers.map { order ->
            val breakdown = RideProfitCalculator.calculate(
                grossPayInr = order.grossPayInr,
                distanceKm = order.distanceKm,
                vehicleMode = vehicleMode,
                fuelType = fuelType,
                mileageKmPerUnit = profile.mileageKmPerUnit,
                fuelPricePerUnit = profile.fuelPricePerUnit
            )
            val warning = evaluatePreAcceptFuelWarning(order.distanceKm, profile)
            Triple(order, breakdown, warning)
        }.let { all ->
            val filtered = all.filter { (order, breakdown, _) ->
                val distOk = maxDistanceFilterKm == null || order.distanceKm <= maxDistanceFilterKm
                val payOk = minNetPayFilterInr == null || breakdown.netProfitInr >= minNetPayFilterInr
                distOk && payOk
            }
            // If strict filter eliminates every item, return full list ranked so rider still sees closest matches
            filtered.ifEmpty { all }
        }

        val sorted = when (strategy) {
            OrderRankingStrategy.HIGH_PAY_SHORT_DIST ->
                enriched.sortedWith(
                    compareByDescending<Triple<OrderRecordEntity, com.example.earnings.RideProfitBreakdown, PreAcceptFuelWarning>> { (order, breakdown, _) ->
                        // Strongly rewards high payout with short distance
                        val distPenalty = (order.distanceKm.coerceAtLeast(0.5) + 0.8)
                        val shortBonus = if (order.distanceKm <= profile.autoAcceptMaxKm) 1.25 else 0.85
                        (breakdown.netProfitInr / distPenalty) * shortBonus
                    }.thenBy { it.first.distanceKm }.thenByDescending { it.second.netProfitInr }
                )
            OrderRankingStrategy.NEAREST ->
                enriched.sortedWith(compareBy<Triple<OrderRecordEntity, *, *>> { it.first.distanceKm }.thenByDescending { it.first.netPayInr })
            OrderRankingStrategy.FARTHEST ->
                enriched.sortedWith(compareByDescending<Triple<OrderRecordEntity, *, *>> { it.first.distanceKm }.thenByDescending { it.first.netPayInr })
            OrderRankingStrategy.LINEAR ->
                enriched.sortedWith(compareBy<Triple<OrderRecordEntity, *, *>> { it.first.estimatedMinutes }.thenBy { it.first.distanceKm }.thenBy { it.first.createdAt })
            OrderRankingStrategy.BEST_PROFIT ->
                enriched.sortedWith(
                    compareByDescending<Triple<OrderRecordEntity, com.example.earnings.RideProfitBreakdown, PreAcceptFuelWarning>> {
                        it.second.netPerKmInr
                    }.thenByDescending { it.second.netProfitInr }
                )
        }

        return sorted.mapIndexed { idx, (order, breakdown, warning) ->
            RankedOrderOffer(
                rank = idx + 1,
                order = order,
                netProfitInr = breakdown.netProfitInr,
                netPerKmInr = breakdown.netPerKmInr,
                fuelWarning = warning
            )
        }
    }

    fun buildShiftLedgerReport(
        orders: List<OrderRecordEntity>,
        lossEntries: List<ShiftLossEntry> = emptyList(),
        profile: RiderProfileEntity? = null
    ): ShiftLedgerReport {
        val delivered = orders.filter { OrderStatus.fromName(it.status) == OrderStatus.DELIVERED }
        val declined = orders.count { OrderStatus.fromName(it.status) == OrderStatus.DECLINED }

        val gross = delivered.sumOf { it.grossPayInr }
        val fuel = delivered.sumOf { it.fuelCostInr }
        val positiveNet = delivered.sumOf { it.netPayInr.coerceAtLeast(0.0) }
        val negativeRideLosses = delivered.filter { it.netPayInr < 0.0 }.sumOf { abs(it.netPayInr) }
        val loggedLosses = lossEntries.sumOf { it.amountInr.coerceAtLeast(0.0) }
        val totalLoss = negativeRideLosses + loggedLosses
        val wrongFills = lossEntries.count { it.isWrongFill }
        val distance = delivered.sumOf { it.distanceKm }

        val perApp = delivered
            .groupBy { it.platformName.trim().ifBlank { "Other App" } }
            .map { (platform, appOrders) ->
                AppShiftBreakdown(
                    platformName = platform,
                    ordersCount = appOrders.size,
                    totalDistanceKm = appOrders.sumOf { it.distanceKm },
                    totalGrossInr = appOrders.sumOf { it.grossPayInr },
                    totalFuelCostInr = appOrders.sumOf { it.fuelCostInr },
                    totalNetProfitInr = appOrders.sumOf { it.netPayInr }
                )
            }
            .sortedByDescending { it.totalNetProfitInr }

        val fuelPct = profile?.currentFuelPercent ?: 0
        val rangeKm = if (profile != null) {
            VehicleEconomics.calculateRemainingRangeKm(
                tankCapacityUnits = profile.tankCapacityUnits,
                currentFuelPercent = profile.currentFuelPercent,
                mileageKmPerUnit = profile.mileageKmPerUnit
            ).roundToInt()
        } else {
            0
        }

        return ShiftLedgerReport(
            deliveriesDone = delivered.size,
            declinedCount = declined,
            totalGrossInr = gross,
            totalFuelCostInr = fuel,
            totalNetProfitInr = positiveNet,
            totalLossInr = totalLoss,
            netAfterLossesInr = positiveNet - totalLoss,
            wrongFillsCount = wrongFills,
            totalDistanceKm = distance,
            perAppBreakdowns = perApp,
            remainingFuelPercent = fuelPct,
            remainingRangeKm = rangeKm
        )
    }
}
