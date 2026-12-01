package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EventRepeat
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.LockReset
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.mutableStateMapOf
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
import com.example.core.AppThemeMode
import com.example.data.model.ExpenseCategory
import com.example.data.model.Household
import com.example.data.model.RecurringBill
import com.example.domain.MonthlyLedgerCalculator
import com.example.service.NotificationHelper
import com.example.ui.components.CategoryBadgeIcon
import com.example.ui.components.LedgerCard
import com.example.ui.components.MemberAvatar
import com.example.ui.components.ledgerChoiceChipBorder
import com.example.ui.components.ledgerChoiceChipColors
import com.example.ui.theme.MonoAmountMedium
import com.example.ui.theme.RoomLedgerThemeTokens
import com.example.viewmodel.HouseholdUiState
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

import androidx.compose.material.icons.rounded.Remove
import androidx.compose.runtime.mutableIntStateOf

private val CURRENCY_OPTIONS = listOf("$", "€", "£", "৳", "₹", "C$")
private val AUTO_ADD_DAY_PRESETS = listOf(1, 5, 10, 15, 28)

internal fun formatOrdinalDay(day: Int): String {
    val d = day.coerceIn(1, 31)
    val suffix = when {
        d in 11..13 -> "th"
        d % 10 == 1 -> "st"
        d % 10 == 2 -> "nd"
        d % 10 == 3 -> "rd"
        else -> "th"
    }
    return "$d$suffix"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsSheetContent(
    state: HouseholdUiState.Ready,
    themeMode: AppThemeMode,
    onChangeThemeMode: (AppThemeMode) -> Unit,
    webInviteUrl: String,
    onCopyWebLink: () -> Unit,
    onOpenWebApp: (String) -> Unit,
    onUpdateHouseholdSettings: (name: String, currencySymbol: String) -> Unit,
    onUpdateRentElectricityRule: (rentIncludesElectricity: Boolean, fixedRentCents: Long, allowRoommatesRentSplit: Boolean?) -> Unit,
    onLogCombinedRentElectricity: () -> Unit,
    onAddFixedBill: () -> Unit,
    onEditBill: (RecurringBill) -> Unit,
    onUpdateFixedBillsAutoPostDay: (Int) -> Unit,
    onRestoreDefaultBills: () -> Unit,
    onEditLastMonthBalances: () -> Unit,
    onOpenBillsTab: () -> Unit,
    onOpenRoomTab: () -> Unit,
    onToggleNotifications: (Boolean) -> Unit,
    onSendPasswordReset: () -> Unit,
    onExitSession: () -> Unit,
    onLeaveHousePermanently: () -> Unit,
    onCheckForUpdate: () -> Unit = {}
) {
    val context = LocalContext.current
    var showPermanentLeaveDialog by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val sym = state.household.currencySymbol

    var roomName by remember(state.household.name) { mutableStateOf(state.household.name) }
    var currencySymbol by remember(state.household.currencySymbol) { mutableStateOf(state.household.currencySymbol) }
    val hasHouseholdChanges = roomName.trim() != state.household.name ||
        currencySymbol != state.household.currencySymbol

    val rentBill = remember(state.recurringBills) {
        state.recurringBills.firstOrNull {
            it.id == "fixed_house_rent" || it.categoryEnum() == ExpenseCategory.HOUSE_RENT
        }
    }
    val internetBill = remember(state.recurringBills) {
        state.recurringBills.firstOrNull {
            it.id == "fixed_internet" || it.categoryEnum() == ExpenseCategory.INTERNET
        }
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        onToggleNotifications(granted)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .testTag("settings_sheet_content"),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Settings,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
            )
            Column {
                Text(
                    text = "Settings & Options",
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    text = "Adjust theme, room details, fixed bills, and alerts",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // 0. Theme (Single Toggle Button: Light / Dark Mode)
        LedgerCard(modifier = Modifier.fillMaxWidth()) {
            val nextMode = if (themeMode == AppThemeMode.LIGHT) AppThemeMode.DARK else AppThemeMode.LIGHT
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Palette,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Theme",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = "Currently ${themeMode.label}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FilledTonalButton(
                    onClick = { onChangeThemeMode(nextMode) },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("settings_theme_toggle_button")
                ) {
                    Icon(
                        imageVector = if (nextMode == AppThemeMode.DARK) Icons.Rounded.DarkMode else Icons.Rounded.LightMode,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(nextMode.label)
                }
            }
        }

        // 1. Household Name & Currency (Homeowner Editable)
        LedgerCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Home,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Household Preferences",
                        style = MaterialTheme.typography.titleSmall
                    )
                }

                if (state.isHomeowner) {
                    OutlinedTextField(
                        value = roomName,
                        onValueChange = { roomName = it.take(60) },
                        label = { Text("Household / Room Name") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_household_name_input")
                    )

                    Text(
                        text = "Currency Symbol",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CURRENCY_OPTIONS.forEach { option ->
                            val isSelected = currencySymbol == option
                            FilterChip(
                                selected = isSelected,
                                onClick = { currencySymbol = option },
                                label = { Text(option, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal) },
                                colors = ledgerChoiceChipColors(),
                                border = ledgerChoiceChipBorder(isSelected)
                            )
                        }
                    }

                    Button(
                        onClick = { onUpdateHouseholdSettings(roomName.trim(), currencySymbol) },
                        enabled = hasHouseholdChanges && roomName.trim().isNotEmpty(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_save_household_button")
                    ) {
                        Text("Save Household Settings")
                    }
                } else {
                    Text(
                        text = "${state.household.name} · Currency: $sym",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Only the homeowner can rename the household or change currency.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // 2. Fixed Monthly Bills (Room Rent & Internet)
        LedgerCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.EventRepeat,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Fixed Monthly Bills",
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                    TextButton(
                        onClick = onOpenBillsTab,
                        modifier = Modifier.testTag("settings_manage_all_bills_button")
                    ) {
                        Text("All Bills")
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                if (state.recurringBills.isNotEmpty()) {
                    state.recurringBills.forEachIndexed { idx, bill ->
                        if (idx > 0) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                        }
                        FixedBillQuickRow(
                            bill = bill,
                            payerName = state.household.memberName(bill.paidByMemberId),
                            currencySymbol = sym,
                            onEdit = { onEditBill(bill) }
                        )
                    }
                } else {
                    Text(
                        text = "No fixed monthly bills yet. Add House Rent, Internet, Water, or any recurring monthly bill.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = onAddFixedBill,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("settings_add_fixed_bill_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Add Fixed Bill")
                    }
                }

                if (rentBill == null || internetBill == null) {
                    OutlinedButton(
                        onClick = onRestoreDefaultBills,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_add_default_bills_button")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Restore Default Rent ($935) & Internet ($40.21)")
                    }
                }

                // Owner Auto-Add Date Setting (defaults to 1st of every month, customizable 1-28)
                if (state.isHomeowner && state.recurringBills.isNotEmpty()) {
                    val savedDay = (rentBill?.dueDayOfMonth ?: state.recurringBills.first().dueDayOfMonth).coerceIn(1, 28)
                    var selectedDay by remember(savedDay) { mutableIntStateOf(savedDay) }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Auto-Add Date Each Month",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = "Automatically adds fixed bills on the ${formatOrdinalDay(selectedDay)} of every month.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { if (selectedDay > 1) selectedDay-- },
                                    enabled = selectedDay > 1,
                                    modifier = Modifier.testTag("settings_bill_day_minus")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Remove,
                                        contentDescription = "Earlier day"
                                    )
                                }
                                Text(
                                    text = formatOrdinalDay(selectedDay),
                                    style = MonoAmountMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.primary
                                )
                                IconButton(
                                    onClick = { if (selectedDay < 28) selectedDay++ },
                                    enabled = selectedDay < 28,
                                    modifier = Modifier.testTag("settings_bill_day_plus")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = "Later day"
                                    )
                                }
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            AUTO_ADD_DAY_PRESETS.forEach { presetDay ->
                                val isSelected = selectedDay == presetDay
                                FilterChip(
                                    selected = isSelected,
                                    onClick = { selectedDay = presetDay },
                                    label = { Text(formatOrdinalDay(presetDay), fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal) },
                                    colors = ledgerChoiceChipColors(),
                                    border = ledgerChoiceChipBorder(isSelected)
                                )
                            }
                        }

                        if (selectedDay != savedDay) {
                            Button(
                                onClick = { onUpdateFixedBillsAutoPostDay(selectedDay) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("settings_save_bill_day_button")
                            ) {
                                Text("Save Auto-Add Date (${formatOrdinalDay(selectedDay)})")
                            }
                        }
                    }
                }
            }
        }

        // 2B. House Rent + Room Electricity Rule (Uses Fixed Monthly House Rent automatically)
        run {
            val fixedRentCents = state.household.effectiveFixedRentCents(state.recurringBills)
            val rentIncludesElec = state.household.rentIncludesElectricity
            val allowOthers = state.household.allowRoommatesRentSplit
            val canEditRule = state.isHomeowner || allowOthers

            LedgerCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bolt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Column {
                            Text(
                                text = "Rent & Electricity Together?",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Uses your Fixed House Rent (${MonthlyLedgerCalculator.formatMoney(fixedRentCents, sym)}) from Fixed Monthly Bills above — any extra goes to Room Electricity.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (canEditRule) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "House Rent comes with Electricity",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "Auto-calculates Room Electricity as (Total Bill − Fixed House Rent).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = rentIncludesElec,
                                onCheckedChange = { checked ->
                                    onUpdateRentElectricityRule(
                                        checked,
                                        fixedRentCents,
                                        if (state.isHomeowner) allowOthers else null
                                    )
                                },
                                modifier = Modifier.testTag("settings_rent_includes_electricity_switch")
                            )
                        }

                        if (rentIncludesElec) {
                            val exampleBill = fixedRentCents + 115_00L
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Auto-split: ${MonthlyLedgerCalculator.formatMoney(exampleBill, sym)} bill → " +
                                        "${MonthlyLedgerCalculator.formatMoney(fixedRentCents, sym)} Fixed Rent + " +
                                        "${MonthlyLedgerCalculator.formatMoney(115_00L, sym)} Room Electricity",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }

                        if (state.isHomeowner) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Allow others to use & toggle",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = "Lets roommates log combined Rent + Electricity bills and change this setting.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = allowOthers,
                                    onCheckedChange = { checked ->
                                        onUpdateRentElectricityRule(
                                            rentIncludesElec,
                                            fixedRentCents,
                                            checked
                                        )
                                    },
                                    modifier = Modifier.testTag("settings_allow_roommates_rent_split_switch")
                                )
                            }
                        }

                        if (rentIncludesElec) {
                            FilledTonalButton(
                                onClick = onLogCombinedRentElectricity,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("settings_log_combined_rent_button")
                            ) {
                                Icon(Icons.Rounded.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Log Combined Rent + Electricity")
                            }
                        }
                    } else {
                        Text(
                            text = "Fixed Rent: ${MonthlyLedgerCalculator.formatMoney(fixedRentCents, sym)} · " +
                                if (rentIncludesElec) "Billed together (ON)" else "Separate bills (OFF)",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = "Homeowner currently manages this setting. Ask the homeowner to turn on 'Allow others to use & toggle' in Settings.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // 3. Last Month Pending Balances (Carryover)
        if (state.isHomeowner) {
            LedgerCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AccountBalanceWallet,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Last Month Pending Balances",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "Add or adjust starting carryover owed (+) or credited (-) per roommate.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    FilledTonalButton(
                        onClick = onEditLastMonthBalances,
                        modifier = Modifier.testTag("settings_edit_last_month_balances_button")
                    ) {
                        Text("Edit")
                    }
                }
            }
        }

        // 4. Web App Access (Locked to https://room-ledger-marfa.web.app/)
        LedgerCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Language,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "Web App Access",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "Same live database for iPhone & browser users.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Text(
                    text = webInviteUrl,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(webInviteUrl))
                            onCopyWebLink()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("settings_copy_web_link_button")
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Copy Link")
                    }
                    FilledTonalButton(
                        onClick = { onOpenWebApp(webInviteUrl) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("settings_open_web_app_button")
                    ) {
                        Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Open Web")
                    }
                }
            }
        }

        // 5. Notifications
        LedgerCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Notifications,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "End-of-Month Reminder",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = "Notifies once on the last day of each month.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = state.userProfile.notificationsEnabled,
                    onCheckedChange = { wantEnabled ->
                        if (wantEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            !NotificationHelper.hasNotificationPermission(context)
                        ) {
                            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            onToggleNotifications(wantEnabled)
                        }
                    },
                    modifier = Modifier.testTag("settings_notifications_switch")
                )
            }
        }

        // 5b. App Updates
        LedgerCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.SystemUpdate,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "App Updates",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = "Installed v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FilledTonalButton(
                    onClick = onCheckForUpdate,
                    modifier = Modifier.testTag("settings_check_for_update_button")
                ) {
                    Text("Check for Update")
                }
            }
        }

        // 6. Account & Security
        LedgerCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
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
                Text(
                    text = "${if (state.isHouseOwner) "Homeowner" else "Roommate"} · ${state.userProfile.email.ifBlank { state.userProfile.displayName }}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (state.isEmailPasswordAccount && state.userProfile.email.isNotBlank()) {
                    FilledTonalButton(
                        onClick = onSendPasswordReset,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("settings_password_reset_button")
                    ) {
                        Icon(Icons.Rounded.LockReset, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Send Password Reset Email")
                    }
                }
            }
        }

        // 7. Roommates & Session Actions
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            FilledTonalButton(
                onClick = onOpenRoomTab,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("settings_open_room_button")
            ) {
                Icon(Icons.Rounded.Group, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Roommates")
            }
            OutlinedButton(
                onClick = onExitSession,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("settings_sign_out_button")
            ) {
                Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Sign Out")
            }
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
                .testTag("settings_leave_house_permanently_button")
        ) {
            Icon(Icons.Rounded.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                if (state.isHouseOwner) "Delete House Permanently"
                else "Leave House Permanently"
            )
        }

        Spacer(modifier = Modifier.height(20.dp))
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
                        "This permanently deletes ${state.household.name} and deactivates Homeowner Code ${state.household.inviteCode} for everyone."
                    } else {
                        "This permanently removes your roommate profile from ${state.household.name}."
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
                    modifier = Modifier.testTag("settings_confirm_permanent_leave_button")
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

@Composable
private fun FixedBillQuickRow(
    bill: RecurringBill,
    payerName: String,
    currencySymbol: String,
    onEdit: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        CategoryBadgeIcon(category = bill.categoryEnum(), size = 36.dp)
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = bill.title,
                    style = MaterialTheme.typography.titleSmall
                )
                if (!bill.active) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = "Paused",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                        )
                    }
                }
            }
            Text(
                text = "Auto-adds on ${formatOrdinalDay(bill.dueDayOfMonth)} · Paid by $payerName",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(
            text = MonthlyLedgerCalculator.formatMoney(bill.amountCents, currencySymbol),
            style = MonoAmountMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface
        )
        IconButton(
            onClick = onEdit,
            modifier = Modifier.testTag("settings_edit_bill_${bill.id}")
        ) {
            Icon(
                imageVector = Icons.Rounded.Edit,
                contentDescription = "Edit ${bill.title}",
                tint = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
internal fun LastMonthBalancesDialog(
    household: Household,
    onDismiss: () -> Unit,
    onSave: (Map<String, Long>) -> Unit
) {
    val members = remember(household) { household.memberList() }
    val sym = household.currencySymbol

    // True = Owes (+), False = Owed / Credit (-)
    val owesFlags = remember(household.id, members.size) {
        mutableStateMapOf<String, Boolean>().apply {
            members.forEach { m -> put(m.memberId, m.openingBalanceCents >= 0L) }
        }
    }
    val amountInputs = remember(household.id, members.size) {
        mutableStateMapOf<String, String>().apply {
            members.forEach { m ->
                val absCents = abs(m.openingBalanceCents)
                put(
                    m.memberId,
                    if (absCents == 0L) "" else String.format(Locale.US, "%.2f", absCents / 100.0)
                )
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Last Month Pending Balances") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Enter each roommate's starting balance from last month. Future months carry over automatically when Zelle payments are marked paid.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                members.forEachIndexed { idx, member ->
                    if (idx > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                    }
                    val isOwes = owesFlags[member.memberId] ?: true
                    val rawAmt = amountInputs[member.memberId] ?: ""

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            MemberAvatar(name = member.name, colorHex = member.avatarColorHex, size = 28.dp)
                            Text(
                                text = member.name,
                                style = MaterialTheme.typography.titleSmall
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = isOwes,
                                onClick = { owesFlags[member.memberId] = true },
                                label = { Text("Owes (+)", fontWeight = if (isOwes) FontWeight.SemiBold else FontWeight.Normal) },
                                colors = ledgerChoiceChipColors(selectedAccent = RoomLedgerThemeTokens.extended.negative),
                                border = ledgerChoiceChipBorder(isOwes, selectedAccent = RoomLedgerThemeTokens.extended.negative)
                            )
                            FilterChip(
                                selected = !isOwes,
                                onClick = { owesFlags[member.memberId] = false },
                                label = { Text("Owed (-)", fontWeight = if (!isOwes) FontWeight.SemiBold else FontWeight.Normal) },
                                colors = ledgerChoiceChipColors(selectedAccent = RoomLedgerThemeTokens.extended.positive),
                                border = ledgerChoiceChipBorder(!isOwes, selectedAccent = RoomLedgerThemeTokens.extended.positive)
                            )
                        }
                        OutlinedTextField(
                            value = rawAmt,
                            onValueChange = { amountInputs[member.memberId] = it },
                            label = { Text("Amount ($sym)") },
                            placeholder = { Text("0.00") },
                            textStyle = MonoAmountMedium,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("last_month_input_${member.memberId}")
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val result = buildMap<String, Long> {
                        members.forEach { member ->
                            val raw = amountInputs[member.memberId]?.replace("$", "")?.replace(",", "")?.trim().orEmpty()
                            val parsedAbs = ((raw.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0) * 100.0).roundToLong()
                            val isOwes = owesFlags[member.memberId] ?: true
                            put(member.memberId, if (isOwes) parsedAbs else -parsedAbs)
                        }
                    }
                    onSave(result)
                },
                modifier = Modifier.testTag("save_last_month_balances_button")
            ) {
                Text("Save Balances")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
