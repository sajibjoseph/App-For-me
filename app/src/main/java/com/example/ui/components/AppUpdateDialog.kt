package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.core.DEFAULT_WEB_APP_URL
import com.example.core.WebAppLinkStore
import com.example.data.model.AppUpdateConfig
import com.example.ui.theme.Emerald400
import com.example.ui.theme.Emerald600
import com.example.ui.theme.Emerald950
import com.example.ui.theme.RoomLedgerThemeTokens

@Composable
fun AppUpdateDialog(
    config: AppUpdateConfig,
    currentVersionCode: Int,
    currentVersionName: String,
    onUpdateNow: (String) -> Unit,
    onDismissLater: () -> Unit
) {
    val isMandatory = currentVersionCode < config.minRequiredVersionCode
    val extended = RoomLedgerThemeTokens.extended
    val isDark = extended.isDark

    val cardBg = if (isDark) Color(0xFF111621) else MaterialTheme.colorScheme.surface
    val borderCol = if (isDark) Color(0xFF232C3D) else extended.cardBorder
    val nestedBg = if (isDark) Color(0xFF0C1018) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    val badgeBg = if (isMandatory) {
        extended.negativeContainer
    } else if (isDark) {
        Emerald950
    } else {
        extended.positiveContainer
    }
    val badgeFg = if (isMandatory) {
        extended.negative
    } else if (isDark) {
        Emerald400
    } else {
        Emerald600
    }

    Dialog(
        onDismissRequest = { if (!isMandatory) onDismissLater() },
        properties = DialogProperties(
            dismissOnBackPress = !isMandatory,
            dismissOnClickOutside = !isMandatory,
            usePlatformDefaultWidth = true
        )
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("app_update_dialog"),
            shape = RoundedCornerShape(24.dp),
            color = cardBg,
            border = BorderStroke(1.dp, borderCol),
            tonalElevation = 0.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Badge + Icon
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = badgeBg
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = badgeFg,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (isMandatory) "REQUIRED UPDATE" else "UPDATE AVAILABLE",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp
                            ),
                            color = badgeFg
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .size(60.dp)
                        .clip(CircleShape)
                        .background(badgeBg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SystemUpdate,
                        contentDescription = "App update available",
                        tint = badgeFg,
                        modifier = Modifier.size(30.dp)
                    )
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "New Version Ready",
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = if (isMandatory) {
                            "Please update RoomLedger to continue using your shared household ledger."
                        } else {
                            "A newer version of RoomLedger is available with the latest fixes and features."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }

                // Version comparison strip
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = nestedBg,
                    border = BorderStroke(1.dp, borderCol)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = "v$currentVersionName",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = null,
                            tint = badgeFg,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = "v${config.latestVersionName}",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = badgeFg
                        )
                    }
                }

                // What's New notes
                if (config.releaseNotes.isNotBlank()) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = nestedBg,
                        border = BorderStroke(1.dp, borderCol)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "WHAT'S NEW",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.8.sp
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = config.releaseNotes,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                // Primary Update Now CTA
                Button(
                    onClick = { onUpdateNow(config.updateUrl) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("app_update_now_button"),
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isDark) Color(0xFFF3F4F6) else MaterialTheme.colorScheme.primary,
                        contentColor = if (isDark) Color(0xFF0B0E14) else MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Update Now",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                }

                if (!isMandatory) {
                    TextButton(
                        onClick = onDismissLater,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("app_update_later_button")
                    ) {
                        Text(
                            text = "Maybe Later",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun PublishAppUpdateDialog(
    currentVersionCode: Int,
    currentVersionName: String,
    existingConfig: AppUpdateConfig?,
    onPublish: (
        latestVersionCode: Int,
        latestVersionName: String,
        minRequiredVersionCode: Int,
        releaseNotes: String,
        updateUrl: String
    ) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    val defaultNextCode = (existingConfig?.latestVersionCode ?: (currentVersionCode + 1))
        .coerceAtLeast(currentVersionCode + 1)
    var versionCodeText by remember { mutableStateOf(defaultNextCode.toString()) }
    var versionName by remember {
        mutableStateOf(
            existingConfig?.latestVersionName?.takeIf { it.isNotBlank() } ?: "$defaultNextCode.0"
        )
    }
    var updateUrl by remember {
        mutableStateOf(
            existingConfig?.updateUrl?.takeIf { it.isNotBlank() } ?: DEFAULT_WEB_APP_URL
        )
    }
    var releaseNotes by remember {
        mutableStateOf(
            existingConfig?.releaseNotes?.takeIf { it.isNotBlank() }
                ?: "• Instant Firebase expense notifications\n• Compact Invite Roommates card with QR code"
        )
    }
    var forceUpdate by remember {
        mutableStateOf((existingConfig?.minRequiredVersionCode ?: 0) > currentVersionCode)
    }
    var validationError by remember { mutableStateOf<String?>(null) }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("publish_app_update_dialog"),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, RoomLedgerThemeTokens.extended.cardBorder)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Push Update Popup",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                )
                Text(
                    text = "Current app is v$currentVersionName (Build $currentVersionCode). Publishing a higher build number pops an update dialog on every roommate's phone via Firebase.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = versionName,
                        onValueChange = { versionName = it; validationError = null },
                        label = { Text("Version Name") },
                        placeholder = { Text("4.0") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("publish_update_version_name_input")
                    )
                    OutlinedTextField(
                        value = versionCodeText,
                        onValueChange = { versionCodeText = it.filter { ch -> ch.isDigit() }; validationError = null },
                        label = { Text("Build #") },
                        placeholder = { Text("${currentVersionCode + 1}") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("publish_update_version_code_input")
                    )
                }

                OutlinedTextField(
                    value = updateUrl,
                    onValueChange = { updateUrl = it; validationError = null },
                    label = { Text("Update / Download Link (https://)") },
                    placeholder = { Text("https://room-ledger-marfa.web.app") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("publish_update_url_input")
                )

                OutlinedTextField(
                    value = releaseNotes,
                    onValueChange = { releaseNotes = it.take(600) },
                    label = { Text("What's New") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("publish_update_notes_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Require Update",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "Hide \"Maybe Later\" until updated",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = forceUpdate,
                        onCheckedChange = { forceUpdate = it },
                        modifier = Modifier.testTag("publish_update_force_switch")
                    )
                }

                if (validationError != null) {
                    Text(
                        text = validationError!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = RoomLedgerThemeTokens.extended.negative
                    )
                }

                Button(
                    onClick = {
                        val parsedCode = versionCodeText.toIntOrNull()
                        val cleanName = versionName.trim().take(30)
                        val cleanUrl = WebAppLinkStore.sanitizeExternalHttpsUrl(updateUrl)
                        when {
                            parsedCode == null || parsedCode !in 1..9999 -> {
                                validationError = "Enter a valid build number (1–9999)."
                            }
                            cleanName.isEmpty() -> {
                                validationError = "Enter a version name (e.g., 4.0)."
                            }
                            cleanUrl == null -> {
                                validationError = "Enter a valid https:// download or store link."
                            }
                            else -> {
                                onPublish(
                                    parsedCode,
                                    cleanName,
                                    if (forceUpdate) parsedCode else 0,
                                    releaseNotes.trim().take(600),
                                    cleanUrl
                                )
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("publish_update_submit_button"),
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text("Publish Update Popup")
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (existingConfig != null) {
                        OutlinedButton(
                            onClick = onClear,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("publish_update_clear_button"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Clear Notice")
                        }
                    }
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Cancel")
                    }
                }
            }
        }
    }
}
