package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LockReset
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PersonRemove
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.data.model.RoommateEntry
import com.example.domain.MonthlyLedgerCalculator
import com.example.service.NotificationHelper
import com.example.ui.components.InviteRoommatesCard
import com.example.ui.components.LedgerCard
import com.example.ui.components.MemberAvatar
import com.example.ui.components.PublishAppUpdateDialog
import com.example.ui.components.ledgerChoiceChipBorder
import com.example.ui.components.ledgerChoiceChipColors
import com.example.ui.theme.MonoAmountHero
import com.example.ui.theme.MonoAmountMedium
import com.example.ui.theme.RoomLedgerThemeTokens
import com.example.viewmodel.HouseholdUiState
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

private val ROOM_CURRENCY_CHOICES = listOf("$", "€", "£", "৳", "₹", "C$")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RoomScreen(
    state: HouseholdUiState.Ready,
    webInviteUrl: String,
    onUpdateHouseholdSettings: (name: String, currencySymbol: String) -> Unit,
    onAddRoommate: (name: String, openingBalanceCents: Long) -> Unit,
    onUpdateRoommate: (memberId: String, name: String, openingBalanceCents: Long) -> Unit,
    onKickRoommate: (memberId: String) -> Unit,
    onToggleNotifications: (Boolean) -> Unit,
    onShareInviteCode: (String) -> Unit,
    onCopiedCode: () -> Unit,
    onCopiedWebLink: () -> Unit,
    onOpenWebApp: (String) -> Unit,
    onSendPasswordReset: () -> Unit,
    onExitSession: () -> Unit,
    onLeaveHousePermanently: () -> Unit,
    onShowMessage: (String) -> Unit = {},
    onCheckForUpdates: () -> Unit = {},
    onPublishAppUpdate: (
        latestVersionCode: Int,
        latestVersionName: String,
        minRequiredVersionCode: Int,
        releaseNotes: String,
        updateUrl: String
    ) -> Unit = { _, _, _, _, _ -> },
    onClearAppUpdate: () -> Unit = {}
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val members = remember(state.household) { state.household.memberList() }
    val sym = state.household.currencySymbol

    var showAddDialog by remember { mutableStateOf(false) }
    var editingMember by remember { mutableStateOf<RoommateEntry?>(null) }
    var kickingMember by remember { mutableStateOf<RoommateEntry?>(null) }
    var showEditHouseholdDialog by remember { mutableStateOf(false) }
    var showPermanentLeaveDialog by remember { mutableStateOf(false) }
    var showPublishUpdateDialog by remember { mutableStateOf(false) }

    var hasNotifPermission by remember {
        mutableStateOf(NotificationHelper.hasNotificationPermission(context))
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotifPermission = NotificationHelper.hasNotificationPermission(context)
        onToggleNotifications(granted)
        if (granted) {
            NotificationHelper.ensureChannels(context)
            onShowMessage("Android expense notifications enabled!")
        } else {
            onShowMessage("Enable notifications in Android Settings to receive alerts.")
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("room_screen_list"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Text(
                text = "Room & Settings",
                style = MaterialTheme.typography.headlineSmall
            )
        }

        // Household Name & Currency Card
        item {
            LedgerCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Home,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.household.name,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Currency: ${state.household.currencySymbol} · ${members.size} roommates",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (state.isHomeowner) {
                        IconButton(
                            onClick = { showEditHouseholdDialog = true },
                            modifier = Modifier.testTag("room_edit_household_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = "Edit household name and currency",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }

        // Compact Invite Roommates Card (Code copy + Share Invite / QR Code / Copy Link)
        item {
            InviteRoommatesCard(
                householdName = state.household.name,
                inviteCode = state.household.inviteCode,
                webInviteUrl = webInviteUrl,
                onCopiedCode = onCopiedCode,
                onCopiedAppLink = onCopiedWebLink,
                onShareInvite = { onShareInviteCode(state.household.inviteCode) }
            )
        }

        // Roommate Roster Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Roommates (${members.size})",
                    style = MaterialTheme.typography.titleMedium
                )
                if (state.isHomeowner) {
                    FilledTonalButton(
                        onClick = { showAddDialog = true },
                        modifier = Modifier.testTag("add_roommate_button")
                    ) {
                        Icon(Icons.Rounded.PersonAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Add Roommate")
                    }
                }
            }
        }

        items(members, key = { it.memberId }) { member ->
            val isOwnerRow = member.memberId == state.household.createdByUid
            val isCurrentRow = member.memberId == state.currentMemberId
            LedgerCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    MemberAvatar(name = member.name, colorHex = member.avatarColorHex, size = 40.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = member.name,
                                style = MaterialTheme.typography.titleSmall
                            )
                            if (isOwnerRow) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = RoundedCornerShape(999.dp)
                                ) {
                                    Text(
                                        text = if (isCurrentRow) "Homeowner (You)" else "Homeowner",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                }
                            } else if (isCurrentRow) {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = RoundedCornerShape(999.dp)
                                ) {
                                    Text(
                                        text = "You",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                        Text(
                            text = "Starting Carryover: ${MonthlyLedgerCalculator.formatMoney(member.openingBalanceCents, sym)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (state.isHomeowner) {
                        IconButton(
                            onClick = { editingMember = member },
                            modifier = Modifier.testTag("edit_roommate_${member.memberId}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = "Edit roommate ${member.name}",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (state.isHouseOwner && !isOwnerRow) {
                        IconButton(
                            onClick = { kickingMember = member },
                            modifier = Modifier.testTag("kick_roommate_${member.memberId}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PersonRemove,
                                contentDescription = "Kick ${member.name} permanently",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }

        // Expense & Payment Notifications Card
        item {
            val extended = RoomLedgerThemeTokens.extended
            val isNotifActive = state.userProfile.notificationsEnabled && hasNotifPermission
            val needsPermission = state.userProfile.notificationsEnabled && !hasNotifPermission

            LedgerCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Notifications,
                            contentDescription = null,
                            tint = if (isNotifActive) extended.positive else MaterialTheme.colorScheme.primary
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Expense & Payment Alerts",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = if (needsPermission) {
                                    "Android notification permission is blocked or not granted yet."
                                } else {
                                    "Pops instant Android heads-up alerts when a roommate adds an expense, plus month-end settlement reminders."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (needsPermission) extended.negative else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = state.userProfile.notificationsEnabled,
                            onCheckedChange = { wantEnabled ->
                                hasNotifPermission = NotificationHelper.hasNotificationPermission(context)
                                if (wantEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    !NotificationHelper.hasRuntimeNotificationPermission(context)
                                ) {
                                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    onToggleNotifications(wantEnabled)
                                }
                            },
                            modifier = Modifier.testTag("notifications_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (needsPermission) {
                            FilledTonalButton(
                                onClick = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                        !NotificationHelper.hasRuntimeNotificationPermission(context)
                                    ) {
                                        notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        NotificationHelper.openAppNotificationSettings(context)
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("allow_notifications_button"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Allow Alerts")
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                hasNotifPermission = NotificationHelper.hasNotificationPermission(context)
                                if (!hasNotifPermission) {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                        !NotificationHelper.hasRuntimeNotificationPermission(context)
                                    ) {
                                        notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        NotificationHelper.openAppNotificationSettings(context)
                                        onShowMessage("Turn on notifications for RoomLedger in Android Settings.")
                                    }
                                } else {
                                    val posted = NotificationHelper.showPaymentNotification(
                                        context = context,
                                        notificationId = (System.currentTimeMillis() % Int.MAX_VALUE).toInt(),
                                        title = "${state.userProfile.displayName} added Grocery Shopping",
                                        body = "Total: ${state.household.currencySymbol}22.00",
                                        isPaymentReminder = false
                                    )
                                    onShowMessage(
                                        if (posted) "Test notification sent!"
                                        else "Notifications are blocked by Android Settings."
                                    )
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("test_notification_button"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Test Notification")
                        }
                    }
                }
            }
        }

        // App Version & Updates Card
        item {
            val extended = RoomLedgerThemeTokens.extended
            val remoteUpdate = state.appUpdateConfig
            val hasUpdate = remoteUpdate != null && remoteUpdate.latestVersionCode > BuildConfig.VERSION_CODE

            LedgerCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SystemUpdate,
                                contentDescription = null,
                                tint = if (hasUpdate) extended.positive else MaterialTheme.colorScheme.primary
                            )
                            Column {
                                Text(
                                    text = "App Updates",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = "Installed v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Surface(
                            color = if (hasUpdate) extended.positiveContainer else MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Text(
                                text = if (hasUpdate) "v${remoteUpdate!!.latestVersionName} Ready" else "Up to date",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (hasUpdate) extended.positive else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onCheckForUpdates,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("check_app_updates_button"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(if (hasUpdate) "Open Update Popup" else "Check Updates")
                        }
                        if (state.isHouseOwner) {
                            FilledTonalButton(
                                onClick = { showPublishUpdateDialog = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("push_app_update_button"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Push Update")
                            }
                        }
                    }
                }
            }
        }

        // Account & Security Card
        item {
            LedgerCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VerifiedUser,
                                contentDescription = null,
                                tint = RoomLedgerThemeTokens.extended.positive,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "Account & Security",
                                style = MaterialTheme.typography.titleSmall
                            )
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Text(
                                text = state.authProviderLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = if (state.isHouseOwner) {
                                "Homeowner · ${state.userProfile.displayName}"
                            } else {
                                "Roommate · ${state.userProfile.displayName}"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = state.userProfile.email.ifBlank { "Verified Firebase Auth account" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (state.isEmailPasswordAccount && state.userProfile.email.isNotBlank()) {
                        FilledTonalButton(
                            onClick = onSendPasswordReset,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("room_password_reset_button")
                        ) {
                            Icon(Icons.Rounded.LockReset, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Send Password Reset Email")
                        }
                    }

                    OutlinedButton(
                        onClick = onExitSession,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("sign_out_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Sign Out")
                    }
                    OutlinedButton(
                        onClick = { showPermanentLeaveDialog = true },
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.65f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag(
                                if (state.isHouseOwner) "delete_house_permanently_button"
                                else "leave_house_permanently_button"
                            )
                    ) {
                        Icon(Icons.Rounded.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            if (state.isHouseOwner) "Delete House Permanently"
                            else "Leave House Permanently"
                        )
                    }
                }
            }
        }
    }

    if (showPublishUpdateDialog) {
        PublishAppUpdateDialog(
            currentVersionCode = BuildConfig.VERSION_CODE,
            currentVersionName = BuildConfig.VERSION_NAME,
            existingConfig = state.appUpdateConfig,
            onPublish = { code, name, minCode, notes, url ->
                onPublishAppUpdate(code, name, minCode, notes, url)
                showPublishUpdateDialog = false
            },
            onClear = {
                onClearAppUpdate()
                showPublishUpdateDialog = false
            },
            onDismiss = { showPublishUpdateDialog = false }
        )
    }

    if (showAddDialog) {
        RoommateEditorDialog(
            title = "Add Roommate",
            initialName = "",
            initialOpeningCents = 0L,
            currencySymbol = sym,
            onDismiss = { showAddDialog = false },
            onSave = { name, openingCents ->
                onAddRoommate(name, openingCents)
                showAddDialog = false
            }
        )
    }

    editingMember?.let { member ->
        RoommateEditorDialog(
            title = "Edit Roommate",
            initialName = member.name,
            initialOpeningCents = member.openingBalanceCents,
            currencySymbol = sym,
            onDismiss = { editingMember = null },
            onSave = { name, openingCents ->
                onUpdateRoommate(member.memberId, name, openingCents)
                editingMember = null
            }
        )
    }

    if (showEditHouseholdDialog) {
        HouseholdSettingsDialog(
            initialName = state.household.name,
            initialCurrency = state.household.currencySymbol,
            onDismiss = { showEditHouseholdDialog = false },
            onSave = { name, currency ->
                onUpdateHouseholdSettings(name, currency)
                showEditHouseholdDialog = false
            }
        )
    }

    kickingMember?.let { member ->
        AlertDialog(
            onDismissRequest = { kickingMember = null },
            title = { Text("Kick ${member.name}?") },
            text = {
                Text(
                    "This will permanently remove ${member.name} from ${state.household.name} and end their active session. Past shared expenses will remain in history."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onKickRoommate(member.memberId)
                        kickingMember = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("confirm_kick_roommate_button")
                ) {
                    Text("Kick Permanently")
                }
            },
            dismissButton = {
                TextButton(onClick = { kickingMember = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showPermanentLeaveDialog) {
        val isDeletingHouse = state.isHouseOwner
        AlertDialog(
            onDismissRequest = { showPermanentLeaveDialog = false },
            title = {
                Text(
                    if (isDeletingHouse) "Delete ${state.household.name} permanently?"
                    else "Leave ${state.household.name} permanently?"
                )
            },
            text = {
                Text(
                    if (isDeletingHouse) {
                        "This permanently deletes ${state.household.name} and deactivates Homeowner Code ${state.household.inviteCode} for all roommates. You can create a new home afterward."
                    } else {
                        "This permanently removes your roommate profile from ${state.household.name}. You will need the Homeowner Code to rejoin later."
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showPermanentLeaveDialog = false
                        onLeaveHousePermanently()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("confirm_permanent_leave_button")
                ) {
                    Text(if (isDeletingHouse) "Delete Permanently" else "Leave Permanently")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPermanentLeaveDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HouseholdSettingsDialog(
    initialName: String,
    initialCurrency: String,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    var currency by remember { mutableStateOf(initialCurrency) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Household Settings") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(60) },
                    label = { Text("Household / Room Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Currency Symbol", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ROOM_CURRENCY_CHOICES.forEach { option ->
                        val isSelected = currency == option
                        FilterChip(
                            selected = isSelected,
                            onClick = { currency = option },
                            label = { Text(option, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal) },
                            colors = ledgerChoiceChipColors(),
                            border = ledgerChoiceChipBorder(isSelected)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name.trim(), currency) },
                enabled = name.trim().isNotEmpty()
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun RoommateEditorDialog(
    title: String,
    initialName: String,
    initialOpeningCents: Long,
    currencySymbol: String,
    onDismiss: () -> Unit,
    onSave: (String, Long) -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    var owesPositive by remember { mutableStateOf(initialOpeningCents >= 0L) }
    var openingText by remember {
        val absVal = abs(initialOpeningCents)
        mutableStateOf(
            if (absVal == 0L) ""
            else String.format(Locale.US, "%.2f", absVal / 100.0)
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(60) },
                    label = { Text("Roommate Name") },
                    placeholder = { Text("e.g., Alif or Moudud") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Last Month Pending Balance",
                    style = MaterialTheme.typography.labelLarge
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = owesPositive,
                        onClick = { owesPositive = true },
                        label = { Text("Owes (+)", fontWeight = if (owesPositive) FontWeight.SemiBold else FontWeight.Normal) },
                        colors = ledgerChoiceChipColors(selectedAccent = RoomLedgerThemeTokens.extended.negative),
                        border = ledgerChoiceChipBorder(owesPositive, selectedAccent = RoomLedgerThemeTokens.extended.negative)
                    )
                    FilterChip(
                        selected = !owesPositive,
                        onClick = { owesPositive = false },
                        label = { Text("Owed (-)", fontWeight = if (!owesPositive) FontWeight.SemiBold else FontWeight.Normal) },
                        colors = ledgerChoiceChipColors(selectedAccent = RoomLedgerThemeTokens.extended.positive),
                        border = ledgerChoiceChipBorder(!owesPositive, selectedAccent = RoomLedgerThemeTokens.extended.positive)
                    )
                }
                OutlinedTextField(
                    value = openingText,
                    onValueChange = { openingText = it },
                    label = { Text("Amount ($currencySymbol)") },
                    placeholder = { Text("0.00") },
                    supportingText = {
                        Text("Optional carryover from before using the app.")
                    },
                    textStyle = MonoAmountMedium,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val absCents = ((openingText.trim().toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0) * 100.0).roundToLong()
                    val signedCents = if (owesPositive) absCents else -absCents
                    onSave(name.trim(), signedCents)
                },
                enabled = name.trim().isNotEmpty()
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
