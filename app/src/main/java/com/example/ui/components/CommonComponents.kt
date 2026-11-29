package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.model.ExpenseCategory
import com.example.ui.theme.Charcoal600
import com.example.ui.theme.Charcoal700
import com.example.ui.theme.Charcoal800
import com.example.ui.theme.Obsidian900
import com.example.ui.theme.RoomLedgerThemeTokens
import com.example.ui.theme.Slate100
import com.example.ui.theme.Slate200
import com.example.ui.theme.Slate300
import com.example.ui.theme.Slate400
import com.example.ui.theme.Slate500
import com.example.ui.theme.Slate600

fun categoryIcon(category: ExpenseCategory): ImageVector = when (category) {
    ExpenseCategory.HOUSE_RENT -> Icons.Rounded.Home
    ExpenseCategory.ELECTRICITY -> Icons.Rounded.Bolt
    ExpenseCategory.INTERNET -> Icons.Rounded.Wifi
    ExpenseCategory.FOOD_GROCERIES -> Icons.Rounded.ShoppingCart
    ExpenseCategory.OTHER -> Icons.Rounded.ReceiptLong
}

@Composable
fun categoryAccentColor(category: ExpenseCategory): Color {
    val isDark = RoomLedgerThemeTokens.extended.isDark
    return if (isDark) {
        when (category) {
            ExpenseCategory.HOUSE_RENT -> Slate100
            ExpenseCategory.ELECTRICITY -> Slate200
            ExpenseCategory.INTERNET -> Slate300
            ExpenseCategory.FOOD_GROCERIES -> Slate200
            ExpenseCategory.OTHER -> Slate400
        }
    } else {
        when (category) {
            ExpenseCategory.HOUSE_RENT -> Obsidian900
            ExpenseCategory.ELECTRICITY -> Charcoal700
            ExpenseCategory.INTERNET -> Charcoal600
            ExpenseCategory.FOOD_GROCERIES -> Charcoal800
            ExpenseCategory.OTHER -> Slate500
        }
    }
}

@Composable
fun ledgerChoiceChipColors(
    selectedAccent: Color = MaterialTheme.colorScheme.primary,
    selectedContentColor: Color = if (selectedAccent == MaterialTheme.colorScheme.primary) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        Color.White
    }
): SelectableChipColors = FilterChipDefaults.filterChipColors(
    containerColor = MaterialTheme.colorScheme.surface,
    labelColor = MaterialTheme.colorScheme.onSurface,
    iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
    selectedContainerColor = selectedAccent,
    selectedLabelColor = selectedContentColor,
    selectedLeadingIconColor = selectedContentColor,
    selectedTrailingIconColor = selectedContentColor
)

@Composable
fun ledgerChoiceChipBorder(
    selected: Boolean,
    selectedAccent: Color = MaterialTheme.colorScheme.primary
): BorderStroke = FilterChipDefaults.filterChipBorder(
    enabled = true,
    selected = selected,
    borderColor = MaterialTheme.colorScheme.outlineVariant,
    selectedBorderColor = selectedAccent,
    borderWidth = 1.dp,
    selectedBorderWidth = 1.5.dp
)

fun parseHexColor(hex: String, fallback: Color = Charcoal700): Color {
    return try {
        val clean = hex.removePrefix("#")
        val colorInt = clean.toLong(16)
        when (clean.length) {
            6 -> Color(0xFF000000L or colorInt)
            8 -> Color(colorInt)
            else -> fallback
        }
    } catch (_: Exception) {
        fallback
    }
}

private val MONOCHROME_AVATAR_TONES = listOf(
    Obsidian900,
    Charcoal800,
    Charcoal700,
    Charcoal600,
    Slate600,
    Slate500
)

@Composable
fun MemberAvatar(
    name: String,
    colorHex: String,
    size: Dp = 36.dp,
    modifier: Modifier = Modifier
) {
    val isDark = RoomLedgerThemeTokens.extended.isDark
    val seed = remember(name, colorHex) {
        val clean = name.trim().lowercase().ifEmpty { colorHex }
        (clean.hashCode() and 0x7FFFFFFF) % MONOCHROME_AVATAR_TONES.size
    }
    val baseColor = MONOCHROME_AVATAR_TONES[seed]
    val topColor = remember(baseColor, isDark) {
        lerp(baseColor, Color.White, if (isDark) 0.22f else 0.16f)
    }
    val initial = name.trim().firstOrNull()?.uppercase() ?: "R"
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    colors = listOf(topColor, baseColor)
                )
            )
            .border(
                width = 1.dp,
                color = if (isDark) Color.White.copy(alpha = 0.22f) else Color.Black.copy(alpha = 0.08f),
                shape = CircleShape
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initial,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = Color.White
        )
    }
}

@Composable
fun LedgerCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val extended = RoomLedgerThemeTokens.extended
    val shape = MaterialTheme.shapes.medium
    Card(
        modifier = modifier.shadow(
            elevation = if (extended.isDark) 2.dp else 8.dp,
            shape = shape,
            ambientColor = extended.subtleShadow,
            spotColor = extended.subtleShadow
        ),
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.dp,
            color = extended.cardBorder.copy(alpha = if (extended.isDark) 0.9f else 0.75f)
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        content()
    }
}

@Composable
fun CategoryBadgeIcon(
    category: ExpenseCategory,
    size: Dp = 40.dp,
    modifier: Modifier = Modifier
) {
    val accent = categoryAccentColor(category)
    val badgeShape = RoundedCornerShape(size * 0.32f)
    Box(
        modifier = modifier
            .size(size)
            .clip(badgeShape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        accent.copy(alpha = 0.18f),
                        accent.copy(alpha = 0.08f)
                    )
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = categoryIcon(category),
            contentDescription = category.label,
            tint = accent,
            modifier = Modifier.size(size * 0.52f)
        )
    }
}

fun decodeBase64Bitmap(base64: String): Bitmap? {
    return try {
        val bytes = Base64.decode(base64, Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    } catch (_: Exception) {
        null
    }
}
