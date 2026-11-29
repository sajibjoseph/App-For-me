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
    val heroEnd: Color,
    val cardBorder: Color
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
        heroEnd = Emerald900,
        cardBorder = Slate200
    )
}

private val LightColorScheme = lightColorScheme(
    primary = Emerald600,
    onPrimary = SurfaceWhite,
    primaryContainer = Emerald50,
    onPrimaryContainer = Emerald900,
    secondary = Slate700,
    onSecondary = SurfaceWhite,
    secondaryContainer = Slate100,
    onSecondaryContainer = Slate900,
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
    primary = Emerald500,
    onPrimary = Slate950,
    primaryContainer = Emerald900,
    onPrimaryContainer = Emerald100,
    secondary = Slate300,
    onSecondary = Slate950,
    secondaryContainer = DarkCardElevated,
    onSecondaryContainer = Slate100,
    tertiary = Emerald400,
    onTertiary = Slate950,
    background = Slate950,
    onBackground = Slate100,
    surface = DarkCardSurface,
    onSurface = Slate100,
    surfaceVariant = DarkCardElevated,
    onSurfaceVariant = Slate400,
    outline = Slate700,
    outlineVariant = Slate800,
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
    heroEnd = Emerald900,
    cardBorder = Slate200
)

private val DarkExtendedColors = RoomLedgerExtendedColors(
    positive = Emerald400,
    positiveContainer = Emerald900,
    negative = Coral400,
    negativeContainer = Coral950,
    warning = Amber400,
    warningContainer = Amber950,
    heroStart = DarkCardElevated,
    heroEnd = Emerald900,
    cardBorder = Slate800
)

val RoomLedgerShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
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
