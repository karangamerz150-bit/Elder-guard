package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

enum class AppThemeMode(val key: String, val displayLabel: String) {
    SYSTEM("SYSTEM", "System"),
    LIGHT("LIGHT", "Light"),
    DARK("DARK", "Dark");

    companion object {
        fun fromKey(key: String?): AppThemeMode {
            return entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: SYSTEM
        }
    }
}

private val ElderGuardLightColorScheme = lightColorScheme(
    primary = DeepNavy,
    onPrimary = Color.White,
    primaryContainer = SoftRoyalSurface,
    onPrimaryContainer = OnSoftRoyal,
    secondary = RoyalBlue,
    onSecondary = Color.White,
    secondaryContainer = SoftRoyalSurface,
    onSecondaryContainer = OnSoftRoyal,
    tertiary = ElegantGold,
    onTertiary = DeepNavy,
    tertiaryContainer = SoftGoldSurface,
    onTertiaryContainer = OnSoftGold,
    error = EmergencyCrimson,
    onError = Color.White,
    errorContainer = SoftCrimsonSurface,
    onErrorContainer = OnSoftCrimson,
    background = CleanCanvasLight,
    onBackground = InkPrimaryLight,
    surface = CrispSurfaceWhite,
    onSurface = InkPrimaryLight,
    surfaceVariant = SoftSlateContainerLight,
    onSurfaceVariant = InkSecondaryLight,
    outline = SubtleBorderLight,
    outlineVariant = SubtleBorderLight
)

private val ElderGuardDarkColorScheme = darkColorScheme(
    primary = RoyalBlueLight,
    onPrimary = DeepNavy,
    primaryContainer = NavyCardDark,
    onPrimaryContainer = InkPrimaryDark,
    secondary = LuminousGold,
    onSecondary = DeepNavy,
    secondaryContainer = Color(0xFF2B2412),
    onSecondaryContainer = LuminousGold,
    tertiary = LuminousGold,
    onTertiary = DeepNavy,
    tertiaryContainer = Color(0xFF2E2410),
    onTertiaryContainer = LuminousGold,
    error = Color(0xFFFF6B6B),
    onError = Color(0xFF3F0A0A),
    errorContainer = Color(0xFF4A1414),
    onErrorContainer = Color(0xFFFFDAD6),
    background = MidnightNavy,
    onBackground = InkPrimaryDark,
    surface = NavySurfaceDark,
    onSurface = InkPrimaryDark,
    surfaceVariant = NavyCardDark,
    onSurfaceVariant = InkSecondaryDark,
    outline = NavyBorderDark,
    outlineVariant = NavyBorderDark
)

private val ElderGuardShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun ElderGuardTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) {
        ElderGuardDarkColorScheme
    } else {
        ElderGuardLightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = ElderGuardTypography,
        shapes = ElderGuardShapes,
        content = content
    )
}
