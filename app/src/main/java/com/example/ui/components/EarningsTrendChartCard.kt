package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.EarningsPeriod
import com.example.core.EarningsTrendAggregator
import com.example.core.EarningsTrendPoint
import com.example.core.EarningsTrendSummary
import com.example.data.OrderRecordEntity
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Native Jetpack Compose interactive Earnings Trends visualization card.
 * Displays Daily (shift time slots) and Weekly (rolling 7-day) delivery earnings
 * computed live from persisted Room orders: Net Pay bars, Fuel Cost caps,
 * smooth Net-Pay trend line with gradient fill, and tap-to-inspect slot tooltips.
 */
@Composable
fun EarningsTrendChartCard(
    orders: List<OrderRecordEntity>,
    modifier: Modifier = Modifier
) {
    var selectedPeriod by rememberSaveable { mutableStateOf(EarningsPeriod.DAILY) }

    val summary: EarningsTrendSummary = remember(orders, selectedPeriod) {
        when (selectedPeriod) {
            EarningsPeriod.DAILY -> EarningsTrendAggregator.buildDailyTrend(orders)
            EarningsPeriod.WEEKLY -> EarningsTrendAggregator.buildWeeklyTrend(orders)
        }
    }

    // Default selected bar: peak slot if data exists, otherwise latest bucket
    val defaultIndex = remember(summary) {
        val peakIdx = summary.points.indexOfFirst { it == summary.bestPoint }
        if (peakIdx >= 0) peakIdx else (summary.points.lastIndex).coerceAtLeast(0)
    }
    var selectedIndex by remember(summary.period, summary.totalTrips) {
        mutableIntStateOf(defaultIndex)
    }
    val safeIndex = selectedIndex.coerceIn(0, (summary.points.lastIndex).coerceAtLeast(0))
    val inspectedPoint: EarningsTrendPoint? = summary.points.getOrNull(safeIndex)

    // Smooth chart reveal animation whenever period or totals change
    var animTarget by remember(selectedPeriod, summary.totalTrips) { mutableStateOf(0f) }
    LaunchedEffect(selectedPeriod, summary.totalTrips) {
        animTarget = 1f
    }
    val animProgress by animateFloatAsState(
        targetValue = animTarget,
        animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing),
        label = "earnings_chart_reveal"
    )

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = RoundedCornerShape(22.dp),
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(spring(dampingRatio = 0.85f))
            .testTag("earnings_trend_chart_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header + Daily / Weekly Toggle
            HudSectionHeader(
                title = "Earnings Trends",
                subtitle = if (selectedPeriod == EarningsPeriod.DAILY) {
                    "Today by shift slot (Net vs Fuel)"
                } else {
                    "Last 7 days rolling (Net vs Fuel)"
                },
                icon = Icons.AutoMirrored.Filled.ShowChart,
                accent = MaterialTheme.colorScheme.secondary
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                EarningsPeriod.entries.forEach { period ->
                    val isSelected = period == selectedPeriod
                    FilterChip(
                        selected = isSelected,
                        onClick = { selectedPeriod = period },
                        label = {
                            Text(
                                text = if (period == EarningsPeriod.DAILY) "Daily (Today)" else "Weekly (7 Days)",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("trend_period_${period.name.lowercase()}")
                    )
                }
            }

            // Period KPI Summary Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TrendKpiTile(
                    label = if (selectedPeriod == EarningsPeriod.DAILY) "Today Net" else "7-Day Net",
                    value = "₹${summary.totalNetInr.roundToInt()}",
                    accent = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1.1f)
                )
                TrendKpiTile(
                    label = "Avg / Trip",
                    value = "₹${summary.avgNetPerTrip.roundToInt()}",
                    accent = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f)
                )
                TrendKpiTile(
                    label = "Trips",
                    value = "${summary.totalTrips}",
                    accent = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.weight(0.85f)
                )
            }

            // Interactive Bar + Net-Pay Trend Line Chart
            val maxGross = max(summary.points.maxOfOrNull { it.grossInr } ?: 0.0, 100.0)
            val yAxisMax = niceAxisCeiling(maxGross)

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (summary.totalTrips == 0) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 22.dp, horizontal = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.BarChart,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(34.dp)
                            )
                            Text(
                                text = "No delivered trips in this ${selectedPeriod.label.lowercase()} window yet",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "Accept and mark an order Delivered on the Ride tab (or load a Test Order) to see live Net Pay, Fuel Cost, and trend lines here.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    } else {
                        InteractiveEarningsCanvas(
                            points = summary.points,
                            yAxisMax = yAxisMax,
                            selectedIndex = safeIndex,
                            animProgress = animProgress,
                            onSelectIndex = { selectedIndex = it }
                        )
                    }

                    // Legend Row (shape + text, never color alone)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ChartLegendItem("Net Pay", MaterialTheme.colorScheme.secondary, isLine = false)
                        ChartLegendItem("Fuel Cost", MaterialTheme.colorScheme.primary, isLine = false)
                        ChartLegendItem("Net Trend", MaterialTheme.colorScheme.tertiary, isLine = true)
                    }
                }
            }

            // Interactive Selected-Slot Inspection Banner
            if (summary.totalTrips > 0 && inspectedPoint != null) {
                AnimatedContent(
                    targetState = inspectedPoint,
                    transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                    label = "inspected_slot_tooltip"
                ) { point ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("earnings_trend_tooltip")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = point.fullLabel,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "${point.trips} ${if (point.trips == 1) "trip" else "trips"} • ${String.format("%.1f", point.distanceKm)} km • Fuel -₹${point.fuelInr.roundToInt()}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "₹${point.netInr.roundToInt()} net",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                                Text(
                                    text = "Gross ₹${point.grossInr.roundToInt()}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // Best Performing Slot / Day Insight Pill
            summary.bestPoint?.let { best ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.EmojiEvents,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Peak: ${best.fullLabel} with ₹${best.netInr.roundToInt()} net (${best.trips} trips) • Overall ₹${String.format("%.1f", summary.netPerKm)}/km",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun InteractiveEarningsCanvas(
    points: List<EarningsTrendPoint>,
    yAxisMax: Double,
    selectedIndex: Int,
    animProgress: Float,
    onSelectIndex: (Int) -> Unit
) {
    val netColor = MaterialTheme.colorScheme.secondary
    val fuelColor = MaterialTheme.colorScheme.primary
    val trendLineColor = MaterialTheme.colorScheme.tertiary
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val selectedBg = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
    val surfaceColor = MaterialTheme.colorScheme.surfaceContainerHigh

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(176.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            // Y-Axis Labels Column
            Column(
                modifier = Modifier
                    .width(42.dp)
                    .fillMaxHeight()
                    .padding(top = 6.dp, bottom = 6.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End
            ) {
                Text(
                    text = "₹${yAxisMax.roundToInt()}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
                Text(
                    text = "₹${(yAxisMax / 2.0).roundToInt()}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
                Text(
                    text = "₹0",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }

            Spacer(Modifier.width(6.dp))

            // Chart Canvas + Interactive Touch Overlay Columns
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(vertical = 8.dp)
                ) {
                    val count = points.size.coerceAtLeast(1)
                    val slotWidth = size.width / count
                    val barWidth = (slotWidth * 0.44f).coerceIn(10.dp.toPx(), 28.dp.toPx())
                    val chartHeight = size.height
                    val dashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)

                    // 3 horizontal reference gridlines (0%, 50%, 100%)
                    listOf(0f, 0.5f, 1f).forEach { frac ->
                        val y = chartHeight * frac
                        drawLine(
                            color = gridColor,
                            start = Offset(0f, y),
                            end = Offset(size.width, y),
                            strokeWidth = 1.dp.toPx(),
                            pathEffect = if (frac < 1f) dashEffect else null
                        )
                    }

                    // Selected slot highlight column
                    if (selectedIndex in points.indices) {
                        drawRoundRect(
                            color = selectedBg,
                            topLeft = Offset(selectedIndex * slotWidth + 2.dp.toPx(), 0f),
                            size = Size(slotWidth - 4.dp.toPx(), chartHeight),
                            cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx())
                        )
                    }

                    val netNodeOffsets = mutableListOf<Offset>()

                    // Stacked Net Pay (Emerald) + Fuel Cost (Saffron) Bars
                    points.forEachIndexed { idx, pt ->
                        val centerX = idx * slotWidth + slotWidth / 2f
                        val left = centerX - barWidth / 2f

                        val grossFrac = ((pt.grossInr / yAxisMax).toFloat().coerceIn(0f, 1f)) * animProgress
                        val netFrac = ((pt.netInr / yAxisMax).toFloat().coerceIn(0f, 1f)) * animProgress

                        val grossHeight = chartHeight * grossFrac
                        val netHeight = chartHeight * netFrac
                        val fuelHeight = (grossHeight - netHeight).coerceAtLeast(0f)

                        // Fuel cap sits directly atop Net Pay so total bar height = Gross Pay
                        if (fuelHeight > 1f) {
                            drawRoundRect(
                                color = fuelColor.copy(alpha = if (idx == selectedIndex) 1f else 0.72f),
                                topLeft = Offset(left, chartHeight - grossHeight),
                                size = Size(barWidth, fuelHeight + 3.dp.toPx().coerceAtMost(netHeight)),
                                cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx())
                            )
                        }

                        if (netHeight > 1f) {
                            drawRoundRect(
                                color = netColor.copy(alpha = if (idx == selectedIndex) 1f else 0.80f),
                                topLeft = Offset(left, chartHeight - netHeight),
                                size = Size(barWidth, netHeight),
                                cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx())
                            )
                        }

                        netNodeOffsets.add(Offset(centerX, chartHeight - netHeight))
                    }

                    // Smooth Net-Pay Trend Line + Gradient Area Fill
                    if (netNodeOffsets.size >= 2) {
                        val linePath = Path().apply {
                            moveTo(netNodeOffsets.first().x, netNodeOffsets.first().y)
                            for (i in 1 until netNodeOffsets.size) {
                                val prev = netNodeOffsets[i - 1]
                                val curr = netNodeOffsets[i]
                                val midX = (prev.x + curr.x) / 2f
                                cubicTo(midX, prev.y, midX, curr.y, curr.x, curr.y)
                            }
                        }
                        val areaPath = Path().apply {
                            addPath(linePath)
                            lineTo(netNodeOffsets.last().x, chartHeight)
                            lineTo(netNodeOffsets.first().x, chartHeight)
                            close()
                        }

                        drawPath(
                            path = areaPath,
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    trendLineColor.copy(alpha = 0.22f),
                                    Color.Transparent
                                )
                            )
                        )
                        drawPath(
                            path = linePath,
                            color = trendLineColor,
                            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }

                    // Data points along Net Trend line
                    netNodeOffsets.forEachIndexed { idx, pt ->
                        val isSelected = idx == selectedIndex
                        drawCircle(
                            color = surfaceColor,
                            radius = if (isSelected) 6.dp.toPx() else 4.dp.toPx(),
                            center = pt
                        )
                        drawCircle(
                            color = trendLineColor,
                            radius = if (isSelected) 4.5.dp.toPx() else 2.8.dp.toPx(),
                            center = pt
                        )
                    }
                }

                // Accessible tap zones per bucket
                Row(modifier = Modifier.fillMaxSize()) {
                    points.forEachIndexed { idx, pt ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .semantics {
                                    contentDescription = "${pt.fullLabel}: ${pt.netInr.roundToInt()} rupees net, ${pt.trips} trips"
                                }
                                .clickable { onSelectIndex(idx) }
                                .testTag("trend_bar_$idx")
                        )
                    }
                }
            }
        }

        // X-Axis Labels aligned directly below each bar column
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 48.dp)
        ) {
            points.forEachIndexed { idx, pt ->
                val isSelected = idx == selectedIndex
                Text(
                    text = pt.label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onSelectIndex(idx) }
                )
            }
        }
    }
}

@Composable
private fun TrendKpiTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ChartLegendItem(
    label: String,
    color: Color,
    isLine: Boolean
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (isLine) {
            Box(
                modifier = Modifier
                    .width(14.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(50))
                    .background(color)
            )
        } else {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(color)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private fun niceAxisCeiling(maxValue: Double): Double {
    if (maxValue <= 50.0) return 50.0
    if (maxValue <= 100.0) return 100.0
    val step = when {
        maxValue <= 300.0 -> 50.0
        maxValue <= 1000.0 -> 100.0
        maxValue <= 3000.0 -> 250.0
        else -> 500.0
    }
    return ceil(maxValue / step) * step
}
