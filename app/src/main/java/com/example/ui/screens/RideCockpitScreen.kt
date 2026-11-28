package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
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
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DirectionsBike
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Headset
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocalDining
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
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
import com.example.core.RiderLanguage
import com.example.data.OrderRecordEntity
import com.example.data.OrderStatus
import com.example.data.RiderProfileEntity
import com.example.ui.AutoAcceptUndoWindow
import com.example.ui.CockpitBannerMessage
import com.example.ui.ConnectorPermissionState
import com.example.ui.PendingVoiceConfirmation
import com.example.ui.TranslationExchangeState
import com.example.ui.VoiceCommandFeedback
import com.example.ui.VoiceControlMode
import com.example.ui.components.AnimatedHudGaugeBar
import com.example.ui.components.AnimatedHudNumber
import com.example.ui.components.ConnectedAppsSyncBar
import com.example.ui.components.HudSectionHeader
import com.example.ui.components.HudStatusPill
import com.example.ui.components.HudStepTracker
import com.example.ui.components.StaggeredHudReveal
import com.example.ui.components.VoiceControlModuleCard
import com.example.voice.AiResponseState
import com.example.voice.ContinuousVoiceMode
import com.example.voice.IntentPhraseBank
import com.example.voice.VoiceState
import kotlin.math.roundToInt

