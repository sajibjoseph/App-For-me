package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Shortcut
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.MonoAmountMedium
import com.example.ui.theme.RoomLedgerThemeTokens
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.delay

@Composable
fun InviteRoommatesCard(
    householdName: String,
    inviteCode: String,
    webInviteUrl: String,
    onCopiedCode: () -> Unit,
    onCopiedAppLink: () -> Unit,
    onShareInvite: () -> Unit,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current
    val extended = RoomLedgerThemeTokens.extended

    var copiedCode by remember { mutableStateOf(false) }
    var copiedLink by remember { mutableStateOf(false) }
    var showQrDialog by remember { mutableStateOf(false) }

    LaunchedEffect(copiedCode) {
        if (copiedCode) {
            delay(2000)
            copiedCode = false
        }
    }

    LaunchedEffect(copiedLink) {
        if (copiedLink) {
            delay(2000)
            copiedLink = false
        }
    }

    val spacedCode = remember(inviteCode) {
        inviteCode.trim().uppercase().toCharArray().joinToString(" ")
    }

    LedgerCard(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Header: INVITE ROOMMATES + House Name + Verified Join pill
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "INVITE ROOMMATES",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 1.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = householdName,
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        color = extended.positiveContainer,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, extended.positive.copy(alpha = 0.28f))
                    ) {
                        Text(
                            text = "Verified Join",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = extended.positive,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }

                // Recessed Code Pill with inline Copy Code button (copies CODE only)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = extended.nestedCard,
                    border = BorderStroke(1.dp, extended.cardBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = spacedCode,
                            style = MonoAmountMedium.copy(
                                fontSize = 20.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 1.2.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 10.dp)
                        )
                        Surface(
                            onClick = {
                                clipboard.setText(AnnotatedString(inviteCode.trim()))
                                copiedCode = true
                                onCopiedCode()
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = if (copiedCode) {
                                extended.positiveContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant
                            },
                            border = BorderStroke(
                                1.dp,
                                if (copiedCode) extended.positive.copy(alpha = 0.45f) else extended.cardBorder
                            ),
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("copy_invite_code_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (copiedCode) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                    contentDescription = if (copiedCode) "Code copied" else "Copy homeowner code",
                                    tint = if (copiedCode) extended.positive else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }

                // Primary Solid Pill CTA: Share Invite (copies app link + opens Share Sheet)
                Button(
                    onClick = {
                        clipboard.setText(AnnotatedString(webInviteUrl))
                        copiedLink = true
                        onShareInvite()
                    },
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("share_invite_code_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Shortcut,
                        contentDescription = null,
                        modifier = Modifier.size(19.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Share Invite",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                }
            }

            // Hairline divider separating card body from QR Code | Copy Link footer
            HorizontalDivider(
                thickness = 1.dp,
                color = extended.cardBorder
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // QR Code (copies app link + shows minimal QR dialog)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable {
                            clipboard.setText(AnnotatedString(webInviteUrl))
                            copiedLink = true
                            onCopiedAppLink()
                            showQrDialog = true
                        }
                        .testTag("open_qr_code_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.QrCode2,
                            contentDescription = "Show QR code and copy link",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(19.dp)
                        )
                        Text(
                            text = "QR Code",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(22.dp)
                        .background(extended.cardBorder)
                )

                // Copy Link (copies app link with inline checkmark feedback)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable {
                            clipboard.setText(AnnotatedString(webInviteUrl))
                            copiedLink = true
                            onCopiedAppLink()
                        }
                        .testTag("copy_web_link_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (copiedLink) Icons.Rounded.Check else Icons.Rounded.Link,
                            contentDescription = "Copy app invite link",
                            tint = if (copiedLink) extended.positive else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(19.dp)
                        )
                        Text(
                            text = if (copiedLink) "Copied!" else "Copy Link",
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = if (copiedLink) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (copiedLink) extended.positive else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    if (showQrDialog) {
        QrCodePopupDialog(
            householdName = householdName,
            webInviteUrl = webInviteUrl,
            onDismiss = { showQrDialog = false }
        )
    }
}

@Composable
private fun QrCodePopupDialog(
    householdName: String,
    webInviteUrl: String,
    onDismiss: () -> Unit
) {
    val qrMatrix = remember(webInviteUrl) { generateQrBitMatrix(webInviteUrl) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Join $householdName",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color.White,
                    border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                    modifier = Modifier
                        .fillMaxWidth(0.84f)
                        .aspectRatio(1f)
                ) {
                    if (qrMatrix != null) {
                        Canvas(
                            modifier = Modifier
                                .padding(14.dp)
                                .clip(RoundedCornerShape(6.dp))
                        ) {
                            val cols = qrMatrix.width
                            val rows = qrMatrix.height
                            if (cols > 0 && rows > 0) {
                                val cellW = size.width / cols
                                val cellH = size.height / rows
                                for (y in 0 until rows) {
                                    for (x in 0 until cols) {
                                        if (qrMatrix[x, y]) {
                                            drawRect(
                                                color = Color(0xFF0A0D13),
                                                topLeft = Offset(x * cellW, y * cellH),
                                                size = Size(cellW + 0.5f, cellH + 0.5f)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                Text(
                    text = "Scan to join on iPhone, Android, or Web.\nApp link copied to clipboard.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("close_qr_dialog_button")
            ) {
                Text("Close")
            }
        }
    )
}

private fun generateQrBitMatrix(content: String): BitMatrix? {
    return try {
        val hints = mapOf(EncodeHintType.MARGIN to 1)
        QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0, hints)
    } catch (_: Exception) {
        null
    }
}
