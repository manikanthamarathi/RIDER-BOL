package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.NavigationTarget
import com.example.core.RiderLanguage
import com.example.ui.VoiceCommandFeedback
import com.example.ui.VoiceControlMode
import com.example.voice.ContinuousVoiceMode
import com.example.voice.IntentPhraseBank
import com.example.voice.VoiceState
import com.example.voice.WakeWordMatcher

/**
 * Clean, easy-to-understand Blinkit-grade Voice Assistant card for riders.
 * Plain everyday wording, calm steady mic standby (zero idle flicker), and 4 big quick actions.
 */
@Composable
fun VoiceControlModuleCard(
    language: RiderLanguage,
    assistantName: String,
    wakeWordEnabled: Boolean,
    voiceState: VoiceState,
    continuousVoiceMode: ContinuousVoiceMode,
    voiceControlMode: VoiceControlMode,
    rmsDb: Float,
    partialTranscript: String,
    voiceError: String?,
    offlineSpeechPackHint: String?,
    lastVoiceCommand: VoiceCommandFeedback?,
    navigationTarget: NavigationTarget?,
    hasActiveOrder: Boolean,
    phraseBank: IntentPhraseBank?,
    isForegroundActive: Boolean,
    onMicClick: () -> Unit,
    onTodayAnalysisClick: () -> Unit,
    onReadBriefClick: () -> Unit,
    onStartNavigationClick: () -> Unit,
    onAiSupportMicClick: () -> Unit,
    onStopSpeaking: () -> Unit,
    @Suppress("UNUSED_PARAMETER") onToggleForeground: (Boolean) -> Unit,
    onUpdateAssistantWake: (String, Boolean) -> Unit,
    modifier: Modifier = Modifier,
    isAiProcessing: Boolean = false,
    voiceMatchEnabled: Boolean = true,
    roadNoiseLevel: Int = 2,
    liveScreenBadge: String? = null,
    onUpdateVoiceMatch: (Boolean, Int) -> Unit = { _, _ -> }
) {
    var showCommandGuide by rememberSaveable { mutableStateOf(false) }
    var showWakeCustomizer by rememberSaveable { mutableStateOf(false) }
    val displayName = assistantName.trim().ifBlank { WakeWordMatcher.DEFAULT_WAKE_NAME }
    var customWakeDraft by remember(displayName) { mutableStateOf(displayName) }

    val isSteadyStandby = isForegroundActive && continuousVoiceMode == ContinuousVoiceMode.WAKE_STANDBY
    val assistantState = resolveAssistantState(
        voiceState = voiceState,
        continuousVoiceMode = continuousVoiceMode,
        isForegroundActive = isForegroundActive,
        isAiProcessing = isAiProcessing
    )
    val isActivelyCapturing = assistantState != AssistantState.IDLE
    val isContinuouslyListening = isSteadyStandby || isActivelyCapturing
    val stateColors = rememberAnimatedVoiceStateColors(assistantState)

    val rmsNormalized = if (assistantState == AssistantState.LISTENING || rmsDb > 1.2f) {
        (rmsDb / 10f).coerceIn(0.18f, 1f)
    } else 0f

    val primaryColor = MaterialTheme.colorScheme.primary
    val activeAccent = stateColors.core
    val isAiListening = voiceState == VoiceState.LISTENING && voiceControlMode == VoiceControlMode.AI_SUPPORT

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(
            width = if (isActivelyCapturing) 1.75.dp else 1.dp,
            color = if (isActivelyCapturing) activeAccent else MaterialTheme.colorScheme.outlineVariant
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        shape = RoundedCornerShape(20.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("voice_control_module_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Color-coded Human Status Pill (Blue = Listening, Yellow = Processing, Green = Speaking)
            HudStatusPill(
                text = when {
                    assistantState == AssistantState.PROCESSING -> "Processing with AI…"
                    isAiListening -> "Listening to your question…"
                    assistantState == AssistantState.SPEAKING -> "Speaking in ${language.nativeName}"
                    voiceState == VoiceState.LISTENING -> "Listening in ${language.nativeName}…"
                    continuousVoiceMode == ContinuousVoiceMode.AWAITING_ACCEPT_DECLINE ->
                        "Say \"Accept\" or \"Decline\""
                    continuousVoiceMode == ContinuousVoiceMode.AWAKE_LISTENING ->
                        "$displayName is listening…"
                    isSteadyStandby && wakeWordEnabled ->
                        "Ready · Say \"$displayName\""
                    else -> "Voice Assistant · ${language.nativeName}"
                },
                containerColor = stateColors.container,
                contentColor = stateColors.onContainer,
                borderColor = if (isActivelyCapturing) activeAccent.copy(alpha = 0.45f) else Color.Transparent,
                pulseDot = isActivelyCapturing,
                icon = if (!isActivelyCapturing) Icons.Default.Mic else null
            )

            if (!liveScreenBadge.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                    modifier = Modifier.testTag("live_delivery_screen_badge")
                ) {
                    Text(
                        text = "Live Screen: $liveScreenBadge",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                }
            }

            // Animatable color-cycling pulse visualizer (Blue Listening / Yellow Processing / Green Speaking)
            VoicePulseVisualizer(
                state = assistantState,
                rmsNormalized = rmsNormalized,
                onClick = onMicClick,
                contentDescriptionText = "Tap to speak or say $displayName",
                isAiQuestionMode = isAiListening,
                canvasSize = 136.dp,
                orbSize = 80.dp,
                iconSize = 34.dp,
                orbTestTag = "voice_mic_orb"
            )

            VoiceEqualizerBars(
                active = isActivelyCapturing || rmsDb > 1.2f,
                rmsNormalized = when (assistantState) {
                    AssistantState.SPEAKING -> 0.72f
                    AssistantState.PROCESSING -> 0.52f
                    AssistantState.LISTENING -> maxOf(0.35f, rmsNormalized)
                    AssistantState.IDLE -> rmsNormalized
                },
                barColor = activeAccent
            )

            VoiceStateLegendRow(visualState = assistantState)

            Text(
                text = when {
                    assistantState == AssistantState.PROCESSING -> "$displayName is thinking…"
                    isAiListening -> "Ask anything in ${language.nativeName}"
                    continuousVoiceMode == ContinuousVoiceMode.AWAITING_ACCEPT_DECLINE ->
                        "Say \"Accept\" or \"Decline\" — hands-free"
                    continuousVoiceMode == ContinuousVoiceMode.AWAKE_LISTENING ->
                        "Go ahead, I'm listening…"
                    voiceState == VoiceState.LISTENING -> "Speak now in ${language.nativeName}…"
                    voiceState == VoiceState.SPEAKING -> "$displayName is speaking"
                    isContinuouslyListening && wakeWordEnabled ->
                        "Tap mic or say \"$displayName\""
                    else -> "Tap the mic to speak"
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )

            // Live Speech Bubble
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = if (isActivelyCapturing) BorderStroke(1.dp, activeAccent.copy(alpha = 0.35f)) else null,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = when {
                        assistantState == AssistantState.PROCESSING -> "Analyzing your request and preparing a spoken reply…"
                        partialTranscript.isNotBlank() -> "\"$partialTranscript\""
                        voiceState == VoiceState.SPEAKING -> "Mic opens automatically after reply finishes"
                        isContinuouslyListening -> "Try: \"$displayName, what's today's plan?\""
                        else -> language.listeningHint
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (partialTranscript.isNotBlank() || assistantState == AssistantState.PROCESSING) {
                        activeAccent
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                )
            }

            if (lastVoiceCommand != null) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("last_voice_command_pill")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "You said: \"${lastVoiceCommand.spokenText}\"",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = lastVoiceCommand.actionSummary,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = primaryColor,
                            maxLines = 1
                        )
                    }
                }
            }

            // 4 Clear, Simple Everyday Action Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                VoiceControlTile(
                    icon = Icons.Default.Analytics,
                    title = "Today",
                    subtitle = "Summary",
                    highlighted = false,
                    onClick = onTodayAnalysisClick,
                    contentDescription = "Hear today's earnings, weather, battery, and route",
                    modifier = Modifier
                        .weight(1f)
                        .testTag("voice_ctrl_today_analysis")
                )
                VoiceControlTile(
                    icon = Icons.AutoMirrored.Filled.VolumeUp,
                    title = "Order",
                    subtitle = if (hasActiveOrder) "Read" else "None",
                    highlighted = hasActiveOrder,
                    onClick = onReadBriefClick,
                    contentDescription = "Read active order aloud",
                    modifier = Modifier
                        .weight(1f)
                        .testTag("voice_ctrl_read_brief")
                )
                VoiceControlTile(
                    icon = Icons.Default.Navigation,
                    title = "Map",
                    subtitle = navigationTarget?.leg?.label ?: "Go",
                    highlighted = navigationTarget != null,
                    onClick = onStartNavigationClick,
                    contentDescription = "Start turn-by-turn navigation",
                    modifier = Modifier
                        .weight(1f)
                        .testTag("voice_ctrl_start_nav")
                )
                VoiceControlTile(
                    icon = Icons.AutoMirrored.Filled.HelpOutline,
                    title = "Ask",
                    subtitle = if (isAiListening) "Live" else "Help",
                    highlighted = isAiListening,
                    onClick = onAiSupportMicClick,
                    contentDescription = "Ask Rider Bol a question by voice",
                    modifier = Modifier
                        .weight(1f)
                        .testTag("voice_ctrl_ai_support")
                )
            }

            if (voiceState == VoiceState.SPEAKING) {
                OutlinedButton(
                    onClick = onStopSpeaking,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("stop_speaking_button")
                ) {
                    Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Stop Speaking")
                }
            }

            if (voiceError != null) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = voiceError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            if (offlineSpeechPackHint != null) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Info,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = offlineSpeechPackHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Clean Two-Option Utility Row ("What can I say?" + "Change Name")
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    onClick = { showCommandGuide = !showCommandGuide },
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("voice_commands_guide_toggle")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "What can I say?",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Icon(
                            imageVector = if (showCommandGuide) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = "Show voice commands",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Surface(
                    onClick = { showWakeCustomizer = !showWakeCustomizer },
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("wake_name_customizer_toggle")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = displayName,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Icon(
                            imageVector = if (showWakeCustomizer) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = "Rename assistant",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            AnimatedVisibility(visible = showCommandGuide) {
                val briefSample = phraseBank?.readBrief?.firstOrNull() ?: "Read order"
                val navSample = phraseBank?.navigate?.firstOrNull() ?: "Start navigation"
                val acceptSample = phraseBank?.accept?.firstOrNull() ?: "Accept"
                val declineSample = phraseBank?.decline?.firstOrNull() ?: "Decline"
                val leaveSample = phraseBank?.leavingHome?.firstOrNull() ?: "I'm leaving"

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CommandSampleRow("Wake up", "\"$displayName\"")
                        CommandSampleRow("Scan screen", "\"Which screen is this?\"")
                        CommandSampleRow("Nearby store", "\"Which store is near?\"")
                        CommandSampleRow("Duty toggle", "\"Go online\" / \"Go offline\"")
                        CommandSampleRow("Today's plan", "\"$displayName what's today's things\"")
                        CommandSampleRow("Translate", "\"$displayName translate customer\"")
                        CommandSampleRow("Order action", "\"$acceptSample\" / \"$declineSample\"")
                        CommandSampleRow("Order details", "\"$briefSample\"")
                        CommandSampleRow("Leaving home", "\"$leaveSample\"")
                        CommandSampleRow("Directions", "\"$navSample\"")
                    }
                }
            }

            AnimatedVisibility(visible = showWakeCustomizer) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = customWakeDraft,
                        onValueChange = { customWakeDraft = it.take(24) },
                        label = { Text("Assistant Name (default: Rider Bol)") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("custom_wake_name_input")
                    )
                    Text(
                        text = "Road-Noise Voice Match",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val levels = listOf(1 to "Balanced", 2 to "Street", 3 to "Highway")
                        for ((lvl, label) in levels) {
                            val selected = voiceMatchEnabled && roadNoiseLevel == lvl
                            Surface(
                                onClick = { onUpdateVoiceMatch(true, lvl) },
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(
                                    width = 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("noise_level_chip_$lvl")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                customWakeDraft = WakeWordMatcher.DEFAULT_WAKE_NAME
                                onUpdateAssistantWake(WakeWordMatcher.DEFAULT_WAKE_NAME, true)
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                        ) {
                            Text("Reset")
                        }
                        Button(
                            onClick = {
                                val clean = customWakeDraft.trim().ifBlank { WakeWordMatcher.DEFAULT_WAKE_NAME }
                                onUpdateAssistantWake(clean, true)
                                showWakeCustomizer = false
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("save_wake_name_button")
                        ) {
                            Text("Save")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceControlTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    highlighted: Boolean,
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier
) {
    val accent = MaterialTheme.colorScheme.primary
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = if (highlighted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(
            width = 1.dp,
            color = if (highlighted) accent.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = modifier.heightIn(min = 72.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (highlighted) accent else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(21.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = if (highlighted) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CommandSampleRow(label: String, sample: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = sample,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f)
        )
    }
}
