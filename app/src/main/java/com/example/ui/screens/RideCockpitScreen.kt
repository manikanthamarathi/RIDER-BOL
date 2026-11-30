package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsBike
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Headset
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LocalDining
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.connector.RiderAppAction
import com.example.copilot.ClassifiedCustomerMessage
import com.example.copilot.RiderSituationPlan
import com.example.copilot.SituationSeverity
import com.example.core.CompetitionAssessment
import com.example.core.CompetitionVerdict
import com.example.core.NavigationRouteHelper
import com.example.core.RiderAppsCatalog
import com.example.core.RiderLanguage
import com.example.core.VehicleEconomics
import com.example.data.DailyEarningsSummary
import com.example.data.OrderRecordEntity
import com.example.data.OrderStatus
import com.example.data.RiderProfileEntity
import com.example.data.RiderRepository
import com.example.orderbrief.AvailableDeliveriesBriefing
import com.example.orderbrief.DeliveryMilestoneStage
import com.example.orderbrief.MilestonePermissionPrompt
import com.example.orderbrief.OrderRankingStrategy
import com.example.orderbrief.RankedOrderOffer
import com.example.orderbrief.RideLifecycleSnapshot
import com.example.ui.AutoAcceptUndoWindow
import com.example.ui.CockpitBannerMessage
import com.example.ui.ConnectorPermissionState
import com.example.ui.PendingVoiceConfirmation
import com.example.ui.TranslationExchangeState
import com.example.ui.VoiceCommandFeedback
import com.example.ui.VoiceControlMode
import com.example.ui.components.AiShiftCoachCard
import com.example.ui.components.AnimatedHudGaugeBar
import com.example.ui.components.AnimatedHudNumber
import com.example.ui.components.BlinkitDutyToggleBar
import com.example.ui.components.ConnectedAppsSyncBar
import com.example.ui.components.DeliveryAppIconBadge
import com.example.ui.components.DeliveryMilestoneAssistantCard
import com.example.ui.components.HudSectionHeader
import com.example.ui.components.HudStatusPill
import com.example.ui.components.HudStepTracker
import com.example.ui.components.MultiOrderQueueCard
import com.example.ui.components.RideLifecycleCard
import com.example.ui.components.StaggeredHudReveal
import com.example.ui.components.VoiceControlModuleCard
import com.example.voice.AiResponseState
import com.example.voice.ContinuousVoiceMode
import com.example.voice.CopilotChatTurn
import com.example.voice.IntentPhraseBank
import com.example.voice.RiderAiModelMode
import com.example.voice.ShiftCoachUiState
import com.example.voice.VoiceState
import kotlin.math.roundToInt

