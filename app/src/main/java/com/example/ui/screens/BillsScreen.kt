package com.example.ui.screens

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.EventRepeat
import androidx.compose.material.icons.rounded.PostAdd
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.model.BillFrequency
import com.example.data.model.ExpenseCategory
import com.example.data.model.Household
import com.example.data.model.RecurringBill
import com.example.data.model.SplitType
import com.example.domain.MonthlyLedgerCalculator
import com.example.ui.components.CategoryBadgeIcon
import com.example.ui.components.LedgerCard
import com.example.ui.theme.MonoAmountMedium
import com.example.viewmodel.HouseholdUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BillsScreen(
    state: HouseholdUiState.Ready,
    onSaveRecurringBill: (
        title: String,
        category: ExpenseCategory,
        amountCents: Long,
        frequency: BillFrequency,
        dueDayOfMonth: Int,
        paidByMemberId: String,
        splitType: SplitType,
        splits: Map<String, Long>,
        autoPost: Boolean
    ) -> Unit,
    onToggleBill: (RecurringBill, Boolean) -> Unit,
    onDeleteBill: (RecurringBill) -> Unit,
    onPostBillNow: (RecurringBill) -> Unit
) {
    val sym = state.household.currencySymbol
    var showCreateSheet by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("bills_screen_list"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Recurring & Fixed Bills",
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        text = "House Rent ($935.00), Internet ($40.21), and repeating shared splits",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FilledTonalButton(
                    onClick = { showCreateSheet = true },
                    modifier = Modifier.testTag("add_recurring_bill_button")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("New Bill")
                }
            }
        }

        if (state.recurringBills.isEmpty()) {
            item {
                LedgerCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.EventRepeat,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(38.dp)
                        )
                        Text("No recurring bills yet", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Add fixed monthly House Rent, Internet, or Electricity bills to split automatically every month.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(onClick = { showCreateSheet = true }) {
                            Text("Create Recurring Bill")
                        }
                    }
                }
            }
        } else {
            items(state.recurringBills, key = { it.id }) { bill ->
                RecurringBillCard(
                    bill = bill,
                    payerName = state.household.memberName(bill.paidByMemberId),
                    selectedMonthKey = state.selectedMonthKey,
                    selectedMonthLabel = state.summary.monthLabel,
                    currencySymbol = sym,
                    onToggle = { active -> onToggleBill(bill, active) },
                    onPostNow = { onPostBillNow(bill) },
                    onDelete = { onDeleteBill(bill) }
                )
            }
        }
    }

    if (showCreateSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showCreateSheet = false },
            sheetState = sheetState
        ) {
            CreateRecurringBillSheet(
                household = state.household,
                defaultPayerId = state.currentMemberId,
                onDismiss = { showCreateSheet = false },
                onSave = { title, cat, cents, freq, day, payer, splitType, splits, autoPost ->
                    onSaveRecurringBill(title, cat, cents, freq, day, payer, splitType, splits, autoPost)
                    showCreateSheet = false
                }
            )
        }
    }
}

