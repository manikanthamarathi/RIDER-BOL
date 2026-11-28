package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val RiderDarkColorScheme = darkColorScheme(
    primary = SignalSaffron,
    onPrimary = Color(0xFF1A0900),
    primaryContainer = SaffronContainerDark,
    onPrimaryContainer = SignalSaffronLight,
    secondary = EmeraldGo,
    onSecondary = Color(0xFF002112),
    secondaryContainer = EmeraldContainerDark,
    onSecondaryContainer = Color(0xFF7AF2B8),
    tertiary = SkyPulse,
    onTertiary = Color(0xFF001F2E),
    tertiaryContainer = SkyContainerDark,
    onTertiaryContainer = Color(0xFFB5E6FD),
    error = CrimsonBrake,
    onError = Color.White,
    errorContainer = CrimsonContainerDark,
    onErrorContainer = Color(0xFFFFB4AB),
    background = AsphaltDeep,
    onBackground = ChalkWhite,
    surface = AsphaltSurface,
    onSurface = ChalkWhite,
    surfaceVariant = CarbonCard,
    onSurfaceVariant = ChalkMuted,
    surfaceContainerLow = AsphaltSurface,
    surfaceContainer = CarbonCard,
    surfaceContainerHigh = CarbonElevated,
    outline = RoadOutline,
    outlineVariant = Color(0xFF232C3D)
)

private val RiderLightColorScheme = lightColorScheme(
    primary = SignalSaffronDark,
    onPrimary = Color.White,
    primaryContainer = SaffronContainerLight,
    onPrimaryContainer = Color(0xFF3E1600),
    secondary = EmeraldGoDark,
    onSecondary = Color.White,
    secondaryContainer = EmeraldContainerLight,
    onSecondaryContainer = Color(0xFF00331C),
    tertiary = SkyPulseDark,
    onTertiary = Color.White,
    tertiaryContainer = SkyContainerLight,
    onTertiaryContainer = Color(0xFF002A40),
    error = CrimsonBrakeDark,
    onError = Color.White,
    errorContainer = CrimsonContainerLight,
    onErrorContainer = Color(0xFF410002),
    background = DaylightBg,
    onBackground = InkDeep,
    surface = DaylightSurface,
    onSurface = InkDeep,
    surfaceVariant = DaylightCard,
    onSurfaceVariant = InkMuted,
    surfaceContainerLow = DaylightSurface,
    surfaceContainer = DaylightCard,
    surfaceContainerHigh = Color(0xFFE2DFD5),
    outline = DaylightOutline,
    outlineVariant = Color(0xFFE5E7EB)
)

val RiderBolShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun RiderBolTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) RiderDarkColorScheme else RiderLightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = RiderBolTypography,
        shapes = RiderBolShapes,
        content = content
    )
}
