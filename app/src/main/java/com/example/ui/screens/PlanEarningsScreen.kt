package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CurrencyRupee
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.cloud.CloudShiftReport
import com.example.core.FuelType
import com.example.core.IndianCityFuelTable
import com.example.core.VehicleEconomics
import com.example.core.VehicleHealthSnapshot
import com.example.core.VehicleMode
import com.example.data.DailyEarningsSummary
import com.example.data.OrderRecordEntity
import com.example.data.OrderStatus
import com.example.data.RiderProfileEntity
import com.example.earnings.RiderSupportTicket
import com.example.earnings.SupportTicketCategory
import com.example.orderbrief.ShiftLedgerReport
import com.example.telemetry.BatteryTelemetry
import com.example.telemetry.WeatherSnapshot
import com.example.ui.components.AiShiftCoachCard
import com.example.ui.components.AnimatedHudGaugeBar
import com.example.ui.components.AnimatedHudNumber
import com.example.ui.components.CloseShiftPerAppCard
import com.example.ui.components.EarningsTrendChartCard
import com.example.ui.components.HudSectionHeader
import com.example.ui.components.HudStatusPill
import com.example.ui.components.ShiftLedgerAndSupportCard
import com.example.ui.components.StaggeredHudReveal
import com.example.ui.components.VehicleHealthCard
import com.example.voice.AiResponseState
import com.example.voice.ShiftCoachUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun PlanEarningsScreen(
    profile: RiderProfileEntity,
    battery: BatteryTelemetry,
    weather: WeatherSnapshot?,
    vehicleHealth: VehicleHealthSnapshot,
    earnings: DailyEarningsSummary,
    recentOrders: List<OrderRecordEntity>,
    eodAiState: AiResponseState,
    shiftCoachState: ShiftCoachUiState = ShiftCoachUiState.Idle,
    onRefreshAiShiftCoach: () -> Unit = {},
    onSpeakAiShiftCoach: () -> Unit = {},
    onRefreshTelemetry: () -> Unit,
    onUpdateFuelPercent: (Int) -> Unit,
    onUpdateOdometer: (Double) -> Unit,
    onMarkServicedToday: () -> Unit,
    onSpeakVehicleHealth: () -> Unit,
    onSpeakPreRidePlan: () -> Unit,
    onSpeakEodSummary: () -> Unit,
    onTriggerSos: () -> Unit,
    shiftLedger: ShiftLedgerReport? = null,
    supportTickets: List<RiderSupportTicket> = emptyList(),
    onSpeakShiftLedger: () -> Unit = {},
    onLogLossOrWrongFill: (platform: String, reason: String, amountInr: Double, isWrongFill: Boolean) -> Unit = { _, _, _, _ -> },
    onCreateSupportTicket: (platform: String, category: SupportTicketCategory, lossAmountInr: Double, note: String) -> Unit = { _, _, _, _ -> },
    onToggleSupportTicket: (String) -> Unit = {},
    onShareSupportTicket: (RiderSupportTicket) -> Unit = {},
    savedCloudShiftReports: List<CloudShiftReport> = emptyList(),
    isSavingShiftToCloud: Boolean = false,
    lastCloudShiftSaveMessage: String? = null,
    onCloseShiftAndSaveToCloud: () -> Unit = {}
) {
    val vehicleMode = VehicleMode.fromName(profile.vehicleMode)
    val fuelType = FuelType.fromName(profile.fuelType)
    val fuelLeftUnits = profile.tankCapacityUnits * (profile.currentFuelPercent / 100.0)
    val rangeKm = VehicleEconomics.calculateRemainingRangeKm(
        tankCapacityUnits = profile.tankCapacityUnits,
        currentFuelPercent = profile.currentFuelPercent,
        mileageKmPerUnit = profile.mileageKmPerUnit
    ).roundToInt()
    val timeFormatter = remember { SimpleDateFormat("hh:mm a", Locale.US) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header Bar
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Earnings & Shift", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(
                        text = "${profile.cityName} · ${vehicleMode.label} (${fuelType.label})",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onRefreshTelemetry,
                        modifier = Modifier
                            .sizeIn(minWidth = 56.dp, minHeight = 56.dp)
                            .testTag("refresh_telemetry_button")
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh battery and live weather")
                    }
                    FilledTonalButton(
                        onClick = onSpeakPreRidePlan,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .heightIn(min = 56.dp)
                            .testTag("speak_preride_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Speak Plan")
                    }
                }
            }
        }

        // Equal-Height Pre-Ride Readiness Strip (Battery + Weather)
        item {
            StaggeredHudReveal(index = 0) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        border = BorderStroke(
                            1.dp,
                            if (battery.isLowBattery || battery.isOverheating) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant
                        ),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = if (battery.isCharging) Icons.Default.BatteryChargingFull else Icons.Default.BatteryStd,
                                    contentDescription = null,
                                    tint = if (battery.isLowBattery) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
                                )
                                Text("Battery", style = MaterialTheme.typography.labelLarge)
                            }
                            AnimatedHudNumber(
                                targetValue = battery.levelPercent,
                                suffix = "%",
                                style = MaterialTheme.typography.headlineMedium,
                                color = if (battery.isLowBattery) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                            )
                            AnimatedHudGaugeBar(
                                progress = battery.levelPercent / 100f,
                                fillColor = if (battery.isLowBattery) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
                                height = 6.dp
                            )
                            Text(
                                text = "${String.format("%.1f", battery.temperatureCelsius)}°C • ${if (battery.isCharging) "Charging" else "Battery"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                        border = BorderStroke(
                            1.dp,
                            if (weather?.alertMessage != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                        ),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Cloud,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary
                                )
                                Text("Weather", style = MaterialTheme.typography.labelLarge)
                            }
                            Text(
                                text = if (weather?.isLive == true) "${weather.temperatureC.roundToInt()}°C" else "--°C",
                                style = MaterialTheme.typography.headlineMedium
                            )
                            HudStatusPill(
                                text = if (weather?.isLive == true) "Live · ${profile.cityName}" else "Offline",
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Text(
                                text = weather?.conditionLabel ?: "Checking skies…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // Heat / Rain / Battery Alert Banner
        val activeAlert = weather?.alertMessage
            ?: if (battery.isOverheating) "Phone Heat Alert (${battery.temperatureCelsius}°C): Shade phone from direct sun."
            else if (battery.isLowBattery) "Low Battery (${battery.levelPercent}%): Plug into bike USB charger or power bank."
            else null

        item {
            AnimatedVisibility(visible = activeAlert != null) {
                activeAlert?.let { alert ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Thermostat,
                                contentDescription = "Weather or battery warning",
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = alert,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
            }
        }

        // Visual Fuel Left & Range Gauge Card
        item {
            StaggeredHudReveal(index = 1) {
                val lowFuel = rangeKm < 40
                val gaugeColor = if (lowFuel) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, if (lowFuel) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outlineVariant),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        HudSectionHeader(
                            title = "Fuel Left & Range",
                            subtitle = "${String.format("%.1f", fuelLeftUnits)} / ${profile.tankCapacityUnits} ${fuelType.unitLabel} • ${profile.mileageKmPerUnit} ${fuelType.mileageUnit}",
                            icon = Icons.Default.LocalGasStation,
                            accent = if (lowFuel) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            trailing = {
                                Column(horizontalAlignment = Alignment.End) {
                                    AnimatedHudNumber(
                                        targetValue = rangeKm,
                                        prefix = "~",
                                        suffix = " km",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = gaugeColor
                                    )
                                    Text(
                                        text = if (lowFuel) "Refuel Soon" else "${profile.currentFuelPercent}% tank",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = gaugeColor,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        )

                        AnimatedHudGaugeBar(
                            progress = profile.currentFuelPercent / 100f,
                            fillColor = gaugeColor,
                            height = 10.dp
                        )

                        Slider(
                            value = profile.currentFuelPercent.toFloat(),
                            onValueChange = { onUpdateFuelPercent(it.roundToInt()) },
                            valueRange = 0f..100f,
                            modifier = Modifier.testTag("fuel_level_slider")
                        )

                        Text(
                            text = "Rate: ₹${String.format("%.2f", profile.fuelPricePerUnit)}/${fuelType.unitLabel} (approx. ${IndianCityFuelTable.APPROXIMATE_PRICE_AS_OF})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Hero Today's Net Earnings Card
        item {
            StaggeredHudReveal(index = 2) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.secondary),
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.animateContentSize(spring(dampingRatio = 0.85f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.12f),
                                        Color.Transparent
                                    )
                                )
                            )
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CurrencyRupee,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary
                                )
                                Text("Today's Net Earnings", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            }
                            HudStatusPill(
                                text = "${earnings.completedCount} trips",
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }

                        AnimatedHudNumber(
                            targetValue = earnings.totalNetInr.roundToInt(),
                            prefix = "₹",
                            style = MaterialTheme.typography.displayLarge,
                            color = MaterialTheme.colorScheme.secondary
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            EarningsMiniPill("Gross", "₹${earnings.totalGrossInr.roundToInt()}", Modifier.weight(1f))
                            EarningsMiniPill("Fuel", "-₹${earnings.totalFuelInr.roundToInt()}", Modifier.weight(1f))
                            EarningsMiniPill("₹/km", "₹${String.format("%.1f", earnings.netPerKm)}", Modifier.weight(1f))
                            EarningsMiniPill("Accept", "${earnings.acceptanceRatePercent}%", Modifier.weight(1f))
                        }

                        Button(
                            onClick = onSpeakEodSummary,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .testTag("speak_eod_summary_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Speak End-of-Day Summary", style = MaterialTheme.typography.titleMedium)
                        }

                        AnimatedContent(
                            targetState = eodAiState,
                            transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(120)) },
                            label = "eod_summary_state"
                        ) { state ->
                            when (state) {
                                AiResponseState.Loading -> {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                        Text("Preparing spoken summary…", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                                is AiResponseState.Success -> {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainer,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = state.text,
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.padding(12.dp)
                                        )
                                    }
                                }
                                is AiResponseState.Error -> {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        state.offlineFallbackText?.let { fallback ->
                                            Surface(
                                                shape = RoundedCornerShape(12.dp),
                                                color = MaterialTheme.colorScheme.surfaceContainer,
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text(
                                                    text = "Offline Summary: $fallback",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    modifier = Modifier.padding(12.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            text = state.message,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                                else -> Unit
                            }
                        }
                    }
                }
            }
        }

        // AI Shift Coach (Structured Gemini JSON + Offline Fallback)
        item {
            StaggeredHudReveal(index = 3) {
                AiShiftCoachCard(
                    state = shiftCoachState,
                    onRefresh = onRefreshAiShiftCoach,
                    onSpeakAdvice = onSpeakAiShiftCoach
                )
            }
        }

        // App-Wise Calculation & Cloud Shift Close Card
        if (shiftLedger != null) {
            item {
                StaggeredHudReveal(index = 3) {
                    CloseShiftPerAppCard(
                        ledger = shiftLedger,
                        savedCloudReports = savedCloudShiftReports,
                        isSavingShift = isSavingShiftToCloud,
                        lastCloudSaveMessage = lastCloudShiftSaveMessage,
                        onCloseAndSaveShift = onCloseShiftAndSaveToCloud
                    )
                }
            }
        }

        // Shift Profit/Loss Ledger & Rider Support Tickets
        if (shiftLedger != null) {
            item {
                StaggeredHudReveal(index = 3) {
                    ShiftLedgerAndSupportCard(
                        ledger = shiftLedger,
                        tickets = supportTickets,
                        onSpeakShiftLedger = onSpeakShiftLedger,
                        onLogLossOrWrongFill = onLogLossOrWrongFill,
                        onCreateTicket = onCreateSupportTicket,
                        onToggleTicketStatus = onToggleSupportTicket,
                        onShareTicket = onShareSupportTicket
                    )
                }
            }
        }

        // Data-Driven Daily & Weekly Delivery Earnings Trends Chart
        item {
            StaggeredHudReveal(index = 4) {
                EarningsTrendChartCard(orders = recentOrders)
            }
        }

        // Vehicle Health & Maintenance Shield Card
        item {
            StaggeredHudReveal(index = 4) {
                VehicleHealthCard(
                    health = vehicleHealth,
                    onUpdateOdometer = onUpdateOdometer,
                    onMarkServicedToday = onMarkServicedToday,
                    onSpeakVehicleHealth = onSpeakVehicleHealth
                )
            }
        }

        // Safety & Voice SOS Card
        item {
            StaggeredHudReveal(index = 5) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.38f)),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.error.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Shield,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                            Column {
                                Text("Voice SOS Shield", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text(
                                    text = "Say \"SOS\" anytime to dial ${profile.sosContactName} (${profile.sosContactPhone}).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = onTriggerSos,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier
                                .heightIn(min = 56.dp)
                                .testTag("plan_sos_button")
                        ) {
                            Icon(Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("SOS")
                        }
                    }
                }
            }
        }

        // Shift Trip Ledger Header
        item {
            Text(
                text = "Recent Shift Orders (${recentOrders.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        if (recentOrders.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No completed or declined orders logged today yet. Accept and deliver an order from the Ride tab to see your net pay breakdown.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(recentOrders.take(15), key = { it.id }) { order ->
                val status = OrderStatus.fromName(order.status)
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "${order.platformName} • ${order.restaurantName}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${order.distanceKm} km • ${status.label} • ${timeFormatter.format(Date(order.createdAt))}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = "₹${order.netPayInr.roundToInt()} net",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (status == OrderStatus.DELIVERED) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Fuel ₹${order.fuelCostInr.roundToInt()}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun EarningsMiniPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Text(value, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}