@Composable
private fun RecurringBillCard(
    bill: RecurringBill,
    payerName: String,
    selectedMonthKey: String,
    selectedMonthLabel: String,
    currencySymbol: String,
    onToggle: (Boolean) -> Unit,
    onPostNow: () -> Unit,
    onDelete: () -> Unit
) {
    val alreadyPostedThisMonth = bill.lastPostedPeriodKey == selectedMonthKey
    LedgerCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CategoryBadgeIcon(category = bill.categoryEnum(), size = 42.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = bill.title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "${bill.frequencyEnum().label} · Day ${bill.dueDayOfMonth} · Paid by $payerName",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = MonthlyLedgerCalculator.formatMoney(bill.amountCents, currencySymbol),
                    style = MonoAmountMedium.copy(fontWeight = FontWeight.Bold)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (bill.autoPost) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Autorenew,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "Auto-Split",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = bill.categoryEnum().shortLabel,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
                Switch(
                    checked = bill.active,
                    onCheckedChange = onToggle,
                    modifier = Modifier.testTag("toggle_bill_${bill.id}")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalButton(
                    onClick = onPostNow,
                    enabled = !alreadyPostedThisMonth,
                    modifier = Modifier.testTag("post_bill_${bill.id}")
                ) {
                    Icon(Icons.Rounded.PostAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        if (alreadyPostedThisMonth) "Logged for $selectedMonthLabel"
                        else "Post to $selectedMonthLabel"
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Rounded.Delete,
                        contentDescription = "Delete recurring bill",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CreateRecurringBillSheet(
    household: Household,
    defaultPayerId: String,
    onDismiss: () -> Unit,
    onSave: (
        title: String,
        category: ExpenseCategory,
        amountCents: Long,
        frequency: BillFrequency,
        dueDayOfMonth: Int,
        paidByMemberId: String,
        splitType: SplitType,
        splits: Map<String, Long>,
        autoPost: Boolean
    ) -> Unit
) {
    val members = remember(household) { household.memberList() }
    var title by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(ExpenseCategory.HOUSE_RENT) }
    var frequency by remember { mutableStateOf(BillFrequency.MONTHLY) }
    var dueDay by remember { mutableIntStateOf(1) }
    var payerId by remember { mutableStateOf(defaultPayerId) }
    var autoPost by remember { mutableStateOf(true) }

    val parsedCents = MonthlyLedgerCalculator.parseAmountExpressionToCents(amountText)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "New Recurring Bill",
            style = MaterialTheme.typography.titleLarge
        )

        OutlinedTextField(
            value = title,
            onValueChange = { title = it.take(100) },
            label = { Text("Bill Name") },
            placeholder = { Text("e.g., House Rent, Electricity, Internet") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("bill_title_input")
        )

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = amountText,
                onValueChange = { amountText = it },
                label = { Text("Amount (${household.currencySymbol})") },
                placeholder = { Text("935.00") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier
                    .weight(1.4f)
                    .testTag("bill_amount_input")
            )
            OutlinedTextField(
                value = dueDay.toString(),
                onValueChange = { v ->
                    val parsed = v.filter { it.isDigit() }.toIntOrNull()
                    if (parsed != null) dueDay = parsed.coerceIn(1, 28)
                },
                label = { Text("Due Day") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.weight(0.8f)
            )
        }

        // Category Choice Chips
        Text("Category", style = MaterialTheme.typography.labelLarge)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ExpenseCategory.entries.forEach { cat ->
                FilterChip(
                    selected = category == cat,
                    onClick = { category = cat },
                    label = { Text(cat.label) }
                )
            }
        }

        // Frequency Chips
        Text("Frequency", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BillFrequency.entries.forEach { freq ->
                FilterChip(
                    selected = frequency == freq,
                    onClick = { frequency = freq },
                    label = { Text(freq.label) }
                )
            }
        }

        // Default Payer Chips
        Text("Paid By", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            members.forEach { member ->
                FilterChip(
                    selected = payerId == member.memberId,
                    onClick = { payerId = member.memberId },
                    label = { Text(member.name) }
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Auto-post to monthly sheet", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = "Automatically adds this split once each month on the due day.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = autoPost, onCheckedChange = { autoPost = it })
        }

        Button(
            onClick = {
                val cents = parsedCents ?: return@Button
                val splits = MonthlyLedgerCalculator.computeEqualSplits(cents, members.map { it.memberId })
                onSave(
                    title.trim().ifBlank { category.label },
                    category,
                    cents,
                    frequency,
                    dueDay,
                    payerId,
                    SplitType.EQUAL,
                    splits,
                    autoPost
                )
            },
            enabled = parsedCents != null && parsedCents > 0L,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("save_recurring_bill_button")
        ) {
            Text("Save Recurring Bill")
        }

        Spacer(modifier = Modifier.height(20.dp))
    }
}
