package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.HeadsetMic
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Pin
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.TwoWheeler
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.core.RiderLanguage
import com.example.ui.components.HudSectionHeader
import com.example.ui.components.HudStatusPill
import com.example.ui.components.HudStepTracker
import com.example.ui.components.StaggeredHudReveal
import com.example.ui.components.VoiceEqualizerBars
import com.example.voice.WakeWordMatcher
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private data class IntroStorySlide(
    val badge: String,
    val title: String,
    val subtitle: String,
    val voiceExample: String,
    val icon: ImageVector
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IntroScreen(
    initialLanguage: RiderLanguage,
    initialAssistantName: String,
    missingTtsLanguage: RiderLanguage?,
    onPreviewLanguage: (RiderLanguage) -> Unit,
    onPreviewAssistantName: (String, RiderLanguage) -> Unit,
    onInstallTtsVoice: () -> Unit,
    onStartVoiceSetup: (RiderLanguage) -> Unit,
    onContinue: (RiderLanguage, String) -> Unit
) {
    val context = LocalContext.current
    var selectedLanguage by remember { mutableStateOf(initialLanguage) }
    var assistantName by remember { mutableStateOf(initialAssistantName.ifBlank { "Diya" }) }
    val priorityLanguages = remember { RiderLanguage.entries.take(5) }
    val otherLanguages = remember { RiderLanguage.entries.drop(5) }

    val introVoiceMicLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) onStartVoiceSetup(selectedLanguage)
    }

    fun launchHandsFreeVoiceSetup() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            onStartVoiceSetup(selectedLanguage)
        } else {
            introVoiceMicLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val cleanAssistant = assistantName.trim().ifBlank { "Diya" }
    val slides = remember(cleanAssistant) {
        listOf(
            IntroStorySlide(
                badge = "ZERO-TOUCH WAKE WORD",
                title = "Just Say \"Hey $cleanAssistant\"",
                subtitle = "No tapping while riding. A persistent foreground voice service listens hands-free and wakes the instant you say her name.",
                voiceExample = "\"Hey $cleanAssistant, read order\"",
                icon = Icons.Default.RecordVoiceOver
            ),
            IntroStorySlide(
                badge = "AUTO ORDER BRIEF & ACCEPT",
                title = "Hear Net Pay. Say Accept or Decline.",
                subtitle = "Automatically reads distance, ETA, fuel cost, and net profit — then say \"Accept\" or \"Decline\" with zero screen touch.",
                voiceExample = "\"Accept\"  •  \"Decline\"  •  \"Picked up\"",
                icon = Icons.Default.GraphicEq
            ),
            IntroStorySlide(
                badge = "DAILY ROUTE & WEATHER",
                title = "Leaving Home Briefing & Map",
                subtitle = "Say \"I'm leaving\" for live weather, battery, fuel range, and your pickup-to-drop map route with estimated traffic.",
                voiceExample = "\"Hey $cleanAssistant, I'm leaving\"",
                icon = Icons.Default.Map
            ),
            IntroStorySlide(
                badge = "CHAT, VEHICLE HEALTH & SOS",
                title = "Two-Way Private Chat & Bike Shield",
                subtitle = "Customer chats auto-translate aloud in your language while keeping numbers hidden, plus service alerts & instant Voice SOS.",
                voiceExample = "\"At the gate\"  •  \"SOS\"",
                icon = Icons.Default.Translate
            )
        )
    }

    val pagerState = rememberPagerState(pageCount = { slides.size })
    LaunchedEffect(Unit) {
        while (true) {
            delay(4500L)
            if (!pagerState.isScrollInProgress) {
                val next = (pagerState.currentPage + 1) % slides.size
                pagerState.animateScrollToPage(next)
            }
        }
    }

    val pulseTransition = rememberInfiniteTransition(label = "intro_pulse")
    val pulse by pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "pulse_anim"
    )
    val orbitAngle by pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(7200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orbit_angle"
    )
    val breatheScale by pulseTransition.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breathe_scale"
    )

    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.colorScheme.surface,
                        MaterialTheme.colorScheme.background
                    )
                )
            )
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 600.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Top bar: Brand pill + Skip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                HudStatusPill(
                    text = "RIDER BOL · VOICE CO-PILOT",
                    icon = Icons.Default.TwoWheeler,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    pulseDot = true
                )
                TextButton(
                    onClick = { onContinue(selectedLanguage, cleanAssistant) },
                    modifier = Modifier
                        .heightIn(min = 56.dp)
                        .testTag("intro_skip_button")
                ) {
                    Text("Skip", style = MaterialTheme.typography.labelLarge)
                }
            }

            // Onboarding 2-Step Tracker
            HudStepTracker(
                steps = listOf("Voice & Language", "Rider Sign In"),
                currentStepIndex = 0
            )

            // Hero Animated Orbital Voice Radar Emblem + Live Wake Badge
            StaggeredHudReveal(index = 0) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier.size(172.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val center = Offset(size.width / 2f, size.height / 2f)
                            val maxR = size.minDimension / 2f
                            // Ambient Helmet HUD glow
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(primaryColor.copy(alpha = 0.28f), tertiaryColor.copy(alpha = 0.08f), Color.Transparent),
                                    center = center,
                                    radius = maxR
                                ),
                                radius = maxR,
                                center = center
                            )
                            val r1 = maxR * (0.42f + pulse * 0.54f)
                            val r2 = maxR * (0.36f + ((pulse + 0.33f) % 1f) * 0.60f)
                            val r3 = maxR * (0.32f + ((pulse + 0.66f) % 1f) * 0.64f)
                            drawCircle(
                                color = primaryColor.copy(alpha = (1f - pulse) * 0.52f),
                                radius = r1,
                                center = center,
                                style = Stroke(width = 3.5f)
                            )
                            drawCircle(
                                color = secondaryColor.copy(alpha = (1f - ((pulse + 0.33f) % 1f)) * 0.42f),
                                radius = r2,
                                center = center,
                                style = Stroke(width = 3f)
                            )
                            drawCircle(
                                color = tertiaryColor.copy(alpha = (1f - ((pulse + 0.66f) % 1f)) * 0.35f),
                                radius = r3,
                                center = center,
                                style = Stroke(width = 2.5f)
                            )
                            // Orbiting satellite dots
                            val orbitRadius = maxR * 0.78f
                            drawCircle(
                                color = primaryColor.copy(alpha = 0.22f),
                                radius = orbitRadius,
                                center = center,
                                style = Stroke(width = 1.5f)
                            )
                            val sat1 = Offset(
                                center.x + cos(orbitAngle) * orbitRadius,
                                center.y + sin(orbitAngle) * orbitRadius
                            )
                            val sat2 = Offset(
                                center.x + cos(orbitAngle + PI.toFloat()) * orbitRadius,
                                center.y + sin(orbitAngle + PI.toFloat()) * orbitRadius
                            )
                            drawCircle(color = primaryColor, radius = 6.5f, center = sat1)
                            drawCircle(color = secondaryColor, radius = 5.5f, center = sat2)
                        }
                        Box(
                            modifier = Modifier
                                .size(92.dp)
                                .scale(breatheScale)
                                .clip(CircleShape)
                                .background(
                                    Brush.linearGradient(
                                        listOf(primaryColor, secondaryColor)
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.HeadsetMic,
                                contentDescription = "Hands-free rider voice assistant",
                                tint = Color.White,
                                modifier = Modifier.size(44.dp)
                            )
                        }
                    }

                    VoiceEqualizerBars(
                        active = true,
                        rmsNormalized = 0.55f,
                        barColor = primaryColor
                    )

                    HudStatusPill(
                        text = "SAY \"HEY $cleanAssistant\" · ZERO SCREEN TOUCH",
                        icon = Icons.Default.RecordVoiceOver,
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        pulseDot = true
                    )
                }
            }

            // Crisp Hero Headline
            StaggeredHudReveal(index = 1) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Eyes on the road.\nJust call her name.",
                        style = MaterialTheme.typography.displayMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Hands-free multilingual co-pilot for Indian delivery & ride partners — continuous Accept/Decline, live routes, and private chat in 12 languages.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Swipeable Animated Feature Story Deck (HorizontalPager)
            StaggeredHudReveal(index = 2) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    HorizontalPager(
                        state = pagerState,
                        pageSpacing = 12.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("intro_feature_pager")
                    ) { pageIndex ->
                        val slide = slides[pageIndex]
                        val accent = when (pageIndex % 3) {
                            0 -> MaterialTheme.colorScheme.primary
                            1 -> MaterialTheme.colorScheme.secondary
                            else -> MaterialTheme.colorScheme.tertiary
                        }
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                            border = BorderStroke(1.5.dp, accent.copy(alpha = 0.45f)),
                            shape = RoundedCornerShape(22.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        Brush.linearGradient(
                                            listOf(accent.copy(alpha = 0.14f), Color.Transparent)
                                        )
                                    )
                                    .padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    HudStatusPill(
                                        text = slide.badge,
                                        containerColor = accent.copy(alpha = 0.18f),
                                        contentColor = accent
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(accent.copy(alpha = 0.16f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = slide.icon,
                                            contentDescription = null,
                                            tint = accent,
                                            modifier = Modifier.size(24.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = slide.title,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = slide.subtitle,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.VolumeUp,
                                            contentDescription = null,
                                            tint = accent,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = slide.voiceExample,
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = accent
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Spring-animated Pill Pager Indicator
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        repeat(slides.size) { idx ->
                            val selected = pagerState.currentPage == idx
                            val dotWidth by animateDpAsState(
                                targetValue = if (selected) 26.dp else 8.dp,
                                animationSpec = spring(dampingRatio = 0.7f, stiffness = 360f),
                                label = "intro_dot_width"
                            )
                            Box(
                                modifier = Modifier
                                    .padding(horizontal = 3.dp)
                                    .height(7.dp)
                                    .width(dotWidth)
                                    .clip(RoundedCornerShape(50))
                                    .background(
                                        if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.outlineVariant
                                    )
                            )
                        }
                    }
                }
            }

            // Assistant Wake-Word Name Picker Card
            StaggeredHudReveal(index = 3) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.animateContentSize(spring(dampingRatio = 0.85f))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        HudSectionHeader(
                            title = "Name Your Voice Assistant",
                            subtitle = "Say her name anytime — no screen touch needed",
                            icon = Icons.Default.RecordVoiceOver,
                            accent = MaterialTheme.colorScheme.secondary,
                            trailing = {
                                IconButton(
                                    onClick = { onPreviewAssistantName(cleanAssistant, selectedLanguage) },
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.secondaryContainer)
                                        .testTag("intro_preview_assistant_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.VolumeUp,
                                        contentDescription = "Hear $cleanAssistant greet you",
                                        tint = MaterialTheme.colorScheme.secondary
                                    )
                                }
                            }
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            WakeWordMatcher.presetNames.forEach { preset ->
                                FilterChip(
                                    selected = cleanAssistant.equals(preset, ignoreCase = true),
                                    onClick = {
                                        assistantName = preset
                                        onPreviewAssistantName(preset, selectedLanguage)
                                    },
                                    label = { Text(preset, style = MaterialTheme.typography.labelLarge) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.secondary,
                                        selectedLabelColor = MaterialTheme.colorScheme.onSecondary
                                    ),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("intro_wake_${preset.lowercase().replace(" ", "_")}")
                                )
                            }
                        }

                        OutlinedTextField(
                            value = assistantName,
                            onValueChange = { assistantName = it.take(18) },
                            label = { Text("Or type a custom wake name") },
                            supportingText = {
                                Text("Works with \"Hey $cleanAssistant\", \"$cleanAssistant accept\", or \"Rider Bol\".")
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("intro_custom_wake_name_input")
                        )
                    }
                }
            }

            // 12-Language Selector Card
            StaggeredHudReveal(index = 4) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.animateContentSize(spring(dampingRatio = 0.85f))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        HudSectionHeader(
                            title = "Choose Your Voice Language",
                            subtitle = "Tap any language to hear a greeting preview",
                            icon = Icons.Default.VolumeUp,
                            accent = MaterialTheme.colorScheme.primary,
                            trailing = {
                                IconButton(
                                    onClick = { onPreviewLanguage(selectedLanguage) },
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primaryContainer)
                                        .testTag("intro_test_voice_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.VolumeUp,
                                        contentDescription = "Hear greeting preview in ${selectedLanguage.englishName}",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        )

                        // Smoothly crossfading spoken greeting preview box
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            AnimatedContent(
                                targetState = selectedLanguage,
                                transitionSpec = {
                                    (fadeIn(tween(200)) + slideInHorizontally { it / 12 }) togetherWith
                                        (fadeOut(tween(150)) + slideOutHorizontally { -it / 12 })
                                },
                                label = "greeting_preview"
                            ) { lang ->
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = "${lang.nativeName} · ${lang.englishName}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "\"${lang.greeting}\"",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }

                        AnimatedVisibility(
                            visible = missingTtsLanguage == selectedLanguage,
                            enter = fadeIn() + expandVertically(),
                            exit = fadeOut() + shrinkVertically()
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.tertiaryContainer
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Info,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.tertiary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = "${selectedLanguage.englishName} voice pack is not installed on this phone yet. Preview skipped gracefully.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = onInstallTtsVoice,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 56.dp)
                                            .testTag("install_tts_voice_button")
                                    ) {
                                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Install ${selectedLanguage.englishName} Voice Data")
                                    }
                                }
                            }
                        }

                        Text(
                            text = "PRIORITY LANGUAGES",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            priorityLanguages.forEach { lang ->
                                LanguageChoiceChip(
                                    lang = lang,
                                    selected = lang == selectedLanguage,
                                    onSelect = {
                                        selectedLanguage = lang
                                        onPreviewLanguage(lang)
                                    }
                                )
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        Text(
                            text = "MORE INDIAN LANGUAGES",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.Bold
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            otherLanguages.forEach { lang ->
                                LanguageChoiceChip(
                                    lang = lang,
                                    selected = lang == selectedLanguage,
                                    onSelect = {
                                        selectedLanguage = lang
                                        onPreviewLanguage(lang)
                                    }
                                )
                            }
                        }
                    }
                }
            }

            StaggeredHudReveal(index = 5) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilledTonalButton(
                        onClick = { launchHandsFreeVoiceSetup() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(58.dp)
                            .testTag("intro_voice_setup_button"),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        ),
                        contentPadding = PaddingValues(horizontal = 20.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Mic,
                            contentDescription = "Start hands-free voice setup"
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Start Hands-Free Voice Setup",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Button(
                        onClick = { onContinue(selectedLanguage, cleanAssistant) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(58.dp)
                            .testTag("intro_get_started_button"),
                        shape = RoundedCornerShape(16.dp),
                        contentPadding = PaddingValues(horizontal = 20.dp)
                    ) {
                        Text(
                            text = "Continue with $cleanAssistant (${selectedLanguage.nativeName})",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = null
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun LanguageChoiceChip(
    lang: RiderLanguage,
    selected: Boolean,
    onSelect: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onSelect,
        label = {
            Text(
                text = "${lang.nativeName} · ${lang.englishName.substringBefore(" ")}",
                style = MaterialTheme.typography.labelLarge
            )
        },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primary,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
        ),
        modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag("intro_lang_${lang.code}")
    )
}

@Composable
fun AuthScreen(
    initialName: String,
    initialPhone: String,
    cityName: String,
    selectedLanguage: RiderLanguage,
    onBackToIntro: () -> Unit,
    onAutoDetectCity: () -> Unit,
    onStartVoiceSetup: () -> Unit,
    onAuthenticated: (name: String, phone: String) -> Unit
) {
    val context = LocalContext.current
    var name by remember { mutableStateOf(initialName) }
    var phone by remember { mutableStateOf(initialPhone) }
    var otp by remember { mutableStateOf("") }
    var otpSent by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(initialName) {
        if (initialName.isNotBlank() && name.isBlank()) {
            name = initialName
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        // Whether granted or denied, autoDetectCityAndFuelPrice gracefully resolves GPS or defaults to Bengaluru.
        onAutoDetectCity()
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) onStartVoiceSetup()
    }

    fun requestCityAutoDetect() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            onAutoDetectCity()
        } else {
            locationPermissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
    }

    fun requestVoiceSetupFromAuth() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            onStartVoiceSetup()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.colorScheme.surface
                    )
                )
            )
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = onBackToIntro,
                    modifier = Modifier
                        .heightIn(min = 56.dp)
                        .testTag("auth_back_intro_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(selectedLanguage.nativeName, style = MaterialTheme.typography.labelLarge)
                }
                HudStatusPill(
                    text = "On-Device Only",
                    icon = Icons.Default.Security,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }

            HudStepTracker(
                steps = listOf("Language", if (otpSent) "6-Digit OTP" else "Rider Details"),
                currentStepIndex = 1,
                completedCount = 1
            )

            StaggeredHudReveal(index = 0) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Rider Sign In",
                        style = MaterialTheme.typography.displayMedium
                    )
                    Text(
                        text = "Your profile, vehicle rules, and Inspector logs stay on your phone. Customer names, numbers, and addresses are never stored.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Hands-Free Voice Setup shortcut banner
            StaggeredHudReveal(index = 1) {
                Surface(
                    onClick = { requestVoiceSetupFromAuth() },
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .testTag("auth_voice_setup_card")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Mic,
                                contentDescription = "Voice setup",
                                tint = MaterialTheme.colorScheme.secondary
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Prefer Zero-Touch Voice Setup?",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Text(
                                text = "Speak your name, city & wake word hands-free.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
            }

            StaggeredHudReveal(index = 2) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.animateContentSize(spring(dampingRatio = 0.82f))
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        OutlinedTextField(
                            value = name,
                            onValueChange = {
                                name = it
                                errorMessage = null
                            },
                            label = { Text("Rider Name (required)") },
                            leadingIcon = { Icon(Icons.Default.Person, contentDescription = null) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("auth_name_input")
                        )

                        OutlinedTextField(
                            value = phone,
                            onValueChange = { input ->
                                phone = input.filter { it.isDigit() }.take(10)
                                errorMessage = null
                            },
                            label = { Text("10-Digit Indian Mobile") },
                            prefix = { Text("+91 ") },
                            leadingIcon = { Icon(Icons.Default.PhoneAndroid, contentDescription = null) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("auth_phone_input")
                        )

                        // Operating City & Resilient Auto-Detect GPS Row
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.LocationOn,
                                        contentDescription = "Operating city",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Column {
                                        Text(
                                            text = "OPERATING CITY",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = cityName.ifBlank { "Bengaluru" },
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                                FilledTonalButton(
                                    onClick = { requestCityAutoDetect() },
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("auth_auto_detect_city_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.MyLocation,
                                        contentDescription = "Auto-detect city",
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Auto-Detect")
                                }
                            }
                        }

                        AnimatedContent(
                            targetState = otpSent,
                            transitionSpec = {
                                (fadeIn(tween(220)) + slideInHorizontally { it / 8 }) togetherWith
                                    (fadeOut(tween(150)) + slideOutHorizontally { -it / 8 })
                            },
                            label = "otp_step_transition"
                        ) { isOtpStep ->
                            if (!isOtpStep) {
                                Button(
                                    onClick = {
                                        when {
                                            name.trim().length < 2 -> errorMessage = "Please enter your name (required)."
                                            phone.length != 10 -> errorMessage = "Enter a valid 10-digit Indian mobile number."
                                            else -> {
                                                errorMessage = null
                                                otpSent = true
                                            }
                                        }
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(58.dp)
                                        .testTag("auth_send_otp_button"),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text("Continue to 6-Digit Demo OTP", style = MaterialTheme.typography.titleMedium)
                                    Spacer(Modifier.width(8.dp))
                                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
                                }
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.tertiaryContainer,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.4f))
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(12.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Info,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.tertiary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Text(
                                                text = "Demo OTP: Enter any 6 digits (no SMS permission needed). Keypad auto-focuses below.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onTertiaryContainer
                                            )
                                        }
                                    }

                                    AutoFocusSixDigitOtpInput(
                                        otp = otp,
                                        onOtpChange = { input ->
                                            otp = input.filter { it.isDigit() }.take(6)
                                            errorMessage = null
                                        }
                                    )

                                    Button(
                                        onClick = {
                                            when {
                                                name.trim().length < 2 -> errorMessage = "Rider name is required."
                                                otp.length != 6 -> errorMessage = "Please enter any 6 digits for Demo OTP."
                                                else -> onAuthenticated(name.trim(), "+91$phone")
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.secondary,
                                            contentColor = MaterialTheme.colorScheme.onSecondary
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(58.dp)
                                            .testTag("auth_verify_button"),
                                        shape = RoundedCornerShape(14.dp)
                                    ) {
                                        Icon(Icons.Default.CheckCircle, contentDescription = null)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Verify Demo OTP & Ride", style = MaterialTheme.typography.titleMedium)
                                    }
                                }
                            }
                        }

                        AnimatedVisibility(visible = errorMessage != null) {
                            errorMessage?.let { err ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.errorContainer
                                ) {
                                    Text(
                                        text = err,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(10.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Custom 6-digit auto-focus segmented OTP box view that reliably opens the numeric
 * software keyboard on mount and on tap of any digit box.
 */
@Composable
private fun AutoFocusSixDigitOtpInput(
    otp: String,
    onOtpChange: (String) -> Unit
) {
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) {
        delay(120L)
        focusRequester.requestFocus()
        keyboardController?.show()
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                focusRequester.requestFocus()
                keyboardController?.show()
            }
    ) {
        BasicTextField(
            value = otp,
            onValueChange = onOtpChange,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            singleLine = true,
            cursorBrush = SolidColor(Color.Transparent),
            modifier = Modifier
                .size(1.dp)
                .alpha(0f)
                .focusRequester(focusRequester)
                .testTag("auth_otp_input")
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            repeat(6) { idx ->
                val char = otp.getOrNull(idx)?.toString() ?: ""
                val isCurrent = idx == otp.length.coerceAtMost(5)
                val isFilled = idx < otp.length
                val borderColor = when {
                    isFilled -> MaterialTheme.colorScheme.secondary
                    isCurrent -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.outlineVariant
                }
                val bgColor = when {
                    isFilled -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                    isCurrent -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                    else -> MaterialTheme.colorScheme.surfaceContainerHigh
                }
                Surface(
                    onClick = {
                        focusRequester.requestFocus()
                        keyboardController?.show()
                    },
                    shape = RoundedCornerShape(14.dp),
                    color = bgColor,
                    border = BorderStroke(
                        width = if (isCurrent || isFilled) 2.dp else 1.dp,
                        color = borderColor
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(58.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = if (char.isNotEmpty()) char else if (isCurrent) "•" else "",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (char.isNotEmpty()) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                            },
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}
