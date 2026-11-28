package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Stop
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.core.RiderLanguage
import com.example.voice.VoiceState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class VoiceSetupStep(val index: Int, val label: String) {
    ASK_NAME(0, "Your Name"),
    ASK_CITY(1, "Your City"),
    ASK_ASSISTANT_NAME(2, "Her Wake Name"),
    COMPLETE(3, "Ready to Ride")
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
 * Full-screen Wispr Flow-style immersive dark glassmorphism Voice AI Co-Pilot overlay.
 * Features a massive morphing glowing liquid orb (cyan, emerald, violet) that breathes
 * smoothly to live audio RMS, floating transcription capsule, and automatic TTS -> Mic handoff.
 */
@Composable
fun WisprVoiceCopilotOverlay(
    state: WisprVoiceOverlayState,
    assistantName: String,
    language: RiderLanguage,
    voiceState: VoiceState,
    rmsDb: Float,
    partialTranscript: String,
    onTapOrb: () -> Unit,
    onStopSpeaking: () -> Unit,
    onSkipStep: () -> Unit,
    onClose: () -> Unit
) {
    val displayName = assistantName.ifBlank { "Diya" }
    val rmsNorm = if (voiceState == VoiceState.LISTENING) (rmsDb / 10f).coerceIn(0.18f, 1f) else 0.12f
    val smoothRms by animateFloatAsState(
        targetValue = rmsNorm,
        animationSpec = spring(dampingRatio = 0.48f, stiffness = 260f),
        label = "wispr_rms"
    )

    val infinite = rememberInfiniteTransition(label = "wispr_orb_anim")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(5200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "liquid_phase"
    )
    val breathe by infinite.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.07f,
        animationSpec = infiniteRepeatable(
            animation = tween(1900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "liquid_breathe"
    )

    val cyanGlow = Color(0xFF00E5FF)
    val emeraldGlow = Color(0xFF00E676)
    val violetGlow = Color(0xFF8B5CF6)
    val deepBackdrop = Color(0xFF060913)
    val midBackdrop = Color(0xFF0C1222)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(deepBackdrop, midBackdrop, deepBackdrop)
                )
            )
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .testTag("wispr_voice_overlay"),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxSize()
                .padding(horizontal = 22.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top glass bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                HudStatusPill(
                    text = if (state.isOnboardingSetup) {
                        "HANDS-FREE VOICE SETUP · ${language.nativeName}"
                    } else {
                        "$displayName LIVE VOICE · ${language.nativeName}"
                    },
                    containerColor = Color.White.copy(alpha = 0.1f),
                    contentColor = cyanGlow,
                    pulseDot = voiceState != VoiceState.IDLE
                )
                IconButton(
                    onClick = onClose,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.1f))
                        .testTag("wispr_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close full-screen voice mode",
                        tint = Color.White
                    )
                }
            }

            if (state.isOnboardingSetup) {
                HudStepTracker(
                    steps = listOf("Name", "City", "Wake Name"),
                    currentStepIndex = state.setupStep.index.coerceAtMost(2),
                    completedCount = state.setupStep.index
                )
            }

            // Centerpiece: Massive Morphing Liquid Glowing Orb
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Box(
                    modifier = Modifier.size(256.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val baseR = size.minDimension * 0.34f * breathe + (smoothRms * 26f)

                        // Outer ambient nebula glow
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    violetGlow.copy(alpha = 0.34f),
                                    cyanGlow.copy(alpha = 0.18f),
                                    Color.Transparent
                                ),
                                center = center,
                                radius = size.minDimension * 0.5f
                            ),
                            radius = size.minDimension * 0.5f,
                            center = center
                        )

                        // Organic morphing liquid blob 1 (Cyan -> Emerald)
                        val path1 = buildLiquidBlobPath(
                            center = center,
                            baseRadius = baseR,
                            phase = phase,
                            wobbleAmp = 10f + smoothRms * 18f,
                            lobes = 5
                        )
                        drawPath(
                            path = path1,
                            brush = Brush.linearGradient(
                                colors = listOf(cyanGlow.copy(alpha = 0.65f), emeraldGlow.copy(alpha = 0.55f))
                            )
                        )

                        // Organic morphing liquid blob 2 (Violet -> Cyan) counter-rotating
                        val path2 = buildLiquidBlobPath(
                            center = center,
                            baseRadius = baseR * 0.90f,
                            phase = -phase * 1.3f,
                            wobbleAmp = 8f + smoothRms * 14f,
                            lobes = 4
                        )
                        drawPath(
                            path = path2,
                            brush = Brush.linearGradient(
                                colors = listOf(violetGlow.copy(alpha = 0.6f), cyanGlow.copy(alpha = 0.45f))
                            )
                        )

                        // Crisp holographic plasma ring
                        drawCircle(
                            color = Color.White.copy(alpha = 0.42f),
                            radius = baseR * 1.08f,
                            center = center,
                            style = Stroke(width = 2.5f)
                        )
                    }

                    Surface(
                        onClick = onTapOrb,
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.16f),
                        border = BorderStroke(1.5.dp, Color.White.copy(alpha = 0.45f)),
                        modifier = Modifier
                            .size(96.dp)
                            .testTag("wispr_liquid_orb_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = when (voiceState) {
                                    VoiceState.SPEAKING -> Icons.Default.RecordVoiceOver
                                    VoiceState.LISTENING -> Icons.Default.GraphicEq
                                    VoiceState.IDLE -> Icons.Default.Mic
                                },
                                contentDescription = "Tap voice orb",
                                tint = Color.White,
                                modifier = Modifier.size(44.dp)
                            )
                        }
                    }
                }

                VoiceEqualizerBars(
                    active = voiceState != VoiceState.IDLE,
                    rmsNormalized = if (voiceState == VoiceState.SPEAKING) 0.78f else smoothRms,
                    barColor = if (voiceState == VoiceState.SPEAKING) emeraldGlow else cyanGlow
                )

                // Assistant Prompt
                AnimatedContent(
                    targetState = state.assistantPrompt.ifBlank {
                        when (voiceState) {
                            VoiceState.SPEAKING -> "$displayName is speaking…"
                            VoiceState.LISTENING -> "Listening hands-free… speak naturally"
                            VoiceState.IDLE -> "Say \"Hey $displayName\" or tap the orb"
                        }
                    },
                    transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(150)) },
                    label = "wispr_prompt_text"
                ) { prompt ->
                    Text(
                        text = prompt,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        textAlign = TextAlign.Center
                    )
                }

                // Floating Glowing Live Transcription Capsule
                Surface(
                    shape = RoundedCornerShape(28.dp),
                    color = Color.White.copy(alpha = 0.08f),
                    border = BorderStroke(
                        1.dp,
                        Brush.horizontalGradient(listOf(cyanGlow.copy(alpha = 0.65f), emeraldGlow.copy(alpha = 0.65f), violetGlow.copy(alpha = 0.65f)))
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("wispr_live_transcript_capsule")
                ) {
                    Text(
                        text = when {
                            partialTranscript.isNotBlank() -> "\"$partialTranscript\""
                            voiceState == VoiceState.LISTENING -> "Listening in ${language.nativeName}… mic auto-armed"
                            voiceState == VoiceState.SPEAKING -> "Mic auto-activates the millisecond speech finishes…"
                            else -> "Zero-touch conversation ready"
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (partialTranscript.isNotBlank()) cyanGlow else Color.White.copy(alpha = 0.78f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)
                    )
                }

                // Captured voice setup pills
                if (state.isOnboardingSetup && (state.capturedName.isNotBlank() || state.capturedCity.isNotBlank() || state.capturedAssistantName.isNotBlank())) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (state.capturedName.isNotBlank()) {
                            HudStatusPill("Rider: ${state.capturedName}", containerColor = emeraldGlow.copy(alpha = 0.16f), contentColor = emeraldGlow)
                        }
                        if (state.capturedCity.isNotBlank()) {
                            HudStatusPill("City: ${state.capturedCity}", containerColor = cyanGlow.copy(alpha = 0.16f), contentColor = cyanGlow)
                        }
                        if (state.capturedAssistantName.isNotBlank()) {
                            HudStatusPill("AI: ${state.capturedAssistantName}", containerColor = violetGlow.copy(alpha = 0.22f), contentColor = Color.White)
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
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.35f)),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 56.dp)
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = null, tint = Color.White)
                        Spacer(Modifier.width(6.dp))
                        Text("Interrupt", color = Color.White)
                    }
                } else if (state.isOnboardingSetup) {
                    OutlinedButton(
                        onClick = onSkipStep,
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.35f)),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 56.dp)
                            .testTag("wispr_skip_step_button")
                    ) {
                        Text("Skip Step", color = Color.White)
                    }
                }

                Button(
                    onClick = onClose,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = emeraldGlow,
                        contentColor = Color(0xFF04130A)
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 56.dp)
                        .testTag("wispr_done_button")
                ) {
                    Text(
                        text = if (state.isOnboardingSetup) "Continue to App" else "Back to HUD",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

private fun buildLiquidBlobPath(
    center: Offset,
    baseRadius: Float,
    phase: Float,
    wobbleAmp: Float,
    lobes: Int
): Path {
    val path = Path()
    val steps = 72
    for (i in 0..steps) {
        val theta = (i.toFloat() / steps.toFloat()) * (2.0 * PI).toFloat()
        val wave = sin(theta * lobes + phase) * wobbleAmp +
            cos(theta * (lobes - 2) - phase * 0.8f) * (wobbleAmp * 0.45f)
        val r = baseRadius + wave
        val x = center.x + cos(theta) * r
        val y = center.y + sin(theta) * r
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    return path
}
