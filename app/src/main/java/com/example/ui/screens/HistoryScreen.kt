package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Receipt
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import com.example.ui.components.CategoryOutlinePill
import com.example.ui.components.EnlargedReceiptDialog
import com.example.ui.components.LedgerCard
import com.example.ui.components.ReceiptOutlinePill
import com.example.ui.components.categoryAccentColor
import com.example.ui.components.decodeBase64Bitmap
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
    val extended = RoomLedgerThemeTokens.extended
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<ExpenseCategory?>(null) }
    var groupByCategory by remember { mutableStateOf(false) }
    var inspectedExpense by remember { mutableStateOf<Expense?>(null) }
    var openReceiptEnlargedImmediately by remember { mutableStateOf(false) }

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
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Top Search & Category Filter Card
        item {
            LedgerCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = {
                            Text(
                                text = "Search expenses by title, merchant, or note...",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = "Search",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = extended.nestedCard,
                            unfocusedContainerColor = extended.nestedCard,
                            focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                            unfocusedBorderColor = extended.cardBorder
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("history_search_input")
                    )

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        item {
                            HistoryFilterPill(
                                label = "All",
                                selected = selectedCategory == null,
                                onClick = { selectedCategory = null },
                                testTag = "filter_cat_all"
                            )
                        }
                        items(ExpenseCategory.entries) { cat ->
                            val isSelected = selectedCategory == cat
                            HistoryFilterPill(
                                label = cat.shortLabel,
                                selected = isSelected,
                                onClick = { selectedCategory = if (selectedCategory == cat) null else cat },
                                testTag = "filter_cat_${cat.name.lowercase()}"
                            )
                        }
                    }
                }
            }
        }

        // Main Expenses Container Card
        item {
            LedgerCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Expenses (${filteredExpenses.size})",
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                text = state.summary.monthLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        HistoryFilterPill(
                            label = if (groupByCategory) "Grouped" else "Timeline",
                            selected = groupByCategory,
                            onClick = { groupByCategory = !groupByCategory },
                            testTag = "toggle_history_grouping"
                        )
                    }

                    if (filteredExpenses.isEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp, horizontal = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Receipt,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = if (searchQuery.isNotBlank() || selectedCategory != null) {
                                    "No matching expenses"
                                } else {
                                    "No expenses for ${state.summary.monthLabel}"
                                },
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "Tap + Add Expense to scan a receipt or log a shared purchase.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else if (groupByCategory) {
                        ExpenseCategory.entries.forEach { cat ->
                            val group = filteredExpenses.filter { it.categoryEnum() == cat }
                            if (group.isNotEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 6.dp, bottom = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = cat.label.uppercase(),
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = categoryAccentColor(cat)
                                    )
                                    Text(
                                        text = MonthlyLedgerCalculator.formatMoney(group.sumOf { it.totalCents }, sym),
                                        style = MonoAmountCompact,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                group.forEach { exp ->
                                    ExpenseRowCard(
                                        expense = exp,
                                        payerName = state.household.memberName(exp.paidByMemberId),
                                        currencySymbol = sym,
                                        onClick = {
                                            openReceiptEnlargedImmediately = false
                                            inspectedExpense = exp
                                            onInspectExpense(exp)
                                        },
                                        onReceiptClick = {
                                            openReceiptEnlargedImmediately = true
                                            inspectedExpense = exp
                                            onInspectExpense(exp)
                                        }
                                    )
                                }
                            }
                        }
                    } else {
                        filteredExpenses.forEach { exp ->
                            ExpenseRowCard(
                                expense = exp,
                                payerName = state.household.memberName(exp.paidByMemberId),
                                currencySymbol = sym,
                                onClick = {
                                    openReceiptEnlargedImmediately = false
                                    inspectedExpense = exp
                                    onInspectExpense(exp)
                                },
                                onReceiptClick = {
                                    openReceiptEnlargedImmediately = true
                                    inspectedExpense = exp
                                    onInspectExpense(exp)
                                }
                            )
                        }
                    }
                }
            }
        }

        if (state.summary.monthSettlements.isNotEmpty() && selectedCategory == null) {
            item {
                LedgerCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Settlements (${state.summary.monthSettlements.size})",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = extended.positive
                        )
                        state.summary.monthSettlements.forEach { settlement ->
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
            }
        }
    }

    inspectedExpense?.let { expense ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = {
                inspectedExpense = null
                openReceiptEnlargedImmediately = false
                onDismissExpenseDetail()
            },
            sheetState = sheetState
        ) {
            ExpenseDetailSheetContent(
                expense = expense,
                household = state.household,
                receiptViewerState = receiptViewerState,
                autoEnlargeReceipt = openReceiptEnlargedImmediately,
                onDelete = {
                    onDeleteExpense(expense)
                    inspectedExpense = null
                    openReceiptEnlargedImmediately = false
                    onDismissExpenseDetail()
                }
            )
        }
    }
}

