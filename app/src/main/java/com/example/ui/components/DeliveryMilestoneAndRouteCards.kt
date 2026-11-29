package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.AltRoute
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.PhoneForwarded
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.TwoWheeler
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.cloud.CloudShiftReport
import com.example.orderbrief.AvailableDeliveriesBriefing
import com.example.orderbrief.DeliveryMilestoneStage
import com.example.orderbrief.MilestonePermissionPrompt
import com.example.orderbrief.ShiftLedgerReport
import com.example.routing.AlternateRouteOption
import com.example.voice.AiResponseState
import kotlin.math.roundToInt

/**
 * Hands-Free 3-Milestone Customer Communication & Call Handoff Card:
 * 1. Reached Restaurant/Hotel -> asks rider permission to message customer or send custom message
 * 2. Leaving Restaurant/Hotel -> asks permission to notify customer with ETA
 * 3. Near Customer Drop -> asks permission to send "near your location" + call customer alert
 * 4. Customer Wants to Speak -> announces & hands off masked call directly to rider
 * Plus Gemini Multimodal Audio Note Transcription!
 */
@Composable
fun DeliveryMilestoneAssistantCard(
    activePrompt: MilestonePermissionPrompt?,
    availableBriefing: AvailableDeliveriesBriefing?,
    isRecordingAudioNote: Boolean,
    audioTranscriptState: AiResponseState,
    hasActiveOrder: Boolean,
    onTriggerMilestone: (DeliveryMilestoneStage) -> Unit,
    onApproveMilestoneMessage: (customMessageOverride: String?) -> Unit,
    onDismissMilestonePrompt: () -> Unit,
    onCallCustomerAlert: () -> Unit,
    onTransferCustomerCall: () -> Unit,
    onTellAvailableDeliveries: () -> Unit,
    onToggleAudioRecordForMessage: () -> Unit,
    modifier: Modifier = Modifier
) {
    var customMessageText by remember(activePrompt?.stage, activePrompt?.orderId) {
        mutableStateOf("")
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(
            1.dp,
            if (activePrompt != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        shape = RoundedCornerShape(20.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("delivery_milestone_assistant_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            HudSectionHeader(
                title = "Customer Updates & Call Handoff",
                subtitle = "Always asks your permission before messaging or calling",
                icon = Icons.Default.PhoneForwarded,
                accent = MaterialTheme.colorScheme.primary,
                trailing = {
                    FilledTonalButton(
                        onClick = onTellAvailableDeliveries,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("tell_available_deliveries_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Orders Brief", maxLines = 1)
                    }
                }
            )

            // Live Available Deliveries Summary Strip (when briefed)
            AnimatedVisibility(visible = availableBriefing != null && availableBriefing.totalAvailableCount > 0) {
                availableBriefing?.let { brief ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("available_deliveries_summary_strip")
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "${brief.totalAvailableCount} Available · Nearest: ${brief.nearestOrder?.restaurantName.orEmpty()}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Pickup ${String.format("%.1f", brief.pickupDistanceFromRiderKm)} km from you · Drop ${String.format("%.1f", brief.pickupToDropDistanceKm)} km · ${brief.trafficLevel} traffic",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = brief.competitionAdvice,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            // 3-Stage Milestone Trigger Chips + Call Transfer
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = { onTriggerMilestone(DeliveryMilestoneStage.ARRIVED_AT_RESTAURANT) },
                    enabled = hasActiveOrder,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("milestone_reached_hotel_button")
                ) {
                    Icon(Icons.Default.Storefront, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("1. Reached Hotel")
                }
                FilledTonalButton(
                    onClick = { onTriggerMilestone(DeliveryMilestoneStage.LEAVING_RESTAURANT) },
                    enabled = hasActiveOrder,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("milestone_leaving_hotel_button")
                ) {
                    Icon(Icons.Default.TwoWheeler, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("2. Leaving Hotel")
                }
                FilledTonalButton(
                    onClick = { onTriggerMilestone(DeliveryMilestoneStage.NEAR_CUSTOMER) },
                    enabled = hasActiveOrder,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("milestone_near_customer_button")
                ) {
                    Icon(Icons.Default.LocationOn, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("3. Near Drop + Call")
                }
                OutlinedButton(
                    onClick = onTransferCustomerCall,
                    enabled = hasActiveOrder,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("milestone_transfer_call_button")
                ) {
                    Icon(Icons.Default.PhoneForwarded, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Transfer Call")
                }
            }

            // Active Permission Prompt Banner (Wait for rider's approval before sending/calling)
            AnimatedVisibility(visible = activePrompt != null) {
                activePrompt?.let { prompt ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("active_milestone_prompt_box")
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                HudStatusPill(
                                    text = prompt.stage.badge,
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                )
                                Text(
                                    text = prompt.restaurantName,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = prompt.spokenQuestion,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            if (prompt.defaultCustomerMessage.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = "Message: \"${prompt.defaultCustomerMessage}\"",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                                OutlinedTextField(
                                    value = customMessageText,
                                    onValueChange = { customMessageText = it },
                                    label = { Text("Or type / dictate custom message") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("milestone_custom_message_input")
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (prompt.isCallTransfer || prompt.offerCallCustomer) {
                                    Button(
                                        onClick = onCallCustomerAlert,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 50.dp)
                                            .testTag("milestone_call_customer_confirm_button")
                                    ) {
                                        Icon(Icons.Default.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(if (prompt.isCallTransfer) "Take Call" else "Call Alert", maxLines = 1)
                                    }
                                }
                                if (prompt.defaultCustomerMessage.isNotBlank()) {
                                    Button(
                                        onClick = {
                                            val override = customMessageText.trim().takeIf { it.isNotBlank() }
                                            onApproveMilestoneMessage(override)
                                            customMessageText = ""
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .weight(1.2f)
                                            .heightIn(min = 50.dp)
                                            .testTag("milestone_send_message_confirm_button")
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(if (customMessageText.isBlank()) "Yes, Send" else "Send Custom", maxLines = 1)
                                    }
                                }
                                OutlinedButton(
                                    onClick = onDismissMilestonePrompt,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.heightIn(min = 50.dp)
                                ) {
                                    Text("Skip")
                                }
                            }
                        }
                    }
                }
            }

            // Gemini Multimodal Audio Transcription Bar (Record voice clip -> Transcribe via Gemini 3.8 Flash)
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.GraphicEq,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Column {
                                Text(
                                    text = "AI Voice Note Transcriber",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (isRecordingAudioNote) "Recording… tap Stop to transcribe" else "Record customer/rider speech for clean text",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = onToggleAudioRecordForMessage,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isRecordingAudioNote) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("gemini_audio_transcribe_button")
                        ) {
                            Icon(
                                imageVector = if (isRecordingAudioNote) Icons.Default.Stop else Icons.Default.Mic,
                                contentDescription = if (isRecordingAudioNote) "Stop recording" else "Record audio note",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (isRecordingAudioNote) "Stop" else "Record", maxLines = 1)
                        }
                    }

                    when (audioTranscriptState) {
                        AiResponseState.Loading -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Text("Transcribing audio…", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        is AiResponseState.Success -> {
                            Text(
                                text = "Transcript: \"${audioTranscriptState.text}\"",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        is AiResponseState.Error -> {
                            Text(
                                text = audioTranscriptState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        else -> Unit
                    }
                }
            }
        }
    }
}

/**
 * Alternate Route Comparison Card ("Is there any other route?").
 */
@Composable
fun AlternateRoutesCard(
    routes: List<AlternateRouteOption>,
    isLoading: Boolean,
    onRequestAlternateRoutes: () -> Unit,
    onSelectRouteAndNavigate: (AlternateRouteOption) -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        shape = RoundedCornerShape(20.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("alternate_routes_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            HudSectionHeader(
                title = "Alternate Routes",
                subtitle = "Say \"Is there any other route?\" to bypass heavy traffic",
                icon = Icons.AutoMirrored.Filled.AltRoute,
                accent = MaterialTheme.colorScheme.primary,
                trailing = {
                    FilledTonalButton(
                        onClick = onRequestAlternateRoutes,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("find_alternate_routes_button")
                    ) {
                        Text(if (isLoading) "Checking…" else "Other Routes", maxLines = 1)
                    }
                }
            )

            if (routes.isEmpty()) {
                Text(
                    text = "Tap Other Routes or ask Rider Bol \"is there any other route?\" to compare low-traffic bypass and 2-wheeler shortcuts.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                routes.forEach { option ->
                    Surface(
                        onClick = { onSelectRouteAndNavigate(option) },
                        shape = RoundedCornerShape(14.dp),
                        color = if (option.isRecommended) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f) else MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(
                            1.dp,
                            if (option.isRecommended) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = option.label,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${option.distanceKm} km · ${option.estimatedMinutes} min · ${option.trafficLevel} traffic",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = option.summaryNote,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            FilledTonalButton(
                                onClick = { onSelectRouteAndNavigate(option) },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Default.Navigation, contentDescription = "Navigate route", modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Per-Delivery-App Shift Closure Card:
 * Divides today's delivered orders by each delivery app (Zomato, Swiggy, Blinkit, Zepto, LoadShare…),
 * showing orders, km, fuel cost, remaining fuel, and net profit — plus 1-tap Cloud Shift Close.
 */
@Composable
fun CloseShiftPerAppCard(
    ledger: ShiftLedgerReport,
    savedCloudReports: List<CloudShiftReport>,
    isSavingShift: Boolean,
    lastCloudSaveMessage: String?,
    onCloseAndSaveShift: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        shape = RoundedCornerShape(20.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("close_shift_per_app_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            HudSectionHeader(
                title = "App-Wise Calculation & Shift Close",
                subtitle = "Divided by each delivery app · fuel cost, fuel left & net profit",
                icon = Icons.Default.DoneAll,
                accent = MaterialTheme.colorScheme.primary
            )

            if (ledger.perAppBreakdowns.isEmpty()) {
                Text(
                    text = "Complete orders across Zomato, Swiggy, Blinkit, Zepto, or LoadShare to see each app's exact orders, km, fuel cost, and net profit here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                ledger.perAppBreakdowns.forEach { app ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                DeliveryAppIconBadge(
                                    appName = app.platformName,
                                    size = 36.dp
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "${app.platformName} · ${app.ordersCount} orders",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${String.format("%.1f", app.totalDistanceKm)} km · Gross ₹${app.totalGrossInr.roundToInt()} · Fuel -₹${app.totalFuelCostInr.roundToInt()}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "₹${app.totalNetProfitInr.roundToInt()}",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "net profit",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Total Shift Wrap-Up Metrics (Orders, KM, Fuel Cost, Fuel Left, Net Profit)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ShiftWrapStatPill("Orders", "${ledger.deliveriesDone}", Modifier.weight(1f))
                ShiftWrapStatPill("Total KM", "${String.format("%.1f", ledger.totalDistanceKm)}", Modifier.weight(1f))
                ShiftWrapStatPill("Fuel Cost", "₹${ledger.totalFuelCostInr.roundToInt()}", Modifier.weight(1f))
                ShiftWrapStatPill("Fuel Left", "${ledger.remainingFuelPercent}%", Modifier.weight(1f))
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Final Shift Net Profit",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            text = "Remaining range: ~${ledger.remainingRangeKm} km",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                        )
                    }
                    Text(
                        text = "₹${ledger.netAfterLossesInr.roundToInt()}",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Button(
                onClick = onCloseAndSaveShift,
                enabled = !isSavingShift,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 54.dp)
                    .testTag("close_shift_save_cloud_button")
            ) {
                if (isSavingShift) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Icon(Icons.Default.CloudDone, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Close Shift & Save Cloud Report", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                }
            }

            if (!lastCloudSaveMessage.isNullOrBlank()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                    Text(
                        text = lastCloudSaveMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            if (savedCloudReports.isNotEmpty()) {
                Text(
                    text = "Saved Cloud Shifts (${savedCloudReports.size})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                savedCloudReports.take(3).forEach { saved ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${saved.deliveriesDone} orders · ${String.format("%.1f", saved.totalDistanceKm)} km · Fuel left ${saved.remainingFuelPercent}%",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "₹${saved.totalNetProfitInr.roundToInt()} net",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (saved.appBreakdownSummary.isNotBlank()) {
                                Text(
                                    text = saved.appBreakdownSummary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShiftWrapStatPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            Text(value, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}
