package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.RiderLanguage
import com.example.voice.CopilotChatTurn
import com.example.voice.VoiceState
import com.example.voice.WakeWordMatcher

enum class VoiceSetupStep(val index: Int, val label: String) {
    ASK_NAME(0, "Your Name"),
    ASK_CITY(1, "Your City"),
    ASK_ASSISTANT_NAME(2, "Wake Name"),
    COMPLETE(3, "Ready")
}

data class WisprVoiceOverlayState(
    val visible: Boolean = false,
    val isOnboardingSetup: Boolean = false,
    val setupStep: VoiceSetupStep = VoiceSetupStep.ASK_NAME,
    val assistantPrompt: String = "",
    val capturedName: String = "",
    val capturedCity: String = "",
    val capturedAssistantName: String = ""
)

/**
 * Full-screen hands-free Voice Co-Pilot overlay with GPU-light acoustic rings,
 * state-reactive atmospheric backdrop, hideable upper header bar, selected delivery app icon,
 * live multi-turn transcript, and automatic zero-touch TTS -> Mic handoff.
 */
@Composable
fun WisprVoiceCopilotOverlay(
    state: WisprVoiceOverlayState,
    assistantName: String,
    language: RiderLanguage,
    voiceState: VoiceState,
    rmsDb: Float,
    partialTranscript: String,
    isAiProcessing: Boolean = false,
    activeDeliveryAppLabel: String? = null,
    activeDeliveryAppPackage: String? = null,
    copilotHistory: List<CopilotChatTurn> = emptyList(),
    onQuickPrompt: (String) -> Unit = {},
    onTapOrb: () -> Unit,
    onStopSpeaking: () -> Unit,
    onSkipStep: () -> Unit,
    onClose: () -> Unit
) {
    val displayName = assistantName.trim().ifBlank { WakeWordMatcher.DEFAULT_WAKE_NAME }
    val assistantState = resolveAssistantState(
        voiceState = voiceState,
        isAiProcessing = isAiProcessing
    )
    val isActive = assistantState != AssistantState.IDLE
    val rmsNorm = if (assistantState == AssistantState.LISTENING) (rmsDb / 10f).coerceIn(0.18f, 1f) else 0.1f

    val stateColors = rememberAnimatedVoiceStateColors(assistantState)
    val accent = stateColors.core
    val onAccent = stateColors.onCore
    val cardSurface = MaterialTheme.colorScheme.surfaceContainer
    val borderStroke = MaterialTheme.colorScheme.outlineVariant
    val onBackdrop = MaterialTheme.colorScheme.onBackground
    val mutedInk = MaterialTheme.colorScheme.onSurfaceVariant

    var isTopBarHidden by rememberSaveable { mutableStateOf(false) }

    RiderAtmosphericBackdrop(
        accentGlow = accent,
        secondaryGlow = stateColors.container,
        modifier = Modifier
            .fillMaxSize()
            .testTag("wispr_voice_overlay")
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxSize()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Hideable Upper Bar (can be collapsed for a clean distraction-free assistant view)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    AnimatedVisibility(
                        visible = !isTopBarHidden,
                        enter = slideInVertically(tween(220)) { -it } + fadeIn(tween(220)) + expandVertically(),
                        exit = slideOutVertically(tween(180)) { -it } + fadeOut(tween(180)) + shrinkVertically()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("wispr_top_bar"),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                HudStatusPill(
                                    text = if (state.isOnboardingSetup) {
                                        "Voice Setup · ${language.nativeName}"
                                    } else {
                                        when (assistantState) {
                                            AssistantState.LISTENING -> "$displayName · Listening"
                                            AssistantState.PROCESSING -> "$displayName · Processing"
                                            AssistantState.SPEAKING -> "$displayName · Speaking"
                                            AssistantState.IDLE -> "$displayName · Auto-Mic ON"
                                        }
                                    },
                                    containerColor = stateColors.container,
                                    contentColor = stateColors.onContainer,
                                    borderColor = if (isActive) accent.copy(alpha = 0.45f) else Color.Transparent,
                                    pulseDot = isActive,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Spacer(Modifier.width(8.dp))
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(
                                        onClick = { isTopBarHidden = true },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .background(cardSurface)
                                            .testTag("wispr_hide_top_bar_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.KeyboardArrowUp,
                                            contentDescription = "Hide upper bar",
                                            tint = onBackdrop
                                        )
                                    }
                                    IconButton(
                                        onClick = onClose,
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .background(cardSurface)
                                            .testTag("wispr_close_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = "Close full-screen voice mode",
                                            tint = onBackdrop
                                        )
                                    }
                                }
                            }

                            if (!activeDeliveryAppLabel.isNullOrBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = cardSurface.copy(alpha = 0.92f),
                                    border = BorderStroke(1.dp, borderStroke),
                                    modifier = Modifier.testTag("wispr_active_app_chip")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        DeliveryAppIconBadge(
                                            appName = activeDeliveryAppLabel,
                                            packageName = activeDeliveryAppPackage.orEmpty(),
                                            size = 24.dp
                                        )
                                        Text(
                                            text = activeDeliveryAppLabel,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = onBackdrop,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "· Active App",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = mutedInk
                                        )
                                    }
                                }
                            }
                        }
                    }

                    AnimatedVisibility(
                        visible = isTopBarHidden,
                        enter = slideInVertically(tween(200)) { -it } + fadeIn(tween(200)),
                        exit = slideOutVertically(tween(150)) { -it } + fadeOut(tween(150))
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                onClick = { isTopBarHidden = false },
                                shape = RoundedCornerShape(50),
                                color = cardSurface.copy(alpha = 0.92f),
                                border = BorderStroke(1.dp, accent.copy(alpha = 0.4f)),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("wispr_show_top_bar_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (!activeDeliveryAppLabel.isNullOrBlank()) {
                                        DeliveryAppIconBadge(
                                            appName = activeDeliveryAppLabel,
                                            packageName = activeDeliveryAppPackage.orEmpty(),
                                            size = 20.dp
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.Default.KeyboardArrowDown,
                                        contentDescription = "Show upper bar",
                                        tint = accent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "Show bar",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = onBackdrop
                                    )
                                }
                            }
                            IconButton(
                                onClick = onClose,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(cardSurface.copy(alpha = 0.88f))
                                    .testTag("wispr_compact_close_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Close full-screen voice mode",
                                    tint = onBackdrop
                                )
                            }
                        }
                    }
                }

                if (state.isOnboardingSetup) {
                    HudStepTracker(
                        steps = listOf("Name", "City", "Assistant Name"),
                        currentStepIndex = state.setupStep.index.coerceAtMost(2),
                        completedCount = state.setupStep.index
                    )
                }

            // Centerpiece: Clean Partner Green voice circle + live multi-turn transcript
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically)
            ) {
                // Centerpiece: Animatable Blue (Listening) / Yellow (Processing) / Green (Speaking) Pulse Visualizer
                VoicePulseVisualizer(
                    state = assistantState,
                    rmsNormalized = rmsNorm,
                    onClick = onTapOrb,
                    contentDescriptionText = "Tap voice button",
                    useOutlinedIdleOrb = true,
                    canvasSize = 196.dp,
                    orbSize = 92.dp,
                    iconSize = 40.dp,
                    orbTestTag = "wispr_liquid_orb_button"
                )

                VoiceEqualizerBars(
                    active = isActive,
                    rmsNormalized = when (assistantState) {
                        AssistantState.SPEAKING -> 0.72f
                        AssistantState.PROCESSING -> 0.52f
                        AssistantState.LISTENING -> rmsNorm
                        AssistantState.IDLE -> 0.1f
                    },
                    barColor = accent
                )

                VoiceStateLegendRow(visualState = assistantState)

                // Assistant Prompt
                AnimatedContent(
                    targetState = state.assistantPrompt.ifBlank {
                        when (assistantState) {
                            AssistantState.SPEAKING -> "$displayName is speaking…"
                            AssistantState.PROCESSING -> "$displayName is thinking…"
                            AssistantState.LISTENING -> "Listening in ${language.nativeName}…"
                            AssistantState.IDLE -> "Say \"$displayName\" or tap the mic"
                        }
                    },
                    transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) },
                    label = "wispr_prompt_text"
                ) { prompt ->
                    Text(
                        text = prompt,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = onBackdrop,
                        textAlign = TextAlign.Center
                    )
                }

                // Live Speech Caption Box
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = cardSurface,
                    border = BorderStroke(1.dp, if (isActive) accent.copy(alpha = 0.55f) else borderStroke),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("wispr_live_transcript_capsule")
                ) {
                    Text(
                        text = when {
                            assistantState == AssistantState.PROCESSING -> "Processing your request with AI…"
                            partialTranscript.isNotBlank() -> "\"$partialTranscript\""
                            assistantState == AssistantState.LISTENING -> "Speak naturally in ${language.nativeName}…"
                            assistantState == AssistantState.SPEAKING -> "Mic opens automatically when speech finishes"
                            else -> "Hands-free ready · Tap mic or pick a quick question below"
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (partialTranscript.isNotBlank() || assistantState == AssistantState.PROCESSING) accent else mutedInk,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                    )
                }

                // Recent Multi-Turn Voice Conversation Feed
                if (!state.isOnboardingSetup && copilotHistory.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("wispr_conversation_history"),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        copilotHistory.takeLast(4).forEach { turn ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = if (turn.isUser) Arrangement.End else Arrangement.Start
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (turn.isUser) MaterialTheme.colorScheme.primaryContainer else cardSurface,
                                    border = BorderStroke(
                                        1.dp,
                                        if (turn.isUser) accent.copy(alpha = 0.3f) else borderStroke
                                    ),
                                    modifier = Modifier.widthIn(max = 420.dp)
                                ) {
                                    Text(
                                        text = turn.text,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (turn.isUser) MaterialTheme.colorScheme.onPrimaryContainer else onBackdrop,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Quick Voice Prompts when not in setup
                if (!state.isOnboardingSetup) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            "What's today's plan?",
                            "Best earning tip now?",
                            "How is fuel & weather?"
                        ).forEachIndexed { idx, prompt ->
                            AssistChip(
                                onClick = { onQuickPrompt(prompt) },
                                label = { Text(prompt, style = MaterialTheme.typography.labelMedium) },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("wispr_quick_prompt_$idx")
                            )
                        }
                    }
                }

                // Captured voice setup pills
                if (state.isOnboardingSetup && (state.capturedName.isNotBlank() || state.capturedCity.isNotBlank() || state.capturedAssistantName.isNotBlank())) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (state.capturedName.isNotBlank()) {
                            HudStatusPill("Name: ${state.capturedName}", containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                        if (state.capturedCity.isNotBlank()) {
                            HudStatusPill("City: ${state.capturedCity}", containerColor = cardSurface, contentColor = onBackdrop, borderColor = borderStroke)
                        }
                        if (state.capturedAssistantName.isNotBlank()) {
                            HudStatusPill("Assistant: ${state.capturedAssistantName}", containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                    }
                }
            }

            // Bottom Action Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (voiceState == VoiceState.SPEAKING) {
                    OutlinedButton(
                        onClick = onStopSpeaking,
                        border = BorderStroke(1.dp, borderStroke),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp)
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = null, tint = onBackdrop)
                        Spacer(Modifier.width(6.dp))
                        Text("Stop", color = onBackdrop)
                    }
                } else if (state.isOnboardingSetup) {
                    OutlinedButton(
                        onClick = onSkipStep,
                        border = BorderStroke(1.dp, borderStroke),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp)
                            .testTag("wispr_skip_step_button")
                    ) {
                        Text("Skip", color = onBackdrop)
                    }
                }

                Button(
                    onClick = onClose,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accent,
                        contentColor = onAccent
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                        .testTag("wispr_done_button")
                ) {
                    Text(
                        text = if (state.isOnboardingSetup) "Continue" else "Done",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
    }
}
