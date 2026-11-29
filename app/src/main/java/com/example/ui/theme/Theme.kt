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
    val nestedCard: Color,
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
        heroStart = Obsidian900,
        heroMid = Charcoal800,
        heroEnd = Charcoal700,
        heroGlow = Slate400,
        cardBorder = Slate200,
        nestedCard = Slate50,
        subtleShadow = Color(0x12090B0E),
        isDark = false
    )
}

private val LightColorScheme = lightColorScheme(
    primary = Obsidian900,
    onPrimary = SurfaceWhite,
    primaryContainer = Slate200,
    onPrimaryContainer = Obsidian900,
    secondary = Charcoal700,
    onSecondary = SurfaceWhite,
    secondaryContainer = Slate200,
    onSecondaryContainer = Obsidian900,
    tertiary = Slate600,
    onTertiary = SurfaceWhite,
    background = Slate50,
    onBackground = Obsidian900,
    surface = SurfaceWhite,
    onSurface = Obsidian900,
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
    primary = SurfaceWhite,
    onPrimary = Obsidian950,
    primaryContainer = DarkSelectedContainer,
    onPrimaryContainer = SurfaceWhite,
    secondary = Slate300,
    onSecondary = Obsidian950,
    secondaryContainer = DarkSelectedContainer,
    onSecondaryContainer = SurfaceWhite,
    tertiary = Slate400,
    onTertiary = Obsidian950,
    background = Obsidian950,
    onBackground = SurfaceWhite,
    surface = DarkCardSurface,
    onSurface = SurfaceWhite,
    surfaceVariant = DarkCardElevated,
    onSurfaceVariant = Slate400,
    outline = Charcoal600,
    outlineVariant = DarkCardBorder,
    error = Coral400,
    onError = Obsidian950,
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
    heroStart = Obsidian950,
    heroMid = Charcoal850,
    heroEnd = Charcoal700,
    heroGlow = Slate300,
    cardBorder = Slate200,
    nestedCard = Color(0xFFF8FAFC),
    subtleShadow = Color(0x14090B0E),
    isDark = false
)

private val DarkExtendedColors = RoomLedgerExtendedColors(
    positive = Emerald400,
    positiveContainer = Emerald950,
    negative = Coral400,
    negativeContainer = Coral950,
    warning = Amber400,
    warningContainer = Amber950,
    heroStart = Charcoal850,
    heroMid = Charcoal800,
    heroEnd = Charcoal700,
    heroGlow = Slate300,
    cardBorder = DarkCardBorder,
    nestedCard = DarkCardNested,
    subtleShadow = Color(0x3D000000),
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
    darkTheme: Boolean = false,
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
