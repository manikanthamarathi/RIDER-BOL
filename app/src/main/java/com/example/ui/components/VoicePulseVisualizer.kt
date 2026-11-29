package com.example.ui.components

import androidx.compose.animation.Animatable as ColorAnimatable
import androidx.compose.animation.core.Animatable as FloatAnimatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.LocalVoicePulseColors
import com.example.ui.theme.VoicePulsePalette
import com.example.voice.ContinuousVoiceMode
import com.example.voice.VoiceState
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Distinct visual feedback states for the Rider Bol voice assistant:
 * - [LISTENING]: Blue reactive acoustic pulse rings (capturing rider speech)
 * - [PROCESSING]: Yellow rhythmic orbital pulse & glow (AI thinking / translating)
 * - [SPEAKING]: Green expressive voice-wave cadence rings (assistant speaking aloud)
 * - [IDLE]: Calm standby orb with zero distracting motion
 */
enum class AssistantState(val label: String) {
    IDLE("Ready"),
    LISTENING("Listening"),
    PROCESSING("Processing"),
    SPEAKING("Speaking")
}

/** Backward-compatible alias preserved for existing callers and unit tests. */
typealias VoiceVisualState = AssistantState

/**
 * Resolves the active [AssistantState] from TTS/STT [VoiceState], continuous wake mode,
 * and Gemini AI / translation processing status.
 */
fun resolveAssistantState(
    voiceState: VoiceState,
    continuousVoiceMode: ContinuousVoiceMode = ContinuousVoiceMode.STOPPED,
    isForegroundActive: Boolean = false,
    isAiProcessing: Boolean = false
): AssistantState {
    return when {
        voiceState == VoiceState.SPEAKING -> AssistantState.SPEAKING
        isAiProcessing -> AssistantState.PROCESSING
        voiceState == VoiceState.LISTENING -> AssistantState.LISTENING
        isForegroundActive && (
            continuousVoiceMode == ContinuousVoiceMode.AWAKE_LISTENING ||
                continuousVoiceMode == ContinuousVoiceMode.AWAITING_ACCEPT_DECLINE
            ) -> AssistantState.LISTENING
        else -> AssistantState.IDLE
    }
}

/** Backward-compatible alias helper delegating to [resolveAssistantState]. */
fun resolveVoiceVisualState(
    voiceState: VoiceState,
    continuousVoiceMode: ContinuousVoiceMode = ContinuousVoiceMode.STOPPED,
    isForegroundActive: Boolean = false,
    isAiProcessing: Boolean = false
): AssistantState = resolveAssistantState(
    voiceState = voiceState,
    continuousVoiceMode = continuousVoiceMode,
    isForegroundActive = isForegroundActive,
    isAiProcessing = isAiProcessing
)

/**
 * Maps an [AssistantState] to its semantic theme color:
 * - [AssistantState.LISTENING] -> Blue ([VoicePulsePalette.listeningCore])
 * - [AssistantState.PROCESSING] -> Yellow ([VoicePulsePalette.processingCore])
 * - [AssistantState.SPEAKING] -> Green ([VoicePulsePalette.speakingCore])
 * - [AssistantState.IDLE] -> [idleColor]
 */
fun colorForAssistantState(
    state: AssistantState,
    palette: VoicePulsePalette,
    idleColor: Color
): Color = when (state) {
    AssistantState.LISTENING -> palette.listeningCore
    AssistantState.PROCESSING -> palette.processingCore
    AssistantState.SPEAKING -> palette.speakingCore
    AssistantState.IDLE -> idleColor
}

/**
 * Computes a luminous harmonic highlight color paired with [colorForAssistantState] so
 * [VoicePulseVisualizer] can smoothly pulse and cycle shades with `Animatable`.
 */
fun highlightColorForAssistantState(
    state: AssistantState,
    palette: VoicePulsePalette,
    idleColor: Color
): Color {
    val base = colorForAssistantState(state, palette, idleColor)
    return when (state) {
        AssistantState.LISTENING -> lerp(base, Color.White, 0.28f)
        AssistantState.PROCESSING -> lerp(base, Color.White, 0.30f)
        AssistantState.SPEAKING -> lerp(base, Color.White, 0.24f)
        AssistantState.IDLE -> base
    }
}

