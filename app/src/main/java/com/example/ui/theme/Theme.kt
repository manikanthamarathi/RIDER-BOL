package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

@Immutable
data class VoicePulsePalette(
    val listeningCore: Color,
    val listeningOnCore: Color,
    val listeningContainer: Color,
    val listeningOnContainer: Color,
    val processingCore: Color,
    val processingOnCore: Color,
    val processingContainer: Color,
    val processingOnContainer: Color,
    val speakingCore: Color,
    val speakingOnCore: Color,
    val speakingContainer: Color,
    val speakingOnContainer: Color
)

private val LightVoicePulsePalette = VoicePulsePalette(
    listeningCore = RouteBlue,
    listeningOnCore = Color.White,
    listeningContainer = RouteBlueSoftBg,
    listeningOnContainer = RouteBlueOnSoft,
    processingCore = VoiceProcessingYellow,
    processingOnCore = VoiceProcessingYellowOnCore,
    processingContainer = VoiceProcessingYellowSoftBg,
    processingOnContainer = VoiceProcessingYellowOnSoft,
    speakingCore = PartnerGreen,
    speakingOnCore = Color.White,
    speakingContainer = PartnerGreenSoftBg,
    speakingOnContainer = Color(0xFF064E15)
)

private val DarkVoicePulsePalette = VoicePulsePalette(
    listeningCore = RouteBlueBright,
    listeningOnCore = Color.White,
    listeningContainer = RouteBlueDarkBg,
    listeningOnContainer = RouteBlueLightText,
    processingCore = VoiceProcessingYellowBright,
    processingOnCore = VoiceProcessingYellowOnCore,
    processingContainer = VoiceProcessingYellowDarkBg,
    processingOnContainer = VoiceProcessingYellowLightText,
    speakingCore = PartnerGreenBright,
    speakingOnCore = Color(0xFF04260D),
    speakingContainer = PartnerGreenDarkBg,
    speakingOnContainer = PartnerGreenLight
)

val LocalVoicePulseColors = staticCompositionLocalOf { LightVoicePulsePalette }

private val RiderLightColorScheme = lightColorScheme(
    primary = PartnerGreen,
    onPrimary = Color.White,
    primaryContainer = PartnerGreenSoftBg,
    onPrimaryContainer = Color(0xFF064E15),
    secondary = PartnerGreen,
    onSecondary = Color.White,
    secondaryContainer = BlinkitYellowSoft,
    onSecondaryContainer = BlinkitYellowInk,
    tertiary = WarmAmber,
    onTertiary = Color.White,
    tertiaryContainer = WarmAmberSoftBg,
    onTertiaryContainer = Color(0xFF78350F),
    error = CrimsonBrake,
    onError = Color.White,
    errorContainer = CrimsonContainerLight,
    onErrorContainer = Color(0xFF7F1D1D),
    background = DaylightCanvas,
    onBackground = InkPrimary,
    surface = DaylightWhite,
    onSurface = InkPrimary,
    surfaceVariant = DaylightSubtle,
    onSurfaceVariant = InkSecondary,
    surfaceContainerLowest = DaylightWhite,
    surfaceContainerLow = DaylightWhite,
    surfaceContainer = DaylightWhite,
    surfaceContainerHigh = DaylightSubtle,
    surfaceContainerHighest = DaylightHighest,
    outline = BorderLight,
    outlineVariant = HairlineLight
)

private val RiderDarkColorScheme = darkColorScheme(
    primary = PartnerGreenBright,
    onPrimary = Color(0xFF04260D),
    primaryContainer = PartnerGreenDarkBg,
    onPrimaryContainer = PartnerGreenLight,
    secondary = PartnerGreenBright,
    onSecondary = Color(0xFF04260D),
    secondaryContainer = WarmAmberDarkBg,
    onSecondaryContainer = WarmAmberLightText,
    tertiary = WarmAmberBright,
    onTertiary = Color(0xFF261702),
    tertiaryContainer = WarmAmberDarkBg,
    onTertiaryContainer = WarmAmberLightText,
    error = CrimsonBrakeBright,
    onError = Color.White,
    errorContainer = CrimsonContainerDark,
    onErrorContainer = Color(0xFFFECACA),
    background = NightCanvas,
    onBackground = NightInk,
    surface = NightSurface,
    onSurface = NightInk,
    surfaceVariant = NightCard,
    onSurfaceVariant = NightMuted,
    surfaceContainerLowest = NightCanvas,
    surfaceContainerLow = NightSurface,
    surfaceContainer = NightCard,
    surfaceContainerHigh = NightElevated,
    surfaceContainerHighest = Color(0xFF313741),
    outline = NightBorder,
    outlineVariant = Color(0xFF2B3038)
)

val RiderBolShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp)
)

@Composable
fun RiderBolTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) RiderDarkColorScheme else RiderLightColorScheme
    val voicePulseColors = if (darkTheme) DarkVoicePulsePalette else LightVoicePulsePalette
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    CompositionLocalProvider(LocalVoicePulseColors provides voicePulseColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = RiderBolTypography,
            shapes = RiderBolShapes,
            content = content
        )
    }
}
