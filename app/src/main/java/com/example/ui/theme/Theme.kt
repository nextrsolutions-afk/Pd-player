package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.domain.model.PlayerThemeStyle

@Immutable
data class PdAccentPair(
    val accent: Color,
    val container: Color
)

@Immutable
data class PdAccentPalette(
    val isDark: Boolean,
    val cyan: PdAccentPair,
    val violet: PdAccentPair,
    val emerald: PdAccentPair,
    val amber: PdAccentPair,
    val coral: PdAccentPair,
    val sky: PdAccentPair
)

private val DarkAccentPalette = PdAccentPalette(
    isDark = true,
    cyan = PdAccentPair(AccentCyanDark, AccentCyanContainerDark),
    violet = PdAccentPair(AccentVioletDark, AccentVioletContainerDark),
    emerald = PdAccentPair(AccentEmeraldDark, AccentEmeraldContainerDark),
    amber = PdAccentPair(AccentAmberDark, AccentAmberContainerDark),
    coral = PdAccentPair(AccentCoralDark, AccentCoralContainerDark),
    sky = PdAccentPair(AccentSkyDark, AccentSkyContainerDark)
)

private val LightAccentPalette = PdAccentPalette(
    isDark = false,
    cyan = PdAccentPair(AccentCyanLight, AccentCyanContainerLight),
    violet = PdAccentPair(AccentVioletLight, AccentVioletContainerLight),
    emerald = PdAccentPair(AccentEmeraldLight, AccentEmeraldContainerLight),
    amber = PdAccentPair(AccentAmberLight, AccentAmberContainerLight),
    coral = PdAccentPair(AccentCoralLight, AccentCoralContainerLight),
    sky = PdAccentPair(AccentSkyLight, AccentSkyContainerLight)
)

val LocalPdAccents = staticCompositionLocalOf { DarkAccentPalette }

private val MidnightCinemaScheme = darkColorScheme(
    primary = CyanElectric,
    onPrimary = ObsidianBg,
    primaryContainer = CyanContainer,
    onPrimaryContainer = CyanOnContainer,
    secondary = AmberCinema,
    onSecondary = ObsidianBg,
    secondaryContainer = AmberContainerDark,
    onSecondaryContainer = AmberOnContainerDark,
    tertiary = RoseFavoriteDark,
    onTertiary = ObsidianBg,
    tertiaryContainer = RoseContainerDark,
    onTertiaryContainer = RoseOnContainerDark,
    background = ObsidianBg,
    onBackground = SlateText,
    surface = MidnightSurface,
    onSurface = SlateText,
    surfaceVariant = MidnightSurfaceVariant,
    onSurfaceVariant = SlateMuted,
    outline = OutlineDark,
    outlineVariant = OutlineVariantDark,
    error = ErrorCoralDark,
    onError = Color(0xFF2B0606),
    errorContainer = ErrorContainerDark,
    onErrorContainer = ErrorOnContainerDark
)

private val AmoledScheme = MidnightCinemaScheme.copy(
    background = AmoledBg,
    surface = AmoledSurface,
    surfaceVariant = AmoledSurfaceVariant
)

private val CrimsonStudioScheme = MidnightCinemaScheme.copy(
    primary = CrimsonPrimary,
    onPrimary = ObsidianBg,
    primaryContainer = CrimsonContainer,
    onPrimaryContainer = CrimsonOnContainer,
    secondary = CrimsonSecondary,
    tertiary = CrimsonTertiary
)

private val OceanicTealScheme = MidnightCinemaScheme.copy(
    primary = TealPrimary,
    onPrimary = ObsidianBg,
    primaryContainer = TealContainer,
    onPrimaryContainer = TealOnContainer,
    secondary = TealSecondary,
    secondaryContainer = TealSecondaryContainer,
    onSecondaryContainer = TealOnSecondaryContainer,
    tertiary = TealTertiary
)

private val DaylightScheme = lightColorScheme(
    primary = DaylightPrimary,
    onPrimary = Color.White,
    primaryContainer = AccentCyanContainerLight,
    onPrimaryContainer = Color(0xFF0C4A6E),
    secondary = DaylightSecondary,
    onSecondary = Color.White,
    secondaryContainer = DaylightSecondaryContainer,
    onSecondaryContainer = DaylightOnSecondaryContainer,
    tertiary = DaylightTertiary,
    onTertiary = Color.White,
    tertiaryContainer = DaylightTertiaryContainer,
    onTertiaryContainer = DaylightOnTertiaryContainer,
    background = DaylightBg,
    onBackground = DaylightText,
    surface = DaylightSurface,
    onSurface = DaylightText,
    surfaceVariant = DaylightSurfaceVariant,
    onSurfaceVariant = DaylightMuted,
    outline = Color(0xFFCBD5E1),
    outlineVariant = Color(0xFFE2E8F0),
    error = DaylightError,
    onError = Color.White,
    errorContainer = DaylightErrorContainer,
    onErrorContainer = DaylightOnErrorContainer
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
    val isDaylight = themeStyle == PlayerThemeStyle.DAYLIGHT_LIGHT
    val colorScheme = when (themeStyle) {
        PlayerThemeStyle.MIDNIGHT_CINEMA -> MidnightCinemaScheme
        PlayerThemeStyle.AMOLED_BLACK -> AmoledScheme
        PlayerThemeStyle.CRIMSON_STUDIO -> CrimsonStudioScheme
        PlayerThemeStyle.OCEANIC_TEAL -> OceanicTealScheme
        PlayerThemeStyle.DAYLIGHT_LIGHT -> DaylightScheme
    }
    val primaryPair = PdAccentPair(colorScheme.primary, colorScheme.primaryContainer)
    val secondaryPair = PdAccentPair(colorScheme.secondary, colorScheme.secondaryContainer)
    val tertiaryPair = PdAccentPair(colorScheme.tertiary, colorScheme.tertiaryContainer)
    val accents = PdAccentPalette(
        isDark = !isDaylight,
        cyan = primaryPair,
        violet = secondaryPair,
        emerald = if (isDaylight) PdAccentPair(AccentEmeraldLight, AccentEmeraldContainerLight) else PdAccentPair(AccentEmeraldDark, AccentEmeraldContainerDark),
        amber = if (isDaylight) PdAccentPair(AccentAmberLight, AccentAmberContainerLight) else PdAccentPair(AccentAmberDark, AccentAmberContainerDark),
        coral = tertiaryPair,
        sky = primaryPair
    )

    CompositionLocalProvider(LocalPdAccents provides accents) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = PdTypography,
            shapes = PdShapes,
            content = content
        )
    }
}
