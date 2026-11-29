package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Receipt
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.Expense
import com.example.data.model.ExpenseCategory
import com.example.data.model.Settlement
import com.example.domain.MonthlyLedgerCalculator
import com.example.ui.components.CategoryBadgeIcon
import com.example.ui.components.LedgerCard
import com.example.ui.components.categoryAccentColor
import com.example.ui.components.decodeBase64Bitmap
import com.example.ui.components.ledgerChoiceChipBorder
import com.example.ui.components.ledgerChoiceChipColors
import com.example.ui.theme.MonoAmountCompact
import com.example.ui.theme.MonoAmountMedium
import com.example.ui.theme.RoomLedgerThemeTokens
import com.example.viewmodel.HouseholdUiState
import com.example.viewmodel.ReceiptViewerState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    state: HouseholdUiState.Ready,
    receiptViewerState: ReceiptViewerState,
    onInspectExpense: (Expense) -> Unit,
    onDismissExpenseDetail: () -> Unit,
    onDeleteExpense: (Expense) -> Unit,
    onDeleteSettlement: (Settlement) -> Unit
) {
    val sym = state.household.currencySymbol
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<ExpenseCategory?>(null) }
    var groupByCategory by remember { mutableStateOf(false) }
    var inspectedExpense by remember { mutableStateOf<Expense?>(null) }

    val filteredExpenses = remember(state.summary.monthExpenses, searchQuery, selectedCategory) {
        state.summary.monthExpenses.filter { exp ->
            val matchesCat = selectedCategory == null || exp.categoryEnum() == selectedCategory
            val q = searchQuery.trim().lowercase()
            val matchesQuery = q.isEmpty() ||
                exp.title.lowercase().contains(q) ||
                exp.merchant.lowercase().contains(q) ||
                exp.note.orEmpty().lowercase().contains(q) ||
                exp.receiptLocationLabel.orEmpty().lowercase().contains(q) ||
                state.household.memberName(exp.paidByMemberId).lowercase().contains(q)
            matchesCat && matchesQuery
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("history_screen_list"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "${state.summary.monthLabel} History",
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        text = "${filteredExpenses.size} expenses · ${state.summary.monthSettlements.size} settlements",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FilterChip(
                    selected = groupByCategory,
                    onClick = { groupByCategory = !groupByCategory },
                    label = { Text(if (groupByCategory) "Sheet View" else "Timeline", fontWeight = if (groupByCategory) FontWeight.SemiBold else FontWeight.Normal) },
                    colors = ledgerChoiceChipColors(),
                    border = ledgerChoiceChipBorder(groupByCategory),
                    modifier = Modifier.testTag("toggle_history_grouping")
                )
            }
        }

        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search store, note, location, or roommate...") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = "Search") },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("history_search_input")
            )
        }

        // Category choice filter bar
        item {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                item {
                    val allSelected = selectedCategory == null
                    FilterChip(
                        selected = allSelected,
                        onClick = { selectedCategory = null },
                        label = { Text("All", fontWeight = if (allSelected) FontWeight.SemiBold else FontWeight.Normal) },
                        colors = ledgerChoiceChipColors(),
                        border = ledgerChoiceChipBorder(allSelected)
                    )
                }
                items(ExpenseCategory.entries) { cat ->
                    val isSelected = selectedCategory == cat
                    val accent = categoryAccentColor(cat)
                    FilterChip(
                        selected = isSelected,
                        onClick = { selectedCategory = if (selectedCategory == cat) null else cat },
                        label = { Text(cat.shortLabel, fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal) },
                        colors = ledgerChoiceChipColors(selectedAccent = accent),
                        border = ledgerChoiceChipBorder(isSelected, selectedAccent = accent),
                        modifier = Modifier.testTag("filter_cat_${cat.name.lowercase()}")
                    )
                }
            }
        }

        if (filteredExpenses.isEmpty() && state.summary.monthSettlements.isEmpty()) {
            item {
                LedgerCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Receipt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(40.dp)
                        )
                        Text(
                            text = "No transactions for ${state.summary.monthLabel}",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Tap Add Expense to scan a receipt or log a shared purchase.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else if (groupByCategory) {
            ExpenseCategory.entries.forEach { cat ->
                val group = filteredExpenses.filter { it.categoryEnum() == cat }
                if (group.isNotEmpty()) {
                    item(key = "header_${cat.name}") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = cat.label.uppercase(),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = MonthlyLedgerCalculator.formatMoney(group.sumOf { it.totalCents }, sym),
                                style = MonoAmountCompact,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    items(group, key = { it.id }) { exp ->
                        ExpenseRowCard(
                            expense = exp,
                            payerName = state.household.memberName(exp.paidByMemberId),
                            currencySymbol = sym,
                            onClick = {
                                inspectedExpense = exp
                                onInspectExpense(exp)
                            }
                        )
                    }
                }
            }
        } else {
            items(filteredExpenses, key = { it.id }) { exp ->
                ExpenseRowCard(
                    expense = exp,
                    payerName = state.household.memberName(exp.paidByMemberId),
                    currencySymbol = sym,
                    onClick = {
                        inspectedExpense = exp
                        onInspectExpense(exp)
                    }
                )
            }
        }

        if (state.summary.monthSettlements.isNotEmpty() && selectedCategory == null) {
            item {
                Text(
                    text = "RECORDED SETTLEMENTS",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = RoomLedgerThemeTokens.extended.positive,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            items(state.summary.monthSettlements, key = { "settle_${it.id}" }) { settlement ->
                SettlementRowCard(
                    settlement = settlement,
                    fromName = state.household.memberName(settlement.fromMemberId),
                    toName = state.household.memberName(settlement.toMemberId),
                    currencySymbol = sym,
                    onDelete = { onDeleteSettlement(settlement) }
                )
            }
        }
    }

    inspectedExpense?.let { expense ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = {
                inspectedExpense = null
                onDismissExpenseDetail()
            },
            sheetState = sheetState
        ) {
            ExpenseDetailSheetContent(
                expense = expense,
                household = state.household,
                receiptViewerState = receiptViewerState,
                onDelete = {
                    onDeleteExpense(expense)
                    inspectedExpense = null
                    onDismissExpenseDetail()
                }
            )
        }
    }
}

@Composable
private fun ExpenseRowCard(
    expense: Expense,
    payerName: String,
    currencySymbol: String,
    onClick: () -> Unit
) {
    LedgerCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("expense_card_${expense.id}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CategoryBadgeIcon(category = expense.categoryEnum(), size = 40.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = expense.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = buildString {
                            append("Paid by $payerName")
                            if (!expense.note.isNullOrBlank()) {
                                append(" · ${expense.note}")
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = MonthlyLedgerCalculator.formatMoney(expense.totalCents, currencySymbol),
                        style = MonoAmountMedium
                    )
                    Text(
                        text = expense.splitTypeEnum().label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (expense.hasReceipt || !expense.receiptLocationLabel.isNullOrBlank() || !expense.receiptDateLabel.isNullOrBlank()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (expense.hasReceipt) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Receipt,
                                    contentDescription = "Receipt attached",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = "Receipt",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                    val metaParts = listOfNotNull(
                        expense.receiptDateLabel,
                        expense.receiptTimeLabel,
                        expense.receiptLocationLabel
                    )
                    if (metaParts.isNotEmpty()) {
                        Text(
                            text = metaParts.joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettlementRowCard(
    settlement: Settlement,
    fromName: String,
    toName: String,
    currencySymbol: String,
    onDelete: () -> Unit
) {
    val extended = RoomLedgerThemeTokens.extended
    LedgerCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = "Settled",
                tint = extended.positive,
                modifier = Modifier.size(28.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "$fromName paid $toName",
                    style = MaterialTheme.typography.titleSmall
                )
                if (!settlement.note.isNullOrBlank()) {
                    Text(
                        text = settlement.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Text(
                text = MonthlyLedgerCalculator.formatMoney(settlement.amountCents, currencySymbol),
                style = MonoAmountMedium,
                color = extended.positive
            )
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Rounded.Delete,
                    contentDescription = "Delete settlement",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
internal fun ExpenseDetailSheetContent(
    expense: Expense,
    household: com.example.data.model.Household,
    receiptViewerState: ReceiptViewerState,
    onDelete: () -> Unit
) {
    val sym = household.currencySymbol
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CategoryBadgeIcon(category = expense.categoryEnum(), size = 44.dp)
            Column(modifier = Modifier.weight(1f)) {
                Text(text = expense.title, style = MaterialTheme.typography.titleLarge)
                Text(
                    text = "${expense.categoryEnum().label} · Paid by ${household.memberName(expense.paidByMemberId)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = MonthlyLedgerCalculator.formatMoney(expense.totalCents, sym),
                style = MonoAmountMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary
            )
        }

        if (!expense.note.isNullOrBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Note: ${expense.note}",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        // Background-captured metadata card (Date, Time, Location)
        if (!expense.receiptDateLabel.isNullOrBlank() ||
            !expense.receiptTimeLabel.isNullOrBlank() ||
            !expense.receiptLocationLabel.isNullOrBlank()
        ) {
            LedgerCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "RECEIPT METADATA",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (!expense.receiptDateLabel.isNullOrBlank()) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.CalendarToday, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(expense.receiptDateLabel, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    if (!expense.receiptTimeLabel.isNullOrBlank()) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Schedule, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(expense.receiptTimeLabel, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    if (!expense.receiptLocationLabel.isNullOrBlank()) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.LocationOn, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(expense.receiptLocationLabel, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }

        // Synced receipt photo preview
        if (expense.hasReceipt) {
            LedgerCard(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(240.dp),
                    contentAlignment = Alignment.Center
                ) {
                    when (receiptViewerState) {
                        ReceiptViewerState.Idle, ReceiptViewerState.Loading -> {
                            CircularProgressIndicator()
                        }
                        is ReceiptViewerState.Error -> {
                            Text(
                                text = receiptViewerState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = RoomLedgerThemeTokens.extended.negative,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                        is ReceiptViewerState.Loaded -> {
                            val bmp = remember(receiptViewerState.receipt?.imageBase64) {
                                receiptViewerState.receipt?.imageBase64?.let { decodeBase64Bitmap(it) }
                            }
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "Uploaded receipt photo",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(MaterialTheme.shapes.medium)
                                )
                            } else {
                                Text("Receipt image unavailable", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }

        // Split Breakdown
        LedgerCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "SPLIT BREAKDOWN (${expense.splitTypeEnum().label.uppercase()})",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                expense.splits.forEach { (memberId, shareCents) ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(household.memberName(memberId), style = MaterialTheme.typography.bodyMedium)
                        Text(
                            text = MonthlyLedgerCalculator.formatMoney(shareCents, sym),
                            style = MonoAmountCompact
                        )
                    }
                }
            }
        }

        // AI-Extracted Line Items
        val itemsList = expense.lineItems.orEmpty()
        if (itemsList.isNotEmpty()) {
            LedgerCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "RECEIPT ITEMS (${itemsList.size})",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    itemsList.forEachIndexed { i, item ->
                        if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = item.name,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = MonthlyLedgerCalculator.formatMoney(item.amountCents, sym),
                                style = MonoAmountCompact
                            )
                        }
                    }
                }
            }
        }

        OutlinedButton(
            onClick = onDelete,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("delete_expense_button")
        ) {
            Icon(Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Delete Expense")
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}