@Immutable
data class AnimatedVoiceStateColors(
    val core: Color,
    val onCore: Color,
    val container: Color,
    val onContainer: Color
)

/**
 * Animates semantic voice-state colors smoothly using Compose [ColorAnimatable] (`Animatable`).
 */
@Composable
fun rememberAnimatedVoiceStateColors(
    visualState: AssistantState
): AnimatedVoiceStateColors {
    val palette = LocalVoicePulseColors.current
    val scheme = MaterialTheme.colorScheme

    val targetCore = colorForAssistantState(visualState, palette, scheme.primary)
    val targetOnCore = when (visualState) {
        AssistantState.LISTENING -> palette.listeningOnCore
        AssistantState.PROCESSING -> palette.processingOnCore
        AssistantState.SPEAKING -> palette.speakingOnCore
        AssistantState.IDLE -> scheme.onPrimary
    }
    val targetContainer = when (visualState) {
        AssistantState.LISTENING -> palette.listeningContainer
        AssistantState.PROCESSING -> palette.processingContainer
        AssistantState.SPEAKING -> palette.speakingContainer
        AssistantState.IDLE -> scheme.primaryContainer
    }
    val targetOnContainer = when (visualState) {
        AssistantState.LISTENING -> palette.listeningOnContainer
        AssistantState.PROCESSING -> palette.processingOnContainer
        AssistantState.SPEAKING -> palette.speakingOnContainer
        AssistantState.IDLE -> scheme.onPrimaryContainer
    }

    val coreAnimatable = remember { ColorAnimatable(targetCore) }
    val onCoreAnimatable = remember { ColorAnimatable(targetOnCore) }
    val containerAnimatable = remember { ColorAnimatable(targetContainer) }
    val onContainerAnimatable = remember { ColorAnimatable(targetOnContainer) }

    LaunchedEffect(targetCore, targetOnCore, targetContainer, targetOnContainer) {
        val spec = tween<Color>(durationMillis = 320, easing = FastOutSlowInEasing)
        launch { coreAnimatable.animateTo(targetCore, spec) }
        launch { onCoreAnimatable.animateTo(targetOnCore, spec) }
        launch { containerAnimatable.animateTo(targetContainer, spec) }
        launch { onContainerAnimatable.animateTo(targetOnContainer, spec) }
    }

    return AnimatedVoiceStateColors(
        core = coreAnimatable.value,
        onCore = onCoreAnimatable.value,
        container = containerAnimatable.value,
        onContainer = onContainerAnimatable.value
    )
}

/**
 * Multi-layered GPU-light visual pulse visualizer powered by Compose `Animatable`.
 * Smoothly transitions and cycles colors based on [AssistantState]:
 * - [AssistantState.LISTENING] (Blue): RMS-reactive triple sonar ripples + luminous blue cycle
 * - [AssistantState.PROCESSING] (Yellow): Rhythmic breathing pulse + dual orbital thinking arcs
 * - [AssistantState.SPEAKING] (Green): Expressive harmonic sound-wave rings + green cadence
 * - [AssistantState.IDLE]: Calm steady orb with zero distracting motion
 */
