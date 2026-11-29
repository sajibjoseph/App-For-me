package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.model.ExpenseCategory
import com.example.ui.theme.Amber500
import com.example.ui.theme.Amber600
import com.example.ui.theme.Charcoal600
import com.example.ui.theme.Charcoal700
import com.example.ui.theme.Charcoal800
import com.example.ui.theme.Emerald500
import com.example.ui.theme.Emerald600
import com.example.ui.theme.Obsidian900
import com.example.ui.theme.RoomLedgerThemeTokens
import com.example.ui.theme.Sky400
import com.example.ui.theme.Sky600
import com.example.ui.theme.Slate400
import com.example.ui.theme.Slate500
import com.example.ui.theme.Slate600
import com.example.ui.theme.Violet400
import com.example.ui.theme.Violet600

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
            ExpenseCategory.HOUSE_RENT -> Violet400
            ExpenseCategory.ELECTRICITY -> Amber500
            ExpenseCategory.INTERNET -> Sky400
            ExpenseCategory.FOOD_GROCERIES -> Emerald500
            ExpenseCategory.OTHER -> Slate400
        }
    } else {
        when (category) {
            ExpenseCategory.HOUSE_RENT -> Violet600
            ExpenseCategory.ELECTRICITY -> Amber600
            ExpenseCategory.INTERNET -> Sky600
            ExpenseCategory.FOOD_GROCERIES -> Emerald600
            ExpenseCategory.OTHER -> Slate600
        }
    }
}

@Composable
fun CategoryOutlinePill(
    category: ExpenseCategory,
    modifier: Modifier = Modifier
) {
    val accent = categoryAccentColor(category)
    val isDark = RoomLedgerThemeTokens.extended.isDark
    Surface(
        modifier = modifier,
        color = accent.copy(alpha = if (isDark) 0.08f else 0.09f),
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(
            width = 1.dp,
            color = accent.copy(alpha = if (isDark) 0.45f else 0.42f)
        )
    ) {
        Text(
            text = category.shortLabel,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = accent,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun ReceiptOutlinePill(
    modifier: Modifier = Modifier
) {
    val isDark = RoomLedgerThemeTokens.extended.isDark
    Surface(
        modifier = modifier,
        color = if (isDark) Color.White.copy(alpha = 0.04f) else MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Text(
            text = "Receipt",
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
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
    labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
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
            color = extended.cardBorder.copy(alpha = if (extended.isDark) 0.95f else 0.78f)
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

@Composable
fun EnlargedReceiptDialog(
    title: String,
    onBackToNormal: () -> Unit,
    imageContent: @Composable (Modifier) -> Unit
) {
    var scale by androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(1f) }
    var offset by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf(androidx.compose.ui.geometry.Offset.Zero)
    }

    androidx.compose.ui.window.Dialog(
        onDismissRequest = onBackToNormal,
        properties = androidx.compose.ui.window.DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xF505070B))
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val nextScale = (scale * zoom).coerceIn(1f, 4f)
                        scale = nextScale
                        offset = if (nextScale <= 1.01f) {
                            androidx.compose.ui.geometry.Offset.Zero
                        } else {
                            androidx.compose.ui.geometry.Offset(
                                x = (offset.x + pan.x).coerceIn(-600f, 600f),
                                y = (offset.y + pan.y).coerceIn(-900f, 900f)
                            )
                        }
                    }
                }
        ) {
            // Zoomable full-screen receipt image
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 72.dp, bottom = 86.dp, start = 12.dp, end = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                imageContent(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offset.x,
                            translationY = offset.y
                        )
                )
            }

            // Top bar with Title + prominent "Back to Normal" pill button
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title.ifBlank { "Receipt" },
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 12.dp)
                )
                Surface(
                    onClick = onBackToNormal,
                    shape = RoundedCornerShape(999.dp),
                    color = Color.White,
                    modifier = Modifier.testTag("receipt_back_to_normal_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloseFullscreen,
                            contentDescription = "Back to normal size",
                            tint = Color(0xFF0A0D13),
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Back to Normal",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color(0xFF0A0D13)
                        )
                    }
                }
            }

            // Bottom Zoom Controls Bar
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color(0xCC111621),
                border = BorderStroke(1.dp, Color(0xFF2B3548)),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 18.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        onClick = {
                            val next = (scale - 0.5f).coerceAtLeast(1f)
                            scale = next
                            if (next <= 1.01f) offset = androidx.compose.ui.geometry.Offset.Zero
                        },
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.1f),
                        modifier = Modifier.testTag("receipt_zoom_out_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Remove,
                            contentDescription = "Zoom out",
                            tint = Color.White,
                            modifier = Modifier.padding(8.dp).size(18.dp)
                        )
                    }
                    Surface(
                        onClick = {
                            scale = 1f
                            offset = androidx.compose.ui.geometry.Offset.Zero
                        },
                        shape = RoundedCornerShape(999.dp),
                        color = Color.Transparent,
                        modifier = Modifier.testTag("receipt_zoom_reset_button")
                    ) {
                        Text(
                            text = "${(scale * 100).toInt()}%",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                    Surface(
                        onClick = {
                            scale = (scale + 0.5f).coerceAtMost(4f)
                        },
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.1f),
                        modifier = Modifier.testTag("receipt_zoom_in_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Zoom in",
                            tint = Color.White,
                            modifier = Modifier.padding(8.dp).size(18.dp)
                        )
                    }
                }
            }
        }
    }
}