@Composable
private fun HistoryFilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    val extended = RoomLedgerThemeTokens.extended
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else extended.nestedCard,
        border = if (selected) {
            null
        } else {
            BorderStroke(1.dp, extended.cardBorder)
        },
        modifier = Modifier.testTag(testTag)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            ),
            color = if (selected) {
                MaterialTheme.colorScheme.onPrimary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExpenseRowCard(
    expense: Expense,
    payerName: String,
    currencySymbol: String,
    onClick: () -> Unit,
    onReceiptClick: () -> Unit = onClick
) {
    val extended = RoomLedgerThemeTokens.extended
    val subtitle = remember(expense.id, payerName, expense.merchant, expense.note, expense.title) {
        buildList {
            add("Paid by $payerName")
            val merchant = expense.merchant.trim()
            if (merchant.isNotEmpty() && !merchant.equals(expense.title.trim(), ignoreCase = true)) {
                add(merchant)
            }
            val note = expense.note?.trim().orEmpty()
            if (note.isNotEmpty() && !note.equals(merchant, ignoreCase = true)) {
                add(note)
            }
        }.joinToString(" · ")
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("expense_card_${expense.id}"),
        shape = RoundedCornerShape(14.dp),
        color = extended.nestedCard,
        border = BorderStroke(1.dp, extended.cardBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    CategoryOutlinePill(
                        category = expense.categoryEnum(),
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                    Text(
                        text = expense.title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                    if (expense.hasReceipt) {
                        ReceiptOutlinePill(
                            modifier = Modifier
                                .align(Alignment.CenterVertically)
                                .clip(RoundedCornerShape(999.dp))
                                .clickable(onClick = onReceiptClick)
                                .testTag("receipt_pill_${expense.id}")
                        )
                    }
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Text(
                text = MonthlyLedgerCalculator.formatMoney(expense.totalCents, currencySymbol),
                style = MonoAmountMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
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
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = extended.nestedCard,
        border = BorderStroke(1.dp, extended.cardBorder)
    ) {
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
    autoEnlargeReceipt: Boolean = false,
    onDelete: () -> Unit
) {
    val sym = household.currencySymbol
    var isReceiptEnlarged by remember(expense.id) { mutableStateOf(false) }
    var didAutoEnlarge by remember(expense.id, autoEnlargeReceipt) { mutableStateOf(false) }

    LaunchedEffect(receiptViewerState, autoEnlargeReceipt) {
        if (autoEnlargeReceipt && !didAutoEnlarge && receiptViewerState is ReceiptViewerState.Loaded &&
            receiptViewerState.receipt?.imageBase64 != null
        ) {
            didAutoEnlarge = true
            isReceiptEnlarged = true
        }
    }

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

        // Synced receipt photo preview (tap to enlarge full-screen)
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
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(MaterialTheme.shapes.medium)
                                        .clickable { isReceiptEnlarged = true }
                                        .testTag("enlarge_receipt_preview_button")
                                ) {
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = "Uploaded receipt photo, tap to enlarge",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = Color(0xCC0A0D13),
                                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(10.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.OpenInFull,
                                                contentDescription = "Enlarge receipt",
                                                tint = Color.White,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Text(
                                                text = "Tap to enlarge",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                                color = Color.White
                                            )
                                        }
                                    }
                                }

                                if (isReceiptEnlarged) {
                                    EnlargedReceiptDialog(
                                        title = expense.title,
                                        onBackToNormal = { isReceiptEnlarged = false }
                                    ) { imageModifier ->
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = "Enlarged receipt photo",
                                            contentScale = ContentScale.Fit,
                                            modifier = imageModifier
                                        )
                                    }
                                }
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