@Composable
fun VoicePulseVisualizer(
    state: AssistantState,
    modifier: Modifier = Modifier,
    rmsNormalized: Float = 0f,
    onClick: (() -> Unit)? = null,
    contentDescriptionText: String = "Voice assistant: ${state.label}",
    isAiQuestionMode: Boolean = false,
    useOutlinedIdleOrb: Boolean = false,
    canvasSize: Dp = 144.dp,
    orbSize: Dp = 84.dp,
    iconSize: Dp = 36.dp,
    orbTestTag: String = "voice_pulse_visualizer_orb"
) {
    val palette = LocalVoicePulseColors.current
    val scheme = MaterialTheme.colorScheme
    val stateColors = rememberAnimatedVoiceStateColors(state)
    val isActiveState = state != AssistantState.IDLE

    val targetCoreColor = colorForAssistantState(state, palette, scheme.primary)
    val targetHighlightColor = highlightColorForAssistantState(state, palette, scheme.primary)

    // Primary color Animatable that transitions immediately on state change and cycles luminance while active
    val pulseColorAnimatable = remember { ColorAnimatable(targetCoreColor) }
    val waveAnimatable = remember { FloatAnimatable(0f) }
    val breathAnimatable = remember { FloatAnimatable(0f) }
    val orbitAnimatable = remember { FloatAnimatable(0f) }

    LaunchedEffect(state, targetCoreColor, targetHighlightColor) {
        // 1) Color Animatable: transition to state color, then gently breathe between core & harmonic highlight
        launch {
            pulseColorAnimatable.animateTo(
                targetValue = targetCoreColor,
                animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing)
            )
            if (state != AssistantState.IDLE) {
                val cycleDurationMs = when (state) {
                    AssistantState.LISTENING -> 950
                    AssistantState.PROCESSING -> 750
                    AssistantState.SPEAKING -> 820
                    AssistantState.IDLE -> 1200
                }
                while (isActive) {
                    pulseColorAnimatable.animateTo(
                        targetValue = targetHighlightColor,
                        animationSpec = tween(durationMillis = cycleDurationMs, easing = FastOutSlowInEasing)
                    )
                    pulseColorAnimatable.animateTo(
                        targetValue = targetCoreColor,
                        animationSpec = tween(durationMillis = cycleDurationMs, easing = FastOutSlowInEasing)
                    )
                }
            }
        }

        // 2) Expanding sonar / voice wave Animatable
        launch {
            if (state == AssistantState.IDLE) {
                waveAnimatable.animateTo(0f, tween(240, easing = FastOutSlowInEasing))
            } else {
                val waveDurationMs = when (state) {
                    AssistantState.LISTENING -> 1450
                    AssistantState.PROCESSING -> 1250
                    AssistantState.SPEAKING -> 1150
                    AssistantState.IDLE -> 2400
                }
                while (isActive) {
                    waveAnimatable.snapTo(0f)
                    waveAnimatable.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = waveDurationMs, easing = LinearEasing)
                    )
                }
            }
        }

        // 3) Smooth breathing Animatable for orb scale and inner aura
        launch {
            if (state == AssistantState.IDLE) {
                breathAnimatable.animateTo(0f, tween(240, easing = FastOutSlowInEasing))
            } else {
                while (isActive) {
                    breathAnimatable.animateTo(
                        targetValue = 1f,
                        animationSpec = tween(durationMillis = 820, easing = FastOutSlowInEasing)
                    )
                    breathAnimatable.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(durationMillis = 820, easing = FastOutSlowInEasing)
                    )
                }
            }
        }

        // 4) Orbital angle Animatable exclusively for yellow PROCESSING state
        launch {
            if (state == AssistantState.PROCESSING) {
                while (isActive) {
                    orbitAnimatable.snapTo(0f)
                    orbitAnimatable.animateTo(
                        targetValue = 360f,
                        animationSpec = tween(durationMillis = 1450, easing = LinearEasing)
                    )
                }
            } else {
                orbitAnimatable.snapTo(0f)
            }
        }
    }

    val smoothRms by animateFloatAsState(
        targetValue = when (state) {
            AssistantState.LISTENING -> rmsNormalized.coerceIn(0.18f, 1f)
            AssistantState.PROCESSING -> 0.55f
            AssistantState.SPEAKING -> 0.72f
            AssistantState.IDLE -> 0f
        },
        animationSpec = tween(150),
        label = "pulse_visualizer_rms"
    )

    val activeColor = pulseColorAnimatable.value
    val wavePhase = waveAnimatable.value
    val breathPhase = breathAnimatable.value
    val orbitAngle = orbitAnimatable.value

    val targetOrbScale = when (state) {
        AssistantState.LISTENING -> 1.03f + smoothRms * 0.06f
        AssistantState.PROCESSING -> 1.01f + breathPhase * 0.05f
        AssistantState.SPEAKING -> 1.02f + breathPhase * 0.06f
        AssistantState.IDLE -> 1f
    }
    val orbScale by animateFloatAsState(
        targetValue = targetOrbScale,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "voice_visualizer_orb_scale"
    )

    val filledOrb = isActiveState || !useOutlinedIdleOrb
    val surfaceBg = if (filledOrb) activeColor else MaterialTheme.colorScheme.surfaceContainer
    val iconTint = if (filledOrb) stateColors.onCore else activeColor
    val effectiveOrbSize = if (orbSize < 48.dp) 48.dp else orbSize

    Box(
        modifier = modifier
            .size(canvasSize)
            .semantics { contentDescription = "Voice assistant state: ${state.label}" }
            .testTag("voice_pulse_container_${state.name.lowercase()}"),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val baseR = size.minDimension * 0.30f
            val maxR = size.minDimension * 0.495f

            // Soft radial glow aura driven by pulseColorAnimatable
            val haloRadius = baseR + (maxR - baseR) * (if (isActiveState) 0.62f + smoothRms * 0.25f else 0.22f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        activeColor.copy(alpha = if (isActiveState) 0.32f + smoothRms * 0.14f else 0.10f),
                        activeColor.copy(alpha = if (isActiveState) 0.11f else 0.03f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = haloRadius.coerceAtLeast(1f)
                ),
                radius = haloRadius,
                center = center
            )

            when (state) {
                AssistantState.IDLE -> {
                    drawCircle(
                        color = activeColor.copy(alpha = 0.22f),
                        radius = baseR + 10.dp.toPx(),
                        center = center,
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                }

                AssistantState.LISTENING -> {
                    // Blue: 3 staggered concentric sonar ripples modulated by live mic RMS
                    val rmsBoost = smoothRms * 5.dp.toPx()
                    listOf(0f, 0.33f, 0.66f).forEach { offset ->
                        val p = (wavePhase + offset) % 1f
                        val radius = baseR + (maxR - baseR) * p + rmsBoost * (1f - p)
                        val alpha = ((1f - p) * (0.48f + smoothRms * 0.24f)).coerceIn(0f, 0.78f)
                        drawCircle(
                            color = activeColor.copy(alpha = alpha),
                            radius = radius,
                            center = center,
                            style = Stroke(width = (2.8f - p * 1.4f).dp.toPx())
                        )
                    }
                }

                AssistantState.PROCESSING -> {
                    // Yellow: Rhythmic inner pulse + dual opposite orbital thinking arcs
                    val pulseR = baseR + (maxR - baseR) * (0.34f + breathPhase * 0.32f)
                    drawCircle(
                        color = activeColor.copy(alpha = 0.40f - breathPhase * 0.18f),
                        radius = pulseR,
                        center = center,
                        style = Stroke(width = 2.dp.toPx())
                    )

                    val orbitR = baseR + (maxR - baseR) * 0.56f
                    val arcTopLeft = Offset(center.x - orbitR, center.y - orbitR)
                    val arcSize = Size(orbitR * 2f, orbitR * 2f)
                    drawArc(
                        color = activeColor.copy(alpha = 0.90f),
                        startAngle = orbitAngle,
                        sweepAngle = 92f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round)
                    )
                    drawArc(
                        color = activeColor.copy(alpha = 0.46f),
                        startAngle = orbitAngle + 180f,
                        sweepAngle = 72f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                AssistantState.SPEAKING -> {
                    // Green: Expressive twin voice-wave rings expanding in cadence + steady inner frame
                    drawCircle(
                        color = activeColor.copy(alpha = 0.28f + breathPhase * 0.18f),
                        radius = baseR + 10.dp.toPx() + breathPhase * 6.dp.toPx(),
                        center = center,
                        style = Stroke(width = 2.6.dp.toPx())
                    )
                    listOf(0f, 0.5f).forEach { offset ->
                        val p = (wavePhase + offset) % 1f
                        val radius = baseR + (maxR - baseR) * p
                        val alpha = ((1f - p) * 0.58f).coerceIn(0f, 0.68f)
                        drawCircle(
                            color = activeColor.copy(alpha = alpha),
                            radius = radius,
                            center = center,
                            style = Stroke(width = (3.0f - p * 1.5f).dp.toPx())
                        )
                    }
                }
            }
        }

        val orbModifier = Modifier
            .size(effectiveOrbSize)
            .graphicsLayer {
                scaleX = orbScale
                scaleY = orbScale
            }
            .testTag(orbTestTag)

        val orbIcon: @Composable () -> Unit = {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = when (state) {
                        AssistantState.LISTENING -> if (isAiQuestionMode) Icons.AutoMirrored.Filled.HelpOutline else Icons.Default.GraphicEq
                        AssistantState.PROCESSING -> Icons.Default.AutoAwesome
                        AssistantState.SPEAKING -> Icons.Default.RecordVoiceOver
                        AssistantState.IDLE -> Icons.Default.Mic
                    },
                    contentDescription = contentDescriptionText,
                    tint = iconTint,
                    modifier = Modifier.size(iconSize)
                )
            }
        }

        if (onClick != null) {
            Surface(
                onClick = onClick,
                shape = CircleShape,
                color = surfaceBg,
                border = if (!filledOrb) BorderStroke(2.dp, activeColor) else null,
                shadowElevation = if (isActiveState) 6.dp else 3.dp,
                modifier = orbModifier,
                content = orbIcon
            )
        } else {
            Surface(
                shape = CircleShape,
                color = surfaceBg,
                border = if (!filledOrb) BorderStroke(2.dp, activeColor) else null,
                shadowElevation = if (isActiveState) 6.dp else 3.dp,
                modifier = orbModifier,
                content = orbIcon
            )
        }
    }
}