@Composable
fun RideCockpitScreen(
    profile: RiderProfileEntity,
    todayEarnings: DailyEarningsSummary = DailyEarningsSummary(0, 0, 0.0, 0.0, 0.0, 0.0, 0),
    activeOrder: OrderRecordEntity?,
    competitionAssessment: CompetitionAssessment?,
    situationPlan: RiderSituationPlan,
    lastClassifiedChat: ClassifiedCustomerMessage?,
    voiceState: VoiceState,
    continuousVoiceMode: ContinuousVoiceMode,
    voiceControlMode: VoiceControlMode,
    rmsDb: Float,
    partialTranscript: String,
    voiceError: String?,
    offlineSpeechPackHint: String?,
    lastVoiceCommand: VoiceCommandFeedback?,
    voicePhraseBank: IntentPhraseBank?,
    isVoiceForegroundActive: Boolean,
    activeDeliveryAppLabel: String?,
    activeDeliveryAppPackage: String? = null,
    pendingConfirmation: PendingVoiceConfirmation?,
    autoAcceptUndo: AutoAcceptUndoWindow?,
    aiState: AiResponseState,
    shiftCoachState: ShiftCoachUiState = ShiftCoachUiState.Idle,
    copilotHistory: List<CopilotChatTurn> = emptyList(),
    translationState: TranslationExchangeState,
    customerLanguage: RiderLanguage,
    isCustomerVoiceListening: Boolean,
    isRiderReplyVoiceListening: Boolean,
    connectorState: ConnectorPermissionState,
    banner: CockpitBannerMessage?,
    onEnsureAutoMicStarted: () -> Unit,
    onAnalyzeToday: () -> Unit,
    onRefreshAiShiftCoach: () -> Unit = {},
    onSpeakAiShiftCoach: () -> Unit = {},
    onClearCopilotHistory: () -> Unit = {},
    onToggleListening: () -> Unit,
    onStartAiSupportVoice: () -> Unit,
    onStartNavigation: () -> Unit,
    onStopSpeaking: () -> Unit,
    onToggleForegroundService: (Boolean) -> Unit,
    onUpdateAssistantWake: (String, Boolean) -> Unit,
    onRequestConfirmedOrderAction: (RiderAppAction, OrderStatus) -> Unit,
    onDirectPickedUpAction: () -> Unit,
    onConfirmPendingVoice: () -> Unit,
    onCancelPendingVoice: () -> Unit,
    onUndoAutoAccept: () -> Unit,
    onReadBrief: () -> Unit,
    onCheckCompetition: () -> Unit,
    onAskQuestion: (String) -> Unit,
    onQuickReply: (String) -> Unit,
    onCallCustomer: () -> Unit,
    onSelectCustomerLanguage: (RiderLanguage) -> Unit,
    onListenCustomerVoice: () -> Unit,
    onListenRiderReplyVoice: () -> Unit,
    onTranslateToCustomer: (String) -> Unit,
    onTranslateFromCustomer: (String) -> Unit,
    onSendSuggestedChatReply: () -> Unit,
    onOpenConnectorTab: () -> Unit,
    onLaunchConnectedApp: (packageName: String, appLabel: String) -> Unit = { _, _ -> },
    onOpenWisprOverlay: () -> Unit,
    onTriggerSos: () -> Unit,
    onDismissBanner: () -> Unit,
    rideLifecycle: RideLifecycleSnapshot? = null,
    rankedOffers: List<RankedOrderOffer> = emptyList(),
    selectedRankingStrategy: OrderRankingStrategy = OrderRankingStrategy.BEST_PROFIT,
    onPrimaryRideStageAction: () -> Unit = {},
    onSpeakRideProfitBrief: () -> Unit = {},
    onMessageStore: () -> Unit = {},
    onMessageCustomer: () -> Unit = {},
    onSelectRankingStrategy: (OrderRankingStrategy) -> Unit = {},
    onNavigateOrder: (OrderRecordEntity) -> Unit = {},
    onSelectOrderBrief: (OrderRecordEntity) -> Unit = {},
    activeMilestonePrompt: MilestonePermissionPrompt? = null,
    availableDeliveriesBriefing: AvailableDeliveriesBriefing? = null,
    isRecordingAudioNote: Boolean = false,
    audioTranscriptState: AiResponseState = AiResponseState.Idle,
    aiModelMode: RiderAiModelMode = RiderAiModelMode.STANDARD_GROUNDED,
    onSelectAiModelMode: (RiderAiModelMode) -> Unit = {},
    onTriggerMilestone: (DeliveryMilestoneStage) -> Unit = {},
    onApproveMilestoneMessage: (String?) -> Unit = {},
    onDismissMilestonePrompt: () -> Unit = {},
    onTransferCustomerCall: () -> Unit = {},
    onTellAvailableDeliveries: () -> Unit = {},
    onToggleAudioRecordForMessage: () -> Unit = {},
    liveScreenBadge: String? = null,
    onUpdateVoiceMatch: (Boolean, Int) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val language = RiderLanguage.fromCode(profile.languageCode)
    val wakeDisplayName = profile.assistantName.trim().ifBlank { "Rider Bol" }
    var questionInput by remember { mutableStateOf("") }
    var riderChatInput by remember { mutableStateOf("") }
    var customerReplyInput by remember(activeOrder?.id, activeOrder?.customerLastMessage) {
        mutableStateOf(activeOrder?.customerLastMessage.orEmpty())
    }

    var hasAutoPromptedHandsFreeMic by rememberSaveable { mutableStateOf(false) }

    var pendingMicAction by remember { mutableStateOf<() -> Unit>({}) }
    val navigationTarget = remember(activeOrder, profile.cityName, profile.vehicleMode) {
        NavigationRouteHelper.resolveTarget(activeOrder, profile)
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onEnsureAutoMicStarted()
            pendingMicAction()
        }
    }

    val fgsPermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val micGranted = grants[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (micGranted) onToggleForegroundService(true)
    }

    // Automatically arm always-on "Rider Bol" hands-free Speech-to-Text when mic permission is granted,
    // or prompt cleanly once on first entry so zero-touch wake-word works without tapping any button.
    LaunchedEffect(profile.wakeWordEnabled, isVoiceForegroundActive) {
        if (!profile.wakeWordEnabled) return@LaunchedEffect
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasMic) {
            onEnsureAutoMicStarted()
        } else if (!hasAutoPromptedHandsFreeMic) {
            hasAutoPromptedHandsFreeMic = true
            val needed = buildList {
                add(Manifest.permission.RECORD_AUDIO)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            fgsPermissionsLauncher.launch(needed.toTypedArray())
        }
    }

    fun withMicPermission(action: () -> Unit) {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            action()
        } else {
            pendingMicAction = action
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    fun requestMicAndOpenWispr() = withMicPermission { onOpenWisprOverlay() }

    fun requestMicAndListen(mode: VoiceControlMode = VoiceControlMode.GENERAL) = withMicPermission {
        if (mode == VoiceControlMode.AI_SUPPORT) onStartAiSupportVoice() else onToggleListening()
    }

    fun toggleForegroundHandsFree(enable: Boolean) {
        if (!enable) {
            onToggleForegroundService(false)
            return
        }
        val needed = buildList {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                add(Manifest.permission.RECORD_AUDIO)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (needed.isEmpty()) {
            onToggleForegroundService(true)
        } else {
            fgsPermissionsLauncher.launch(needed.toTypedArray())
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Clean Partner Greeting Header + SOS
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Hi ${profile.name.ifBlank { "Partner" }}",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${profile.cityName} · ${language.nativeName}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val selectedPackages = remember(profile.selectedPackagesCsv) {
                        RiderRepository.parseSelectedPackages(profile.selectedPackagesCsv)
                    }
                    val customApps = remember(profile.customAppsSerialized) {
                        RiderRepository.parseCustomApps(profile.customAppsSerialized)
                    }
                    val firstSelectedApp = remember(customApps, selectedPackages) {
                        (customApps + RiderAppsCatalog.builtInApps)
                            .firstOrNull { it.packageName.isNotBlank() && it.packageName in selectedPackages }
                    }
                    val headerAppLabel = activeDeliveryAppLabel?.takeIf { it.isNotBlank() } ?: firstSelectedApp?.name
                    val headerAppPackage = activeDeliveryAppPackage?.takeIf { it.isNotBlank() } ?: firstSelectedApp?.packageName.orEmpty()

                    if (!headerAppLabel.isNullOrBlank()) {
                        Surface(
                            onClick = {
                                if (headerAppPackage.isNotBlank()) {
                                    onLaunchConnectedApp(headerAppPackage, headerAppLabel)
                                } else {
                                    onOpenConnectorTab()
                                }
                            },
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("active_delivery_app_badge")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                DeliveryAppIconBadge(
                                    appName = headerAppLabel,
                                    packageName = headerAppPackage,
                                    size = 24.dp
                                )
                                Text(
                                    text = headerAppLabel,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    Button(
                        onClick = onTriggerSos,
                        contentPadding = PaddingValues(horizontal = 14.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("sos_button")
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = "Emergency SOS", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("SOS", style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                }
            }
        }

        // 1a. Blinkit-Style Animated Online / Offline Hands-Free Duty Toggle Bar
        item {
            val dutySubtitle = when {
                continuousVoiceMode == ContinuousVoiceMode.AWAITING_ACCEPT_DECLINE ->
                    "Order waiting · Say \"Accept\" or \"Decline\""
                continuousVoiceMode == ContinuousVoiceMode.AWAKE_LISTENING ->
                    "Listening now in ${language.nativeName}…"
                else -> "Just say \"$wakeDisplayName\" anytime"
            }
            BlinkitDutyToggleBar(
                isOnline = isVoiceForegroundActive,
                wakeName = wakeDisplayName,
                activeStatusSubtitle = dutySubtitle,
                onToggle = { toggleForegroundHandsFree(it) },
                modifier = Modifier.testTag("foreground_voice_switch")
            )
        }

        // 1b. Blinkit-Style 2-Card Today's Snapshot (Today's Earnings + Fuel Left)
        item {
            val fuelRangeKm = remember(profile.currentFuelPercent, profile.tankCapacityUnits, profile.mileageKmPerUnit) {
                VehicleEconomics.calculateRemainingRangeKm(
                    tankCapacityUnits = profile.tankCapacityUnits,
                    currentFuelPercent = profile.currentFuelPercent,
                    mileageKmPerUnit = profile.mileageKmPerUnit
                ).roundToInt()
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    onClick = onAnalyzeToday,
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("home_today_earnings_card")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Today's Earnings",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                        )
                        AnimatedHudNumber(
                            targetValue = todayEarnings.totalNetInr.roundToInt(),
                            prefix = "₹",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = "${todayEarnings.completedCount} delivered · Tap to hear",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Surface(
                    onClick = onAnalyzeToday,
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("home_fuel_range_card")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Fuel Range",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        AnimatedHudNumber(
                            targetValue = fuelRangeKm,
                            suffix = " km",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "${profile.currentFuelPercent}% left · ${profile.cityName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // 1c. Connected Delivery Apps Quick Launch Strip + Big Voice Screen Button
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ConnectedAppsSyncBar(
                    profile = profile,
                    connectorLive = connectorState.notificationListenerEnabled &&
                        connectorState.accessibilityEnabled &&
                        connectorState.overlayEnabled,
                    onOpenConnectorTab = onOpenConnectorTab,
                    onLaunchConnectedApp = onLaunchConnectedApp,
                    activeAppPackage = activeDeliveryAppPackage
                )

                Surface(
                    onClick = { requestMicAndOpenWispr() },
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 54.dp)
                        .testTag("open_wispr_orb_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.RecordVoiceOver,
                                    contentDescription = "Open full-screen voice mode",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Column {
                                Text(
                                    text = "Big Voice Screen",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Easy hands-free screen while riding",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        HudStatusPill(
                            text = "Open",
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
        }

        // 2. Priority Contextual Banners (10s Auto-Accept Undo, Voice Confirmation, Status)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {

                AnimatedVisibility(
                    visible = autoAcceptUndo != null,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    autoAcceptUndo?.let { undo ->
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("auto_accept_undo_banner")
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
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Auto-Accepted (${undo.secondsRemaining}s left to undo)",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                        Text(
                                            text = "Say \"Undo\" or tap Undo for ${undo.orderTitle}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Button(
                                        onClick = onUndoAutoAccept,
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .heightIn(min = 56.dp)
                                            .testTag("undo_auto_accept_button")
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null)
                                        Spacer(Modifier.width(4.dp))
                                        Text("Undo")
                                    }
                                }
                                AnimatedHudGaugeBar(
                                    progress = undo.secondsRemaining / 10f,
                                    fillColor = MaterialTheme.colorScheme.primary,
                                    trackColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.4f),
                                    height = 6.dp
                                )
                            }
                        }
                    }
                }

                AnimatedVisibility(
                    visible = pendingConfirmation != null,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    pendingConfirmation?.let { pending ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                            border = BorderStroke(2.dp, MaterialTheme.colorScheme.secondary),
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("voice_confirmation_card")
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                HudStatusPill(
                                    text = "Voice Confirmation Required · Say Yes or No",
                                    containerColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.2f),
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    pulseDot = true
                                )
                                Text(
                                    text = pending.spokenPrompt,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = onCancelPendingVoice,
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(56.dp)
                                            .testTag("confirm_voice_no_button")
                                    ) {
                                        Icon(Icons.Default.Close, contentDescription = null)
                                        Spacer(Modifier.width(6.dp))
                                        Text("No")
                                    }
                                    Button(
                                        onClick = onConfirmPendingVoice,
                                        shape = RoundedCornerShape(14.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.secondary,
                                            contentColor = MaterialTheme.colorScheme.onSecondary
                                        ),
                                        modifier = Modifier
                                            .weight(1.4f)
                                            .height(56.dp)
                                            .testTag("confirm_voice_yes_button")
                                    ) {
                                        Icon(Icons.Default.Check, contentDescription = null)
                                        Spacer(Modifier.width(6.dp))
                                        Text("Yes · ${pending.buttonLabel}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }

                AnimatedVisibility(
                    visible = banner != null,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    banner?.let { msg ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (msg.isAlert) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = msg.text,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    color = if (msg.isAlert) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = onDismissBanner,
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(Icons.Default.Close, contentDescription = "Dismiss message")
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2b. Live Shift Situation Planner Strip & Smart Customer Chat Suggestion
        item {
            val planColor = when (situationPlan.severity) {
                SituationSeverity.CRITICAL -> MaterialTheme.colorScheme.error
                SituationSeverity.CAUTION -> MaterialTheme.colorScheme.primary
                SituationSeverity.INFO -> MaterialTheme.colorScheme.secondary
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = planColor.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, planColor.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("situation_planner_card")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = if (situationPlan.severity == SituationSeverity.CRITICAL) Icons.Default.Warning else Icons.Default.Info,
                            contentDescription = null,
                            tint = planColor,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = situationPlan.headline,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = planColor
                            )
                            Text(
                                text = situationPlan.recommendation,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                AnimatedVisibility(
                    visible = lastClassifiedChat != null,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    lastClassifiedChat?.let { classified ->
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("classified_customer_chat_card")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Customer Chat · ${classified.category.badge}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.tertiary
                                    )
                                    Text(
                                        text = "Suggested reply: \"${classified.suggestedReplyText}\"",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                FilledTonalButton(
                                    onClick = onSendSuggestedChatReply,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("send_suggested_reply_button")
                                ) {
                                    Text("Reply")
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. Dedicated Hands-Free Voice Control Module
        item {
            val isVoiceAiProcessing = aiState is AiResponseState.Loading ||
                aiState is AiResponseState.Streaming ||
                translationState.isTranslating
            StaggeredHudReveal(index = 0) {
                VoiceControlModuleCard(
                    language = language,
                    assistantName = wakeDisplayName,
                    wakeWordEnabled = profile.wakeWordEnabled,
                    voiceState = voiceState,
                    continuousVoiceMode = continuousVoiceMode,
                    voiceControlMode = voiceControlMode,
                    rmsDb = rmsDb,
                    partialTranscript = partialTranscript,
                    voiceError = voiceError,
                    offlineSpeechPackHint = offlineSpeechPackHint,
                    lastVoiceCommand = lastVoiceCommand,
                    navigationTarget = navigationTarget,
                    hasActiveOrder = activeOrder != null,
                    phraseBank = voicePhraseBank,
                    isForegroundActive = isVoiceForegroundActive,
                    isAiProcessing = isVoiceAiProcessing,
                    onMicClick = { requestMicAndListen(VoiceControlMode.GENERAL) },
                    onTodayAnalysisClick = onAnalyzeToday,
                    onReadBriefClick = onReadBrief,
                    onStartNavigationClick = onStartNavigation,
                    onAiSupportMicClick = { requestMicAndListen(VoiceControlMode.AI_SUPPORT) },
                    onStopSpeaking = onStopSpeaking,
                    onToggleForeground = { toggleForegroundHandsFree(it) },
                    onUpdateAssistantWake = onUpdateAssistantWake,
                    voiceMatchEnabled = profile.voiceMatchEnabled,
                    roadNoiseLevel = profile.roadNoiseSuppressionLevel,
                    liveScreenBadge = liveScreenBadge,
                    onUpdateVoiceMatch = onUpdateVoiceMatch
                )
            }
        }

        // 4. Active Order Brief Card (Smooth transition between Ready & Live Order)
        item {
            StaggeredHudReveal(index = 1) {
                AnimatedContent(
                    targetState = activeOrder,
                    transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(140)) },
                    label = "active_order_transition"
                ) { order ->
                    if (order == null) {
                        EmptyOrderCockpitCard(
                            wakeName = wakeDisplayName,
                            connectorLive = connectorState.notificationListenerEnabled && connectorState.accessibilityEnabled,
                            overlayEnabled = connectorState.overlayEnabled,
                            onAnalyzeToday = onAnalyzeToday,
                            onOpenConnectorTab = onOpenConnectorTab
                        )
                    } else {
                        ActiveOrderBriefCard(
                            order = order,
                            profile = profile,
                            competitionAssessment = competitionAssessment,
                            onRequestConfirmedAction = onRequestConfirmedOrderAction,
                            onDirectPickedUp = onDirectPickedUpAction,
                            onReadBrief = onReadBrief,
                            onCheckCompetition = onCheckCompetition
                        )
                    }
                }
            }
        }

        // 4a. 7-Stage Hands-Free Ride Flow + 3-Milestone Customer Updates + Multi-Order Queue
        if (rideLifecycle != null) {
            item {
                StaggeredHudReveal(index = 2) {
                    RideLifecycleCard(
                        snapshot = rideLifecycle,
                        onPrimaryStageAction = onPrimaryRideStageAction,
                        onSpeakProfitBrief = onSpeakRideProfitBrief,
                        onNavigateTwoWheeler = onStartNavigation,
                        onMessageStore = onMessageStore,
                        onMessageCustomer = onMessageCustomer,
                        onCallCustomer = onCallCustomer
                    )
                }
            }
        }

        item {
            StaggeredHudReveal(index = 2) {
                DeliveryMilestoneAssistantCard(
                    activePrompt = activeMilestonePrompt,
                    availableBriefing = availableDeliveriesBriefing,
                    isRecordingAudioNote = isRecordingAudioNote,
                    audioTranscriptState = audioTranscriptState,
                    hasActiveOrder = activeOrder != null,
                    onTriggerMilestone = onTriggerMilestone,
                    onApproveMilestoneMessage = onApproveMilestoneMessage,
                    onDismissMilestonePrompt = onDismissMilestonePrompt,
                    onCallCustomerAlert = onCallCustomer,
                    onTransferCustomerCall = onTransferCustomerCall,
                    onTellAvailableDeliveries = onTellAvailableDeliveries,
                    onToggleAudioRecordForMessage = { withMicPermission { onToggleAudioRecordForMessage() } }
                )
            }
        }

        if (rankedOffers.isNotEmpty()) {
            item {
                StaggeredHudReveal(index = 2) {
                    MultiOrderQueueCard(
                        rankedOffers = rankedOffers,
                        selectedStrategy = selectedRankingStrategy,
                        onSelectStrategy = onSelectRankingStrategy,
                        onNavigateOrder = onNavigateOrder,
                        onSelectOrderBrief = onSelectOrderBrief
                    )
                }
            }
        }

        // 4b. Structured AI Shift Coach Card (Gemini JSON Schema + Offline Fallback)
        item {
            StaggeredHudReveal(index = 2) {
                AiShiftCoachCard(
                    state = shiftCoachState,
                    onRefresh = onRefreshAiShiftCoach,
                    onSpeakAdvice = onSpeakAiShiftCoach
                )
            }
        }

        // 5. Ask Rider Bol (Multi-turn Gemini AI + Grounding/Lite Model Selector + Auto-Mic)
        item {
            StaggeredHudReveal(index = 3) {
                GeminiOrderQaCard(
                    aiState = aiState,
                    aiModelMode = aiModelMode,
                    onSelectAiModelMode = onSelectAiModelMode,
                    copilotHistory = copilotHistory,
                    questionInput = questionInput,
                    onQuestionChange = { questionInput = it },
                    onAsk = { q ->
                        onAskQuestion(q)
                        questionInput = ""
                    },
                    onSpeakChip = { chipQuestion -> onAskQuestion(chipQuestion) },
                    onClearHistory = onClearCopilotHistory
                )
            }
        }

        // 6. Customer Contact & Live Two-Way Voice Interpreter Card
        item {
            StaggeredHudReveal(index = 3) {
                CustomerContactAndTranslationCard(
                    language = language,
                    customerLanguage = customerLanguage,
                    isCustomerVoiceListening = isCustomerVoiceListening,
                    isRiderReplyVoiceListening = isRiderReplyVoiceListening,
                    translationState = translationState,
                    riderChatInput = riderChatInput,
                    onRiderChatChange = { riderChatInput = it },
                    customerReplyInput = customerReplyInput,
                    onCustomerReplyChange = { customerReplyInput = it },
                    onCallCustomer = onCallCustomer,
                    onQuickReply = onQuickReply,
                    onSelectCustomerLanguage = onSelectCustomerLanguage,
                    onListenCustomerVoice = { withMicPermission { onListenCustomerVoice() } },
                    onListenRiderReplyVoice = { withMicPermission { onListenRiderReplyVoice() } },
                    onTranslateToCustomer = {
                        onTranslateToCustomer(riderChatInput)
                        riderChatInput = ""
                    },
                    onTranslateFromCustomer = { onTranslateFromCustomer(customerReplyInput) }
                )
            }
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun EmptyOrderCockpitCard(
    wakeName: String,
    connectorLive: Boolean,
    overlayEnabled: Boolean,
    onAnalyzeToday: () -> Unit,
    onOpenConnectorTab: () -> Unit
) {
    val allReady = connectorLive && overlayEnabled
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.DirectionsBike,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
            }
            Text(
                text = if (allReady) "Waiting for Next Order" else "Connect Your Delivery Apps",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Text(
                text = if (allReady) {
                    "Open any connected app above — Rider Bol will float cleanly on top and read new orders aloud."
                } else {
                    "Link Zomato, Swiggy, Blinkit, Zepto, or Rapido so Rider Bol reads orders and floats above them."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Button(
                onClick = onAnalyzeToday,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("analyze_today_primary_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Hear Today's Summary", style = MaterialTheme.typography.titleMedium)
            }
            if (!allReady) {
                OutlinedButton(
                    onClick = onOpenConnectorTab,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("empty_connect_apps_button")
                ) {
                    Icon(Icons.Default.Layers, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Connect Delivery Apps")
                }
            }
        }
    }
}

@Composable
private fun ActiveOrderBriefCard(
    order: OrderRecordEntity,
    profile: RiderProfileEntity,
    competitionAssessment: CompetitionAssessment?,
    onRequestConfirmedAction: (RiderAppAction, OrderStatus) -> Unit,
    onDirectPickedUp: () -> Unit,
    onReadBrief: () -> Unit,
    onCheckCompetition: () -> Unit
) {
    val status = OrderStatus.fromName(order.status)
    val meetsRule = order.netPayInr >= profile.autoAcceptMinNetPayInr && order.distanceKm <= profile.autoAcceptMaxKm

    val stepIdx = when (status) {
        OrderStatus.INCOMING, OrderStatus.DECLINED -> 0
        OrderStatus.ACCEPTED -> 1
        OrderStatus.PICKED_UP -> 2
        OrderStatus.DELIVERED -> 3
    }
    val completedSteps = when (status) {
        OrderStatus.INCOMING, OrderStatus.DECLINED -> 0
        OrderStatus.ACCEPTED -> 1
        OrderStatus.PICKED_UP -> 2
        OrderStatus.DELIVERED -> 4
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        border = BorderStroke(1.5.dp, if (meetsRule) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Top badges row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                HudStatusPill(
                    text = order.platformName,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
                HudStatusPill(
                    text = if (meetsRule) "Meets Target · ${status.label}" else status.label,
                    icon = if (meetsRule) Icons.Default.Check else null,
                    containerColor = if (meetsRule) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                    contentColor = if (meetsRule) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface
                )
            }

            // Order lifecycle stepper
            HudStepTracker(
                steps = listOf("Offer", "Accepted", "Picked Up", "Delivered"),
                currentStepIndex = stepIdx,
                completedCount = completedSteps
            )

            // Restaurant + Route
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = order.restaurantName,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Route,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "${order.pickupArea} → ${order.dropArea}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Hero Net Profit & Trip Breakdown Strip (perfectly balanced, zero cramped wrapping)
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
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "NET AFTER FUEL",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary,
                            fontWeight = FontWeight.Bold
                        )
                        AnimatedHudNumber(
                            targetValue = order.netPayInr.roundToInt(),
                            prefix = "₹",
                            style = MaterialTheme.typography.displayMedium,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CompactMetricPill("Gross", "₹${order.grossPayInr.roundToInt()}")
                            CompactMetricPill("Fuel", "-₹${order.fuelCostInr.roundToInt()}")
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CompactMetricPill("Dist", "${order.distanceKm} km")
                            CompactMetricPill("ETA", "${order.estimatedMinutes} min")
                        }
                    }
                }
            }

            // Deterministic Competition Score Meter + Route Insights
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Traffic: ${order.trafficLevel} • ${order.competingRidersCount} competing",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (order.trafficLevel == "Heavy") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary
                        )
                        if (competitionAssessment != null) {
                            val (bg, fg) = when (competitionAssessment.verdict) {
                                CompetitionVerdict.ACCEPT_NOW -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
                                CompetitionVerdict.EVALUATE -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
                                CompetitionVerdict.SKIP_WAIT -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
                            }
                            HudStatusPill(
                                text = "${competitionAssessment.score}/100 · ${competitionAssessment.verdict.label}",
                                containerColor = bg,
                                contentColor = fg
                            )
                        }
                    }

                    if (competitionAssessment != null) {
                        val barColor = when (competitionAssessment.verdict) {
                            CompetitionVerdict.ACCEPT_NOW -> MaterialTheme.colorScheme.secondary
                            CompetitionVerdict.EVALUATE -> MaterialTheme.colorScheme.primary
                            CompetitionVerdict.SKIP_WAIT -> MaterialTheme.colorScheme.error
                        }
                        AnimatedHudGaugeBar(
                            progress = competitionAssessment.score / 100f,
                            fillColor = barColor,
                            height = 7.dp
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.LocalDining,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "On route: ${order.restaurantsOnRoute}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Secondary Audio Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = onReadBrief,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(56.dp)
                        .testTag("read_order_brief_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Speak Brief", maxLines = 1)
                }
                FilledTonalButton(
                    onClick = onCheckCompetition,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(56.dp)
                        .testTag("competition_advice_button")
                ) {
                    Icon(Icons.Default.Groups, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Explain Score", maxLines = 1)
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Primary Order State Actions (58dp gloved touch targets)
            AnimatedContent(
                targetState = status,
                transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(140)) },
                label = "order_action_buttons"
            ) { currentStatus ->
                when (currentStatus) {
                    OrderStatus.INCOMING -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onRequestConfirmedAction(RiderAppAction.DECLINE, OrderStatus.DECLINED) },
                                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.error),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(58.dp)
                                    .testTag("decline_order_button")
                            ) {
                                Icon(Icons.Default.Close, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Decline", style = MaterialTheme.typography.titleMedium)
                            }
                            Button(
                                onClick = { onRequestConfirmedAction(RiderAppAction.ACCEPT, OrderStatus.ACCEPTED) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.secondary,
                                    contentColor = MaterialTheme.colorScheme.onSecondary
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1.35f)
                                    .height(58.dp)
                                    .testTag("accept_order_button")
                            ) {
                                Icon(Icons.Default.Check, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Accept Order", style = MaterialTheme.typography.titleMedium)
                            }
                        }
                    }
                    OrderStatus.ACCEPTED -> {
                        Button(
                            onClick = onDirectPickedUp,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(58.dp)
                                .testTag("picked_up_button")
                        ) {
                            Icon(Icons.Default.ShoppingBag, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Mark Picked Up", style = MaterialTheme.typography.titleMedium)
                        }
                    }
                    OrderStatus.PICKED_UP -> {
                        Button(
                            onClick = { onRequestConfirmedAction(RiderAppAction.DELIVERED, OrderStatus.DELIVERED) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary,
                                contentColor = MaterialTheme.colorScheme.onSecondary
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(58.dp)
                                .testTag("delivered_button")
                        ) {
                            Icon(Icons.Default.DoneAll, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Mark Delivered (+₹${order.netPayInr.roundToInt()} Net)", style = MaterialTheme.typography.titleMedium)
                        }
                    }
                    else -> {
                        Text(
                            text = "Order ${currentStatus.label}. Standing by for your next incoming delivery order.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactMetricPill(label: String, value: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun GeminiOrderQaCard(
    aiState: AiResponseState,
    aiModelMode: RiderAiModelMode,
    onSelectAiModelMode: (RiderAiModelMode) -> Unit,
    copilotHistory: List<CopilotChatTurn>,
    questionInput: String,
    onQuestionChange: (String) -> Unit,
    onAsk: (String) -> Unit,
    onSpeakChip: (String) -> Unit,
    onClearHistory: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            HudSectionHeader(
                title = "Rider Bol AI Co-Pilot",
                subtitle = "Answers aloud & opens mic automatically for follow-ups",
                icon = Icons.Default.AutoAwesome,
                accent = MaterialTheme.colorScheme.primary,
                trailing = {
                    if (copilotHistory.isNotEmpty()) {
                        TextButton(
                            onClick = onClearHistory,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("clear_copilot_history_button")
                        ) {
                            Text("Clear", style = MaterialTheme.typography.labelLarge)
                        }
                    } else {
                        HudStatusPill(
                            text = aiModelMode.badge,
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            )

            // AI Engine Mode Selector: Gemini 3.8 Flash + Google Search vs Gemini 3.5 Flash-Lite
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                RiderAiModelMode.entries.forEach { mode ->
                    val selected = mode == aiModelMode
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectAiModelMode(mode) },
                        label = { Text("${mode.label} · ${mode.badge}", maxLines = 1) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("ai_model_mode_${mode.name.lowercase()}")
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    "Worth taking after fuel?",
                    "How is traffic & time?",
                    "Accept or wait?",
                    "Best earning tip now?"
                ).forEachIndexed { idx, prompt ->
                    AssistChip(
                        onClick = { onSpeakChip(prompt) },
                        label = { Text(prompt, style = MaterialTheme.typography.labelMedium) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("ai_quick_prompt_$idx")
                    )
                }
            }

            if (copilotHistory.size >= 2) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    copilotHistory.takeLast(2).forEach { turn ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (turn.isUser) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = (if (turn.isUser) "You: " else "Rider Bol: ") + turn.text,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
            }

            AnimatedContent(
                targetState = aiState,
                transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(120)) },
                label = "ai_answer_state"
            ) { state ->
                when (state) {
                    AiResponseState.Idle -> {
                        Text(
                            text = "Speak or tap a question above to hear clear advice in your language — mic re-opens automatically after every reply.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    AiResponseState.Loading -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(vertical = 4.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.5.dp)
                            Text("Preparing spoken answer…", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    is AiResponseState.Streaming -> {
                        Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.tertiaryContainer) {
                            Text(
                                text = state.text,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp)
                            )
                        }
                    }
                    is AiResponseState.Success -> {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f))
                        ) {
                            Text(
                                text = state.text,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp)
                            )
                        }
                    }
                    is AiResponseState.Error -> {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!state.offlineFallbackText.isNullOrBlank()) {
                                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                                    Text(
                                        text = "Offline Summary: ${state.offlineFallbackText}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp)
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
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = questionInput,
                    onValueChange = onQuestionChange,
                    placeholder = { Text("Ask about pay, fuel, route…") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("ai_question_input")
                )
                IconButton(
                    onClick = { if (questionInput.isNotBlank()) onAsk(questionInput) },
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.primary)
                        .testTag("ai_ask_send_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Send,
                        contentDescription = "Ask Rider Bol AI",
                        tint = MaterialTheme.colorScheme.onPrimary
                    )
                }
            }
        }
    }
}

@Composable
private fun CustomerContactAndTranslationCard(
    language: RiderLanguage,
    customerLanguage: RiderLanguage,
    isCustomerVoiceListening: Boolean,
    isRiderReplyVoiceListening: Boolean,
    translationState: TranslationExchangeState,
    riderChatInput: String,
    onRiderChatChange: (String) -> Unit,
    customerReplyInput: String,
    onCustomerReplyChange: (String) -> Unit,
    onCallCustomer: () -> Unit,
    onQuickReply: (String) -> Unit,
    onSelectCustomerLanguage: (RiderLanguage) -> Unit,
    onListenCustomerVoice: () -> Unit,
    onListenRiderReplyVoice: () -> Unit,
    onTranslateToCustomer: () -> Unit,
    onTranslateFromCustomer: () -> Unit
) {
    val riderShortLang = language.englishName.substringBefore(" ")
    val customerShortLang = customerLanguage.englishName.substringBefore(" ")

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            HudSectionHeader(
                title = "Live Voice Interpreter & Chat",
                subtitle = "Customer ($customerShortLang) ↔ Rider ($riderShortLang) · Speaks aloud both ways",
                icon = Icons.Default.Translate,
                accent = MaterialTheme.colorScheme.primary,
                trailing = {
                    FilledTonalButton(
                        onClick = onCallCustomer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("masked_call_customer_button")
                    ) {
                        Icon(Icons.Default.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Call")
                    }
                }
            )

            // Customer Language Picker
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "CUSTOMER'S LANGUAGE",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    RiderLanguage.entries.forEach { lang ->
                        FilterChip(
                            selected = lang == customerLanguage,
                            onClick = { onSelectCustomerLanguage(lang) },
                            label = {
                                Text(
                                    text = "${lang.nativeName} · ${lang.englishName.substringBefore(" ")}",
                                    style = MaterialTheme.typography.labelMedium
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("customer_lang_${lang.code}")
                        )
                    }
                }
            }

            // Live Two-Way Voice Interpreter Buttons (Customer -> Rider & Rider -> Customer)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onListenCustomerVoice,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isCustomerVoiceListening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        contentColor = if (isCustomerVoiceListening) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 58.dp)
                        .testTag("listen_customer_voice_button")
                ) {
                    Icon(Icons.Default.Mic, contentDescription = "Listen to customer voice", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Column {
                        Text(
                            text = if (isCustomerVoiceListening) "Listening…" else "Listen Customer",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "$customerShortLang → $riderShortLang",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1
                        )
                    }
                }

                FilledTonalButton(
                    onClick = onListenRiderReplyVoice,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = if (isRiderReplyVoiceListening) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = if (isRiderReplyVoiceListening) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 58.dp)
                        .testTag("speak_rider_reply_voice_button")
                ) {
                    Icon(Icons.Default.RecordVoiceOver, contentDescription = "Speak rider reply to customer", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Column {
                        Text(
                            text = if (isRiderReplyVoiceListening) "Listening…" else "Speak Reply",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "$riderShortLang → $customerShortLang",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1
                        )
                    }
                }
            }

            AnimatedVisibility(visible = translationState.lastRiderTranslatedBack.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Customer said (in ${language.nativeName}):",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            text = translationState.lastRiderTranslatedBack,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }

            AnimatedVisibility(visible = translationState.lastCustomerTranslated.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Your reply (in ${customerLanguage.nativeName}):",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = translationState.lastCustomerTranslated,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            AnimatedVisibility(visible = translationState.isTranslating) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text("Translating & speaking…", style = MaterialTheme.typography.bodySmall)
                }
            }

            AnimatedVisibility(visible = translationState.errorMessage != null) {
                translationState.errorMessage?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Text(
                text = "ONE-TAP QUICK REPLIES",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.Bold
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                language.quickReplies.forEach { phrase ->
                    FilledTonalButton(
                        onClick = { onQuickReply(phrase.id) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("quick_reply_${phrase.id}")
                    ) {
                        Text("${phrase.riderLabel} · ${phrase.englishText}", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = riderChatInput,
                    onValueChange = onRiderChatChange,
                    label = { Text("Type in ${language.nativeName} → $customerShortLang") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("rider_translate_input")
                )
                IconButton(
                    onClick = onTranslateToCustomer,
                    modifier = Modifier
                        .size(54.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.primary)
                        .testTag("translate_to_customer_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Translate,
                        contentDescription = "Translate for customer",
                        tint = MaterialTheme.colorScheme.onPrimary
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = customerReplyInput,
                    onValueChange = onCustomerReplyChange,
                    label = { Text("Paste customer text → Speak in ${language.nativeName}") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("customer_reply_input")
                )
                IconButton(
                    onClick = onTranslateFromCustomer,
                    modifier = Modifier
                        .size(54.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .testTag("translate_from_customer_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = "Translate customer message aloud",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}
