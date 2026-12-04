package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.domain.model.PlayerThemeStyle

private val MidnightCinemaScheme = darkColorScheme(
    primary = CyanElectric,
    onPrimary = ObsidianBg,
    primaryContainer = CyanContainer,
    onPrimaryContainer = CyanElectric,
    secondary = AmberCinema,
    onSecondary = ObsidianBg,
    tertiary = CoralAccent,
    background = ObsidianBg,
    onBackground = SlateText,
    surface = MidnightSurface,
    onSurface = SlateText,
    surfaceVariant = MidnightSurfaceVariant,
    onSurfaceVariant = SlateMuted,
    outline = OutlineDark,
    error = CoralAccent
)

private val AmoledScheme = MidnightCinemaScheme.copy(
    background = AmoledBg,
    surface = AmoledSurface,
    surfaceVariant = Color(0xFF141822)
)

private val CrimsonStudioScheme = MidnightCinemaScheme.copy(
    primary = CrimsonPrimary,
    onPrimary = Color.White,
    primaryContainer = CrimsonContainer,
    onPrimaryContainer = Color(0xFFFFB3C1),
    secondary = CrimsonSecondary
)

private val OceanicTealScheme = MidnightCinemaScheme.copy(
    primary = TealPrimary,
    onPrimary = ObsidianBg,
    primaryContainer = TealContainer,
    onPrimaryContainer = TealPrimary,
    secondary = TealSecondary
)

private val DaylightScheme = lightColorScheme(
    primary = DaylightPrimary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFBDE9FA),
    onPrimaryContainer = Color(0xFF001F28),
    secondary = Color(0xFFD97706),
    tertiary = CoralAccent,
    background = DaylightBg,
    onBackground = DaylightText,
    surface = DaylightSurface,
    onSurface = DaylightText,
    surfaceVariant = DaylightSurfaceVariant,
    onSurfaceVariant = DaylightMuted,
    outline = Color(0xFFCBD5E1),
    error = Color(0xFFDC2626)
)

val PdShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp)
)

@Composable
fun PdPlayerTheme(
    themeStyle: PlayerThemeStyle = PlayerThemeStyle.MIDNIGHT_CINEMA,
    content: @Composable () -> Unit
) {
    val colorScheme = when (themeStyle) {
        PlayerThemeStyle.MIDNIGHT_CINEMA -> MidnightCinemaScheme
        PlayerThemeStyle.AMOLED_BLACK -> AmoledScheme
        PlayerThemeStyle.CRIMSON_STUDIO -> CrimsonStudioScheme
        PlayerThemeStyle.OCEANIC_TEAL -> OceanicTealScheme
        PlayerThemeStyle.DAYLIGHT_LIGHT -> DaylightScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = PdTypography,
        shapes = PdShapes,
        content = content
    )
}
