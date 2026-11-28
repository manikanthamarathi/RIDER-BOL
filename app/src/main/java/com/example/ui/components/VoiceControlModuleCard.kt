package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headset
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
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
 * Dedicated hands-free Voice Control Module for the Helmet HUD cockpit.
 * Supports:
 * - Zero-Touch Wake Word ("Just say her name" e.g., "Hey Diya") via Foreground Service
 * - Continuous Accept / Decline listening with live persistent notification
 * - One-tap gloved triggers for Order Brief, Navigation, and AI Support mic
 */
@OptIn(ExperimentalLayoutApi::class)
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
    onReadBriefClick: () -> Unit,
    onStartNavigationClick: () -> Unit,
    onAiSupportMicClick: () -> Unit,
    onStopSpeaking: () -> Unit,
    onToggleForeground: (Boolean) -> Unit,
    onUpdateAssistantWake: (String, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var showCommandGuide by rememberSaveable { mutableStateOf(false) }
    var showWakeCustomizer by rememberSaveable { mutableStateOf(false) }

    val displayName = assistantName.ifBlank { "Diya" }
    val isContinuouslyListening = isForegroundActive && (
        continuousVoiceMode == ContinuousVoiceMode.WAKE_STANDBY ||
            continuousVoiceMode == ContinuousVoiceMode.AWAKE_LISTENING ||
            continuousVoiceMode == ContinuousVoiceMode.AWAITING_ACCEPT_DECLINE
        )
    val isVisuallyActive = voiceState != VoiceState.IDLE || isContinuouslyListening

    val rmsNormalized = if (voiceState == VoiceState.LISTENING || isContinuouslyListening) {
        (rmsDb / 10f).coerceIn(if (isContinuouslyListening) 0.18f else 0.15f, 1f)
    } else 0f

    val animatedRms by animateFloatAsState(
        targetValue = rmsNormalized,
        animationSpec = spring(dampingRatio = 0.5f, stiffness = 320f),
        label = "voice_ctrl_rms_scale"
    )
    val orbScale by animateFloatAsState(
        targetValue = when {
            voiceState == VoiceState.LISTENING ||
                continuousVoiceMode == ContinuousVoiceMode.AWAKE_LISTENING ||
                continuousVoiceMode == ContinuousVoiceMode.AWAITING_ACCEPT_DECLINE -> 1.05f + animatedRms * 0.08f
            voiceState == VoiceState.SPEAKING -> 1.03f
            isContinuouslyListening -> 1.02f + animatedRms * 0.04f
            else -> 1f
        },
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 300f),
        label = "voice_ctrl_orb_scale"
    )

    val rippleInfinite = rememberInfiniteTransition(label = "voice_ctrl_ripple")
    val ripplePhase by rippleInfinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1800, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "voice_ctrl_ripple_phase"
    )

    val primaryColor = MaterialTheme.colorScheme.primary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val isAiListening = voiceState == VoiceState.LISTENING && voiceControlMode == VoiceControlMode.AI_SUPPORT
    val activeAccent = when {
        isAiListening -> primaryColor
        continuousVoiceMode == ContinuousVoiceMode.AWAITING_ACCEPT_DECLINE -> secondaryColor
        voiceState == VoiceState.LISTENING || continuousVoiceMode == ContinuousVoiceMode.AWAKE_LISTENING -> tertiaryColor
        voiceState == VoiceState.SPEAKING -> secondaryColor
        isContinuouslyListening -> tertiaryColor
        else -> primaryColor
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(
            width = if (isVisuallyActive) 2.dp else 1.dp,
            color = if (isVisuallyActive) activeAccent else MaterialTheme.colorScheme.outlineVariant
        ),
        shape = RoundedCornerShape(22.dp),
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(spring(dampingRatio = 0.85f))
            .testTag("voice_control_module_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            activeAccent.copy(alpha = if (isVisuallyActive) 0.18f else 0.08f),
                            Color.Transparent
                        ),
                        center = Offset(500f, 120f),
                        radius = 520f
                    )
                )
                .padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Top Live Status Pill
            HudStatusPill(
                text = when {
                    isAiListening -> "AI SUPPORT MIC · ${language.nativeName}"
                    voiceState == VoiceState.SPEAKING -> "$displayName SPEAKING · ${language.nativeName}"
                    voiceState == VoiceState.LISTENING -> "LISTENING · ${language.nativeName}"
                    continuousVoiceMode == ContinuousVoiceMode.AWAITING_ACCEPT_DECLINE ->
                        "ORDER WAITING · SAY \"ACCEPT\" OR \"DECLINE\""
                    continuousVoiceMode == ContinuousVoiceMode.AWAKE_LISTENING ->
                        "$displayName AWAKE · SPEAK NOW"
                    isContinuouslyListening && wakeWordEnabled ->
                        "ZERO-TOUCH ACTIVE · SAY \"HEY $displayName\""
                    isContinuouslyListening ->
                        "CONTINUOUS MIC · ${language.nativeName}"
                    else -> "VOICE CO-PILOT · $displayName (${language.nativeName})"
                },
                containerColor = activeAccent.copy(alpha = 0.16f),
                contentColor = activeAccent,
                pulseDot = isVisuallyActive,
                icon = if (!isVisuallyActive) Icons.Default.Mic else null
            )

            // Reactive Concentric Voice Orb
            Box(
                modifier = Modifier.size(152.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val baseR = size.minDimension * 0.31f
                    val maxR = size.minDimension * 0.49f

                    if (isVisuallyActive) {
                        val r1 = baseR + (maxR - baseR) * ripplePhase
                        val r2 = baseR + (maxR - baseR) * ((ripplePhase + 0.5f) % 1f)
                        drawCircle(
                            color = activeAccent.copy(alpha = (1f - ripplePhase) * 0.48f),
                            radius = r1,
                            center = center,
                            style = Stroke(width = 3.5f)
                        )
                        drawCircle(
                            color = activeAccent.copy(alpha = (1f - ((ripplePhase + 0.5f) % 1f)) * 0.35f),
                            radius = r2,
                            center = center,
                            style = Stroke(width = 2.5f)
                        )
                    }

                    drawCircle(
                        color = activeAccent.copy(alpha = 0.14f + animatedRms * 0.25f),
                        radius = baseR + (size.minDimension * 0.15f * animatedRms) + 10f,
                        center = center
                    )
                    drawCircle(
                        color = activeAccent.copy(alpha = 0.45f),
                        radius = baseR + (size.minDimension * 0.10f * animatedRms) + 4f,
                        center = center,
                        style = Stroke(width = 3f)
                    )
                }

                Surface(
                    onClick = onMicClick,
                    shape = CircleShape,
                    color = activeAccent,
                    shadowElevation = 8.dp,
                    modifier = Modifier
                        .size(94.dp)
                        .scale(orbScale)
                        .testTag("voice_mic_orb")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = when {
                                isAiListening -> Icons.Default.AutoAwesome
                                voiceState == VoiceState.SPEAKING -> Icons.Default.RecordVoiceOver
                                isContinuouslyListening -> Icons.Default.GraphicEq
                                voiceState == VoiceState.LISTENING -> Icons.Default.Mic
                                else -> Icons.Default.Mic
                            },
                            contentDescription = "Tap to speak or say Hey $displayName hands-free",
                            tint = Color.White,
                            modifier = Modifier.size(40.dp)
                        )
                    }
                }
            }

            // Live 7-bar reactive equalizer waveform
            VoiceEqualizerBars(
                active = isVisuallyActive,
                rmsNormalized = when {
                    voiceState == VoiceState.SPEAKING -> 0.72f
                    isContinuouslyListening -> maxOf(0.32f, rmsNormalized)
                    else -> rmsNormalized
                },
                barColor = activeAccent
            )

            Text(
                text = when {
                    isAiListening -> "Ask $displayName your AI support question…"
                    continuousVoiceMode == ContinuousVoiceMode.AWAITING_ACCEPT_DECLINE ->
                        "No tap needed — say \"Accept\" or \"Decline\" now"
                    continuousVoiceMode == ContinuousVoiceMode.AWAKE_LISTENING ->
                        "$displayName is listening — speak any command…"
                    voiceState == VoiceState.LISTENING -> "Say Accept, Brief, Navigate, or I'm leaving…"
                    voiceState == VoiceState.SPEAKING -> "$displayName is speaking in ${language.nativeName}"
                    isContinuouslyListening && wakeWordEnabled ->
                        "Just say \"Hey $displayName\" — no tapping needed"
                    else -> "Turn on Zero-Touch Wake Mode or Tap Orb"
                },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )

            // Live Partial Transcript Box
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = when {
                        partialTranscript.isNotBlank() -> "\"$partialTranscript\""
                        isAiListening -> "Ask anything about pay, traffic, customer delay, or fuel…"
                        isContinuouslyListening -> "Continuous mic active · Say \"Hey $displayName read brief\" or \"Accept\" / \"Decline\""
                        else -> language.listeningHint
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (partialTranscript.isNotBlank()) activeAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }

            // Last Recognized Voice Command Feedback Strip
            AnimatedVisibility(
                visible = lastVoiceCommand != null,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                lastVoiceCommand?.let { feedback ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f)),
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
                                text = "Heard: \"${feedback.spokenText}\"",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = feedback.actionSummary,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.secondary,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // 3 Gloved-Friendly Quick Voice Control Action Tiles
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                VoiceControlTile(
                    icon = Icons.Default.VolumeUp,
                    title = "Read Brief",
                    subtitle = if (hasActiveOrder) "Speak order" else "No order",
                    accentColor = MaterialTheme.colorScheme.primary,
                    highlighted = false,
                    onClick = onReadBriefClick,
                    contentDescription = "Read active order brief aloud",
                    modifier = Modifier
                        .weight(1f)
                        .testTag("voice_ctrl_read_brief")
                )
                VoiceControlTile(
                    icon = Icons.Default.Navigation,
                    title = "Navigate",
                    subtitle = navigationTarget?.leg?.label ?: "No route",
                    accentColor = MaterialTheme.colorScheme.secondary,
                    highlighted = navigationTarget != null,
                    onClick = onStartNavigationClick,
                    contentDescription = "Start turn-by-turn navigation to pickup or drop",
                    modifier = Modifier
                        .weight(1f)
                        .testTag("voice_ctrl_start_nav")
                )
                VoiceControlTile(
                    icon = Icons.Default.AutoAwesome,
                    title = "AI Support",
                    subtitle = if (isAiListening) "Listening…" else "Ask mic",
                    accentColor = MaterialTheme.colorScheme.tertiary,
                    highlighted = isAiListening,
                    onClick = onAiSupportMicClick,
                    contentDescription = "Start microphone for hands-free AI support inquiry",
                    modifier = Modifier
                        .weight(1f)
                        .testTag("voice_ctrl_ai_support")
                )
            }

            AnimatedVisibility(visible = voiceState == VoiceState.SPEAKING) {
                OutlinedButton(
                    onClick = onStopSpeaking,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .heightIn(min = 56.dp)
                        .testTag("stop_speaking_button")
                ) {
                    Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Stop Speaking")
                }
            }

            AnimatedVisibility(visible = voiceError != null) {
                voiceError?.let { err ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }

            AnimatedVisibility(visible = offlineSpeechPackHint != null) {
                offlineSpeechPackHint?.let { hint ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer,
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
                                tint = MaterialTheme.colorScheme.tertiary
                            )
                            Text(
                                text = hint,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                    }
                }
            }

            // Expandable Native-Language Hands-Free Voice Command Guide
            Surface(
                onClick = { showCommandGuide = !showCommandGuide },
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("voice_commands_guide_toggle")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Hands-Free Commands (${language.nativeName})",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Icon(
                            imageVector = if (showCommandGuide) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = if (showCommandGuide) "Collapse voice commands" else "Expand voice commands",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    AnimatedVisibility(visible = showCommandGuide) {
                        val briefSample = phraseBank?.readBrief?.firstOrNull() ?: "Read order"
                        val navSample = phraseBank?.navigate?.firstOrNull() ?: "Start navigation"
                        val aiSample = phraseBank?.aiSupport?.firstOrNull() ?: "AI support"
                        val acceptSample = phraseBank?.accept?.firstOrNull() ?: "Accept"
                        val declineSample = phraseBank?.decline?.firstOrNull() ?: "Decline"
                        val leaveSample = phraseBank?.leavingHome?.firstOrNull() ?: "I'm leaving"
                        val sosSample = phraseBank?.sos?.firstOrNull() ?: "SOS"

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            CommandSampleRow("Wake Name", "\"Hey $displayName\" / \"Rider Bol\"")
                            CommandSampleRow("Accept / Decline", "\"$acceptSample\" / \"$declineSample\"")
                            CommandSampleRow("Order Brief", "\"$briefSample\" / \"Read order\"")
                            CommandSampleRow("Start Day", "\"$leaveSample\" / \"I'm leaving\"")
                            CommandSampleRow("Navigation", "\"$navSample\" / \"Start navigation\"")
                            CommandSampleRow("AI Support", "\"$aiSample\" / \"Ask support …\"")
                            CommandSampleRow("Emergency", "\"$sosSample\" / \"SOS\"")
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Continuous Wake-Word & Accept/Decline Foreground Service Control
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (isForegroundActive) {
                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                border = BorderStroke(
                    1.dp,
                    if (isForegroundActive) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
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
                                    .background(
                                        if (isForegroundActive) MaterialTheme.colorScheme.secondary.copy(alpha = 0.2f)
                                        else MaterialTheme.colorScheme.surfaceContainerHighest
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Headset,
                                    contentDescription = null,
                                    tint = if (isForegroundActive) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Column {
                                Text(
                                    text = "Zero-Touch Wake & Accept/Decline",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (isForegroundActive) {
                                        "Foreground notification active · Say \"Hey $displayName\" or \"Accept\" / \"Decline\""
                                    } else {
                                        "Runs continuous mic in persistent notification — no screen touch needed"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Switch(
                            checked = isForegroundActive,
                            onCheckedChange = onToggleForeground,
                            modifier = Modifier.testTag("foreground_voice_switch")
                        )
                    }

                    // Quick Assistant Name Picker toggle
                    Surface(
                        onClick = { showWakeCustomizer = !showWakeCustomizer },
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("wake_name_customizer_toggle")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Assistant Wake Name: \"$displayName\"",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Icon(
                                imageVector = if (showWakeCustomizer) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = "Change assistant wake name",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    AnimatedVisibility(visible = showWakeCustomizer) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                WakeWordMatcher.presetNames.forEach { preset ->
                                    FilterChip(
                                        selected = displayName.equals(preset, ignoreCase = true),
                                        onClick = { onUpdateAssistantWake(preset, true) },
                                        label = { Text(preset) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                        ),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("wake_preset_${preset.lowercase().replace(" ", "_")}")
                                    )
                                }
                            }
                            Text(
                                text = "Say \"Hey $displayName\" anytime to wake her up, or say \"Accept\" / \"Decline\" directly when an order arrives.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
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
    accentColor: Color,
    highlighted: Boolean,
    onClick: () -> Unit,
    contentDescription: String,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (highlighted) accentColor.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(
            width = if (highlighted) 1.5.dp else 1.dp,
            color = if (highlighted) accentColor else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = modifier.heightIn(min = 74.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = accentColor,
                modifier = Modifier.size(22.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = if (highlighted) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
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
            fontWeight = FontWeight.Bold,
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
