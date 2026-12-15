package com.uoai.captions.core.designsystem

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SliderColors
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object StudioColors {
    val Background = Color(0xFF0E1117)
    val Surface = Color(0xFF161B22)
    val SurfaceElevated = Color(0xFF1F2733)
    val Border = Color(0xFF2E3847)
    val TextPrimary = Color(0xFFF0F6FC)
    val TextSecondary = Color(0xFF9BA7B4)
    val Accent = Color(0xFF38BDF8)
    val OnAccent = Color(0xFF05202E)
    val AccentContainer = Color(0xFF0E374F)
    val OnAccentContainer = Color(0xFFD2F1FF)
    val Emerald = Color(0xFF10B981)
    val EmeraldContainer = Color(0xFF0D2E25)
    val OnEmeraldContainer = Color(0xFFA7F3D0)
    val Amber = Color(0xFFF59E0B)
    val AmberContainer = Color(0xFF33260B)
    val OnAmberContainer = Color(0xFFFDE68A)
    val Coral = Color(0xFFF87171)
    val CoralContainer = Color(0xFF381618)
    val OnCoralContainer = Color(0xFFFECACA)
}

private val StudioDarkColorScheme = darkColorScheme(
    primary = StudioColors.Accent,
    onPrimary = StudioColors.OnAccent,
    primaryContainer = StudioColors.AccentContainer,
    onPrimaryContainer = StudioColors.OnAccentContainer,
    secondary = StudioColors.Emerald,
    onSecondary = Color(0xFF042218),
    secondaryContainer = StudioColors.SurfaceElevated,
    onSecondaryContainer = StudioColors.TextPrimary,
    tertiary = StudioColors.Amber,
    onTertiary = Color(0xFF291B02),
    tertiaryContainer = StudioColors.AmberContainer,
    onTertiaryContainer = StudioColors.OnAmberContainer,
    error = StudioColors.Coral,
    onError = Color(0xFF2B0708),
    errorContainer = StudioColors.CoralContainer,
    onErrorContainer = StudioColors.OnCoralContainer,
    background = StudioColors.Background,
    onBackground = StudioColors.TextPrimary,
    surface = StudioColors.Surface,
    onSurface = StudioColors.TextPrimary,
    surfaceVariant = StudioColors.SurfaceElevated,
    onSurfaceVariant = StudioColors.TextSecondary,
    outline = StudioColors.Border,
    outlineVariant = Color(0xFF252D3A),
)

private val StudioTypography = Typography(
    headlineMedium = TextStyle(
        fontSize = 24.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.3).sp,
    ),
    titleLarge = TextStyle(
        fontSize = 20.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    bodyLarge = TextStyle(
        fontSize = 15.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Normal,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal,
    ),
    labelLarge = TextStyle(
        fontSize = 14.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
    ),
)

@Composable
fun studioSliderColors(): SliderColors = SliderDefaults.colors(
    thumbColor = StudioColors.Accent,
    activeTrackColor = StudioColors.Accent,
    inactiveTrackColor = StudioColors.Border,
    activeTickColor = Color.Transparent,
    inactiveTickColor = Color.Transparent,
)

@Composable
fun UoaiCaptionsTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = StudioDarkColorScheme,
        typography = StudioTypography,
        content = content,
    )
}
