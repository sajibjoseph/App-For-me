package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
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

@Immutable
data class RoomLedgerExtendedColors(
    val positive: Color,
    val positiveContainer: Color,
    val negative: Color,
    val negativeContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val heroStart: Color,
    val heroMid: Color,
    val heroEnd: Color,
    val heroGlow: Color,
    val cardBorder: Color,
    val subtleShadow: Color,
    val isDark: Boolean
)

val LocalExtendedColors = staticCompositionLocalOf {
    RoomLedgerExtendedColors(
        positive = Emerald600,
        positiveContainer = Emerald50,
        negative = Coral600,
        negativeContainer = Coral50,
        warning = Amber600,
        warningContainer = Amber50,
        heroStart = Slate900,
        heroMid = Emerald950,
        heroEnd = Emerald800,
        heroGlow = Emerald400,
        cardBorder = Slate200,
        subtleShadow = Color(0x140F172A),
        isDark = false
    )
}

private val LightColorScheme = lightColorScheme(
    primary = Emerald600,
    onPrimary = SurfaceWhite,
    primaryContainer = Emerald100,
    onPrimaryContainer = Emerald900,
    secondary = Emerald700,
    onSecondary = SurfaceWhite,
    secondaryContainer = Emerald100,
    onSecondaryContainer = Emerald900,
    tertiary = Sky600,
    onTertiary = SurfaceWhite,
    background = Slate50,
    onBackground = Slate900,
    surface = SurfaceWhite,
    onSurface = Slate900,
    surfaceVariant = Slate100,
    onSurfaceVariant = Slate600,
    outline = Slate300,
    outlineVariant = Slate200,
    error = Coral600,
    onError = SurfaceWhite,
    errorContainer = Coral50,
    onErrorContainer = Coral600
)

private val DarkColorScheme = darkColorScheme(
    primary = Emerald400,
    onPrimary = Slate950,
    primaryContainer = Color(0xFF0A4D3C),
    onPrimaryContainer = Emerald100,
    secondary = Emerald300,
    onSecondary = Emerald950,
    secondaryContainer = Color(0xFF0A4D3C),
    onSecondaryContainer = Emerald100,
    tertiary = Emerald300,
    onTertiary = Slate950,
    background = Slate950,
    onBackground = Slate100,
    surface = DarkCardSurface,
    onSurface = Slate100,
    surfaceVariant = DarkCardElevated,
    onSurfaceVariant = Slate400,
    outline = Slate700,
    outlineVariant = DarkCardBorder,
    error = Coral400,
    onError = Slate950,
    errorContainer = Coral950,
    onErrorContainer = Coral400
)

private val LightExtendedColors = RoomLedgerExtendedColors(
    positive = Emerald600,
    positiveContainer = Emerald50,
    negative = Coral600,
    negativeContainer = Coral50,
    warning = Amber600,
    warningContainer = Amber50,
    heroStart = Slate900,
    heroMid = Emerald950,
    heroEnd = Emerald800,
    heroGlow = Emerald400,
    cardBorder = Slate200,
    subtleShadow = Color(0x140F172A),
    isDark = false
)

private val DarkExtendedColors = RoomLedgerExtendedColors(
    positive = Emerald400,
    positiveContainer = Emerald950,
    negative = Coral400,
    negativeContainer = Coral950,
    warning = Amber400,
    warningContainer = Amber950,
    heroStart = Color(0xFF0E1A2F),
    heroMid = Emerald950,
    heroEnd = Emerald900,
    heroGlow = Emerald500,
    cardBorder = DarkCardBorder,
    subtleShadow = Color(0x33000000),
    isDark = true
)

val RoomLedgerShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(26.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun RoomLedgerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val extendedColors = if (darkTheme) DarkExtendedColors else LightExtendedColors

    CompositionLocalProvider(LocalExtendedColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = RoomLedgerTypography,
            shapes = RoomLedgerShapes,
            content = content
        )
    }
}

object RoomLedgerThemeTokens {
    val extended: RoomLedgerExtendedColors
        @Composable get() = LocalExtendedColors.current
}
