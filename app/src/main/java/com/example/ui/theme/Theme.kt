package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DsDarkColorScheme = darkColorScheme(
    primary = ProAmber,
    onPrimary = ObsidianBlack,
    primaryContainer = ProAmberContainer,
    onPrimaryContainer = ProAmber,
    secondary = OpticalCyan,
    onSecondary = ObsidianBlack,
    secondaryContainer = OpticalCyanContainer,
    onSecondaryContainer = OpticalCyan,
    tertiary = NightIndigo,
    onTertiary = CrispWhite,
    background = ObsidianBlack,
    onBackground = CrispWhite,
    surface = ObsidianSurface,
    onSurface = CrispWhite,
    surfaceVariant = TitaniumSurface,
    onSurfaceVariant = TitaniumTextSecondary,
    surfaceContainerHigh = TitaniumElevated,
    outline = TitaniumBorder,
    error = RecordCrimson,
    onError = CrispWhite,
    errorContainer = RecordCrimsonContainer,
    onErrorContainer = Color(0xFFFFB4AB)
)

private val DsMidnightColorScheme = darkColorScheme(
    primary = MidnightAccent,
    onPrimary = MidnightBg,
    primaryContainer = Color(0xFF163360),
    onPrimaryContainer = Color(0xFFBFDBFE),
    secondary = ProAmber,
    onSecondary = MidnightBg,
    secondaryContainer = Color(0xFF2F2308),
    onSecondaryContainer = ProAmber,
    tertiary = OpticalCyan,
    onTertiary = MidnightBg,
    background = MidnightBg,
    onBackground = CrispWhite,
    surface = MidnightSurface,
    onSurface = CrispWhite,
    surfaceVariant = MidnightCard,
    onSurfaceVariant = Color(0xFF9FB2D6),
    surfaceContainerHigh = MidnightElevated,
    outline = MidnightBorder,
    error = RecordCrimson,
    onError = CrispWhite,
    errorContainer = RecordCrimsonContainer,
    onErrorContainer = Color(0xFFFFB4AB)
)

private val DsAmoledColorScheme = darkColorScheme(
    primary = ProAmber,
    onPrimary = AmoledBlack,
    primaryContainer = Color(0xFF2B1F00),
    onPrimaryContainer = ProAmber,
    secondary = OpticalCyan,
    onSecondary = AmoledBlack,
    secondaryContainer = Color(0xFF0A2433),
    onSecondaryContainer = OpticalCyan,
    tertiary = NightIndigo,
    onTertiary = CrispWhite,
    background = AmoledBlack,
    onBackground = CrispWhite,
    surface = AmoledSurface,
    onSurface = CrispWhite,
    surfaceVariant = AmoledCard,
    onSurfaceVariant = TitaniumTextSecondary,
    surfaceContainerHigh = Color(0xFF18191E),
    outline = AmoledBorder,
    error = RecordCrimson,
    onError = CrispWhite,
    errorContainer = RecordCrimsonContainer,
    onErrorContainer = Color(0xFFFFB4AB)
)

private val DsLightColorScheme = lightColorScheme(
    primary = Color(0xFFD97706),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFEF3C7),
    onPrimaryContainer = Color(0xFF78350F),
    secondary = Color(0xFF0284C7),
    onSecondary = Color.White,
    background = LightTitaniumBg,
    onBackground = LightTextPrimary,
    surface = LightTitaniumSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = LightTitaniumCard,
    onSurfaceVariant = LightTextSecondary,
    outline = Color(0xFFCBD5E1),
    error = RecordCrimson,
    onError = Color.White
)

val DsShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

enum class AppThemeMode(val label: String) {
    LIGHT("Light"),
    DARK("Dark"),
    MIDNIGHT("Midnight"),
    AMOLED("AMOLED")
}

@Composable
fun DsCameraProTheme(
    themeMode: AppThemeMode = AppThemeMode.DARK,
    forceDarkViewfinder: Boolean = false,
    content: @Composable () -> Unit
) {
    val scheme = when {
        forceDarkViewfinder -> DsAmoledColorScheme
        themeMode == AppThemeMode.LIGHT -> DsLightColorScheme
        themeMode == AppThemeMode.MIDNIGHT -> DsMidnightColorScheme
        themeMode == AppThemeMode.AMOLED -> DsAmoledColorScheme
        else -> DsDarkColorScheme
    }
    MaterialTheme(
        colorScheme = scheme,
        typography = DsTypography,
        shapes = DsShapes,
        content = content
    )
}