/**
 * Backward-compatible wrapper delegating directly to [VoicePulseVisualizer].
 */
@Composable
fun VoiceAssistantPulseOrb(
    visualState: AssistantState,
    rmsNormalized: Float,
    onClick: () -> Unit,
    contentDescriptionText: String,
    modifier: Modifier = Modifier,
    isAiQuestionMode: Boolean = false,
    useOutlinedIdleOrb: Boolean = false,
    canvasSize: Dp = 144.dp,
    orbSize: Dp = 84.dp,
    iconSize: Dp = 36.dp,
    orbTestTag: String = "voice_mic_orb"
) {
    VoicePulseVisualizer(
        state = visualState,
        modifier = modifier,
        rmsNormalized = rmsNormalized,
        onClick = onClick,
        contentDescriptionText = contentDescriptionText,
        isAiQuestionMode = isAiQuestionMode,
        useOutlinedIdleOrb = useOutlinedIdleOrb,
        canvasSize = canvasSize,
        orbSize = orbSize,
        iconSize = iconSize,
        orbTestTag = orbTestTag
    )
}

/**
 * Compact 3-state visual legend (Listening = Blue, Processing = Yellow, Speaking = Green)
 * highlighting the currently active [AssistantState] for instant rider glanceability.
 */
@Composable
fun VoiceStateLegendRow(
    visualState: AssistantState,
    modifier: Modifier = Modifier
) {
    val palette = LocalVoicePulseColors.current
    val items = listOf(
        Triple(AssistantState.LISTENING, palette.listeningCore, palette.listeningContainer),
        Triple(AssistantState.PROCESSING, palette.processingCore, palette.processingContainer),
        Triple(AssistantState.SPEAKING, palette.speakingCore, palette.speakingContainer)
    )

    Row(
        modifier = modifier.testTag("voice_state_legend_row"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items.forEach { (state, dotColor, activeBg) ->
            val selected = visualState == state
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = if (selected) activeBg else MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(
                    width = if (selected) 1.2.dp else 0.75.dp,
                    color = if (selected) dotColor else MaterialTheme.colorScheme.outlineVariant
                ),
                modifier = Modifier.testTag("voice_state_chip_${state.name.lowercase()}")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                    Text(
                        text = state.label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
