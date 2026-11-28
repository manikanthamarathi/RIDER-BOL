package com.example.core

import com.example.data.OrderRecordEntity
import com.example.data.OrderStatus
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

enum class EarningsPeriod(val label: String) {
    DAILY("Daily"),
    WEEKLY("Weekly")
}

data class EarningsTrendPoint(
    val label: String,
    val fullLabel: String,
    val grossInr: Double,
    val fuelInr: Double,
    val netInr: Double,
    val trips: Int,
    val distanceKm: Double
)

data class EarningsTrendSummary(
    val period: EarningsPeriod,
    val points: List<EarningsTrendPoint>,
    val totalGrossInr: Double,
    val totalFuelInr: Double,
    val totalNetInr: Double,
    val totalTrips: Int,
    val totalDistanceKm: Double,
    val bestPoint: EarningsTrendPoint?,
    val avgNetPerTrip: Double,
    val netPerKm: Double
)

/**
 * Pure, deterministic aggregator that computes live Daily (shift time-slot) and
 * Weekly (rolling 7-day) delivery earnings trends directly from persisted Room orders.
 */
object EarningsTrendAggregator {

    private data class DailyBucketSpec(
        val shortLabel: String,
        val fullLabel: String,
        val startHourInclusive: Int,
        val endHourExclusive: Int
    )

    private val dailyBuckets = listOf(
        DailyBucketSpec("12–6a", "Early (12 AM – 6 AM)", 0, 6),
        DailyBucketSpec("6–10a", "Breakfast (6 AM – 10 AM)", 6, 10),
        DailyBucketSpec("10–2p", "Lunch (10 AM – 2 PM)", 10, 14),
        DailyBucketSpec("2–6p", "Afternoon (2 PM – 6 PM)", 14, 18),
        DailyBucketSpec("6–10p", "Dinner (6 PM – 10 PM)", 18, 22),
        DailyBucketSpec("10–12a", "Late Night (10 PM – 12 AM)", 22, 24)
    )

    fun buildDailyTrend(
        orders: List<OrderRecordEntity>,
        nowMillis: Long = System.currentTimeMillis()
    ): EarningsTrendSummary {
        val startOfToday = startOfDayMillis(nowMillis)
        val endOfToday = startOfToday + MILLIS_PER_DAY

        val todayDelivered = orders.filter { order ->
            if (order.status != OrderStatus.DELIVERED.name) return@filter false
            val ts = order.completedAt ?: order.createdAt
            ts in startOfToday until endOfToday
        }

        val cal = Calendar.getInstance()
        val points = dailyBuckets.map { spec ->
            val bucketOrders = todayDelivered.filter { order ->
                cal.timeInMillis = order.completedAt ?: order.createdAt
                val hour = cal.get(Calendar.HOUR_OF_DAY)
                hour in spec.startHourInclusive until spec.endHourExclusive
            }
            EarningsTrendPoint(
                label = spec.shortLabel,
                fullLabel = spec.fullLabel,
                grossInr = round2(bucketOrders.sumOf { it.grossPayInr }),
                fuelInr = round2(bucketOrders.sumOf { it.fuelCostInr }),
                netInr = round2(bucketOrders.sumOf { it.netPayInr }),
                trips = bucketOrders.size,
                distanceKm = round2(bucketOrders.sumOf { it.distanceKm })
            )
        }

        return summarize(EarningsPeriod.DAILY, points)
    }

    fun buildWeeklyTrend(
        orders: List<OrderRecordEntity>,
        nowMillis: Long = System.currentTimeMillis()
    ): EarningsTrendSummary {
        val todayStart = startOfDayMillis(nowMillis)
        val shortDayFmt = SimpleDateFormat("EEE", Locale.US)
        val fullDayFmt = SimpleDateFormat("EEE, d MMM", Locale.US)

        val delivered = orders.filter { it.status == OrderStatus.DELIVERED.name }

        val points = (6 downTo 0).map { daysAgo ->
            val dayStart = todayStart - daysAgo * MILLIS_PER_DAY
            val dayEnd = dayStart + MILLIS_PER_DAY
            val dayOrders = delivered.filter { order ->
                val ts = order.completedAt ?: order.createdAt
                ts in dayStart until dayEnd
            }
            val date = Date(dayStart)
            val shortLabel = if (daysAgo == 0) "Today" else shortDayFmt.format(date)
            val fullLabel = if (daysAgo == 0) "${fullDayFmt.format(date)} (Today)" else fullDayFmt.format(date)

            EarningsTrendPoint(
                label = shortLabel,
                fullLabel = fullLabel,
                grossInr = round2(dayOrders.sumOf { it.grossPayInr }),
                fuelInr = round2(dayOrders.sumOf { it.fuelCostInr }),
                netInr = round2(dayOrders.sumOf { it.netPayInr }),
                trips = dayOrders.size,
                distanceKm = round2(dayOrders.sumOf { it.distanceKm })
            )
        }

        return summarize(EarningsPeriod.WEEKLY, points)
    }

    private fun summarize(
        period: EarningsPeriod,
        points: List<EarningsTrendPoint>
    ): EarningsTrendSummary {
        val totalGross = round2(points.sumOf { it.grossInr })
        val totalFuel = round2(points.sumOf { it.fuelInr })
        val totalNet = round2(points.sumOf { it.netInr })
        val totalTrips = points.sumOf { it.trips }
        val totalDistance = round2(points.sumOf { it.distanceKm })
        val bestPoint = points.filter { it.trips > 0 }.maxByOrNull { it.netInr }
        val avgNetPerTrip = if (totalTrips > 0) round2(totalNet / totalTrips) else 0.0
        val netPerKm = if (totalDistance > 0.0) round2(totalNet / totalDistance) else 0.0

        return EarningsTrendSummary(
            period = period,
            points = points,
            totalGrossInr = totalGross,
            totalFuelInr = totalFuel,
            totalNetInr = totalNet,
            totalTrips = totalTrips,
            totalDistanceKm = totalDistance,
            bestPoint = bestPoint,
            avgNetPerTrip = avgNetPerTrip,
            netPerKm = netPerKm
        )
    }

    private fun startOfDayMillis(timeMillis: Long): Long {
        return Calendar.getInstance().apply {
            timeInMillis = timeMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    private fun round2(value: Double): Double = (value * 100.0).roundToInt() / 100.0

    private const val MILLIS_PER_DAY = 86_400_000L
}