@Composable
fun RideCockpitScreen(
    profile: RiderProfileEntity,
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
    pendingConfirmation: PendingVoiceConfirmation?,
    autoAcceptUndo: AutoAcceptUndoWindow?,
    aiState: AiResponseState,
    translationState: TranslationExchangeState,
    connectorState: ConnectorPermissionState,
    banner: CockpitBannerMessage?,
    onToggleListening: () -> Unit,
    onStartAiSupportVoice: () -> Unit,
    onStartNavigation: () -> Unit,
    onStopSpeaking: () -> Unit,
    onToggleForegroundService: (Boolean) -> Unit,
    onUpdateAssistantWake: (String, Boolean) -> Unit,
    onLoadSampleOrder: () -> Unit,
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
    onTranslateToCustomer: (String) -> Unit,
    onTranslateFromCustomer: (String) -> Unit,
    onSendSuggestedChatReply: () -> Unit,
    onOpenConnectorTab: () -> Unit,
    onOpenWisprOverlay: () -> Unit,
    onTriggerSos: () -> Unit,
    onDismissBanner: () -> Unit
) {
    val context = LocalContext.current
    val language = RiderLanguage.fromCode(profile.languageCode)
    var questionInput by remember { mutableStateOf("") }
    var riderChatInput by remember { mutableStateOf("") }
    var customerReplyInput by remember(activeOrder?.id, activeOrder?.customerLastMessage) {
        mutableStateOf(activeOrder?.customerLastMessage.orEmpty())
    }

    var pendingMicMode by remember { mutableStateOf(VoiceControlMode.GENERAL) }
    val navigationTarget = remember(activeOrder, profile.cityName, profile.vehicleMode) {
        NavigationRouteHelper.resolveTarget(activeOrder, profile)
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            if (pendingMicMode == VoiceControlMode.AI_SUPPORT) onStartAiSupportVoice() else onToggleListening()
        }
    }

    val fgsPermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val micGranted = grants[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (micGranted) onToggleForegroundService(true)
    }

    val wisprMicPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) onOpenWisprOverlay()
    }

    fun requestMicAndOpenWispr() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            onOpenWisprOverlay()
        } else {
            wisprMicPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    fun requestMicAndListen(mode: VoiceControlMode = VoiceControlMode.GENERAL) {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            if (mode == VoiceControlMode.AI_SUPPORT) onStartAiSupportVoice() else onToggleListening()
        } else {
            pendingMicMode = mode
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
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
        // 1. Clean HUD Top Bar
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
                        text = "Hi ${profile.name.ifBlank { "Rider" }}",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${language.nativeName} • ${profile.cityName}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalButton(
                        onClick = onLoadSampleOrder,
                        contentPadding = PaddingValues(horizontal = 14.dp),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .heightIn(min = 56.dp)
                            .testTag("load_sample_order_button")
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Test Order", style = MaterialTheme.typography.labelLarge, maxLines = 1)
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
                            .heightIn(min = 56.dp)
                            .testTag("sos_button")
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = "Emergency SOS", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("SOS", style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                }
            }
        }

        // 1b. Connected Delivery Apps Live Sync Bar + Full-Screen Liquid Orb Quick Trigger
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ConnectedAppsSyncBar(
                    profile = profile,
                    connectorLive = connectorState.notificationListenerEnabled && connectorState.accessibilityEnabled,
                    onOpenConnectorTab = onOpenConnectorTab
                )

                Surface(
                    onClick = { requestMicAndOpenWispr() },
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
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
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AutoAwesome,
                                    contentDescription = "Launch full-screen Wispr Voice Orb",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Column {
                                Text(
                                    text = "Full-Screen ${profile.assistantName.ifBlank { "Diya" }} Live Orb",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Text(
                                    text = "Zero-touch voice mode with auto-mic handoff",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                )
                            }
                        }
                        HudStatusPill(
                            text = "LIVE ORB",
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            pulseDot = true
                        )
                    }
                }
            }
        }

        // 2. Priority Contextual Banners (Test Mode, 10s Auto-Accept Undo, Voice Confirmation, Toast)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AnimatedVisibility(
                    visible = activeOrder?.isSimulatedSample == true,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("test_mode_banner")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Science,
                                contentDescription = "Test mode active",
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "Test Mode — simulated order for trying voice briefs, confirmations, AI & translation safely.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                    }
                }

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
            StaggeredHudReveal(index = 0) {
                VoiceControlModuleCard(
                    language = language,
                    assistantName = profile.assistantName,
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
                    onMicClick = { requestMicAndListen(VoiceControlMode.GENERAL) },
                    onReadBriefClick = onReadBrief,
                    onStartNavigationClick = onStartNavigation,
                    onAiSupportMicClick = { requestMicAndListen(VoiceControlMode.AI_SUPPORT) },
                    onStopSpeaking = onStopSpeaking,
                    onToggleForeground = { toggleForegroundHandsFree(it) },
                    onUpdateAssistantWake = onUpdateAssistantWake
                )
            }
        }

        // 4. Active Order Brief Card (Smooth transition between Empty & Order)
        item {
            StaggeredHudReveal(index = 1) {
                AnimatedContent(
                    targetState = activeOrder,
                    transitionSpec = { fadeIn(tween(240)) togetherWith fadeOut(tween(150)) },
                    label = "active_order_transition"
                ) { order ->
                    if (order == null) {
                        EmptyOrderCockpitCard(
                            connectorLive = connectorState.notificationListenerEnabled && connectorState.accessibilityEnabled,
                            onLoadSampleOrder = onLoadSampleOrder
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

        // 5. Ask Rider Bol (Gemini AI + Offline Fallback)
        item {
            StaggeredHudReveal(index = 2) {
                GeminiOrderQaCard(
                    aiState = aiState,
                    questionInput = questionInput,
                    onQuestionChange = { questionInput = it },
                    onAsk = { q ->
                        onAskQuestion(q)
                        questionInput = ""
                    },
                    onSpeakChip = { chipQuestion -> onAskQuestion(chipQuestion) }
                )
            }
        }

        // 6. Customer Contact & Two-Way Translation Card
        item {
            StaggeredHudReveal(index = 3) {
                CustomerContactAndTranslationCard(
                    language = language,
                    translationState = translationState,
                    riderChatInput = riderChatInput,
                    onRiderChatChange = { riderChatInput = it },
                    customerReplyInput = customerReplyInput,
                    onCustomerReplyChange = { customerReplyInput = it },
                    onCallCustomer = onCallCustomer,
                    onQuickReply = onQuickReply,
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
    connectorLive: Boolean,
    onLoadSampleOrder: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = RoundedCornerShape(20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.DirectionsBike,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(30.dp)
                )
            }
            Text(
                text = if (connectorLive) "Waiting for Live Delivery Alerts" else "Ready to Try Rider Bol?",
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center
            )
            Text(
                text = "Load a Test Order right now to hear a spoken net-pay brief, test voice confirmations, check the competition score, and try customer translation.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Button(
                onClick = onLoadSampleOrder,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .testTag("empty_load_sample_order_button")
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Load Test Order & Hear Brief", style = MaterialTheme.typography.titleMedium)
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
        border = BorderStroke(1.5.dp, if (meetsRule) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary),
        shape = RoundedCornerShape(22.dp),
        modifier = Modifier.animateContentSize(spring(dampingRatio = 0.85f))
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
                    Icon(Icons.Default.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp))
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
                            text = "Order ${currentStatus.label}. Load another Test Order or await next alert.",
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
    questionInput: String,
    onQuestionChange: (String) -> Unit,
    onAsk: (String) -> Unit,
    onSpeakChip: (String) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.animateContentSize(spring(dampingRatio = 0.85f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            HudSectionHeader(
                title = "Ask Rider Bol AI",
                subtitle = "Zero customer PII sent • Works with offline fallback",
                icon = Icons.Default.AutoAwesome,
                accent = MaterialTheme.colorScheme.tertiary
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    "Worth taking after fuel?",
                    "How is traffic & time?",
                    "Accept or wait?"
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

            AnimatedContent(
                targetState = aiState,
                transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(120)) },
                label = "ai_answer_state"
            ) { state ->
                when (state) {
                    AiResponseState.Idle -> {
                        Text(
                            text = "Speak or tap a question above to hear concise spoken advice in your language.",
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
    translationState: TranslationExchangeState,
    riderChatInput: String,
    onRiderChatChange: (String) -> Unit,
    customerReplyInput: String,
    onCustomerReplyChange: (String) -> Unit,
    onCallCustomer: () -> Unit,
    onQuickReply: (String) -> Unit,
    onTranslateToCustomer: () -> Unit,
    onTranslateFromCustomer: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.animateContentSize(spring(dampingRatio = 0.85f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            HudSectionHeader(
                title = "Customer Contact & Chat",
                subtitle = "Uses delivery app's Call & Chat buttons • Confirms before sending",
                icon = Icons.Default.Translate,
                accent = MaterialTheme.colorScheme.secondary,
                trailing = {
                    FilledTonalButton(
                        onClick = onCallCustomer,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .heightIn(min = 56.dp)
                            .testTag("masked_call_customer_button")
                    ) {
                        Icon(Icons.Default.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Call")
                    }
                }
            )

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
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .heightIn(min = 56.dp)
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
                    label = { Text("Speak/type in ${language.nativeName} → Customer") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("rider_translate_input")
                )
                IconButton(
                    onClick = onTranslateToCustomer,
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.secondary)
                        .testTag("translate_to_customer_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Translate,
                        contentDescription = "Translate for customer",
                        tint = MaterialTheme.colorScheme.onSecondary
                    )
                }
            }

            AnimatedVisibility(visible = translationState.lastCustomerTranslated.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = "Translated for Customer (say \"Yes\" to send):",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = translationState.lastCustomerTranslated,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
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
                    label = { Text("Customer reply → Read in ${language.nativeName}") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("customer_reply_input")
                )
                IconButton(
                    onClick = onTranslateFromCustomer,
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.tertiary)
                        .testTag("translate_from_customer_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.VolumeUp,
                        contentDescription = "Translate customer message aloud",
                        tint = MaterialTheme.colorScheme.onTertiary
                    )
                }
            }

            AnimatedVisibility(visible = translationState.lastRiderTranslatedBack.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "${language.nativeName}: ${translationState.lastRiderTranslatedBack}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            AnimatedVisibility(visible = translationState.isTranslating) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text("Translating…", style = MaterialTheme.typography.bodySmall)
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
        }
    }
}
