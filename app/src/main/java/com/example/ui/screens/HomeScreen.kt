package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Receipt
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.Expense
import com.example.data.model.ExpenseCategory
import com.example.data.model.PaymentNudge
import com.example.data.model.Settlement
import com.example.domain.MemberSheetRow
import com.example.domain.MonthlyLedgerCalculator
import com.example.domain.SuggestedTransfer
import com.example.ui.components.CategoryBadgeIcon
import com.example.ui.components.LedgerCard
import com.example.ui.components.MemberAvatar
import com.example.ui.components.categoryAccentColor
import com.example.ui.components.ledgerChoiceChipBorder
import com.example.ui.components.ledgerChoiceChipColors
import com.example.ui.theme.Coral400
import com.example.ui.theme.Emerald400
import com.example.ui.theme.MonoAmountCompact
import com.example.ui.theme.MonoAmountHero
import com.example.ui.theme.MonoAmountLarge
import com.example.ui.theme.MonoAmountMedium
import com.example.ui.theme.RoomLedgerThemeTokens
import com.example.ui.theme.Slate200
import com.example.ui.theme.Slate300
import com.example.viewmodel.HouseholdUiState
import com.example.viewmodel.ReceiptViewerState
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: HouseholdUiState.Ready,
    receiptViewerState: ReceiptViewerState,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onSelectMonth: (String) -> Unit,
    onShareMonthlySheet: () -> Unit,
    onOpenSettings: () -> Unit,
    onEditLastMonthBalances: () -> Unit,
    onInspectExpense: (Expense) -> Unit,
    onDismissExpenseDetail: () -> Unit,
    onDeleteExpense: (Expense) -> Unit,
    onRecordSettlement: (SuggestedTransfer, Long, String?) -> Unit,
    onSendNudge: (SuggestedTransfer) -> Unit,
    onAcknowledgeNudge: (String) -> Unit,
    onOpenAddExpense: () -> Unit
) {
    val sym = state.household.currencySymbol
    val summary = state.summary
    val myRow = summary.memberRows.firstOrNull { it.memberId == state.currentMemberId }
    var settlingTransfer by remember { mutableStateOf<SuggestedTransfer?>(null) }
    var inspectedExpense by remember { mutableStateOf<Expense?>(null) }

    val incomingNudges = remember(state.activeNudges, state.currentMemberId, state.userProfile.userId) {
        state.activeNudges.filter {
            it.toUid == state.userProfile.userId || it.toMemberId == state.currentMemberId
        }
    }

    val groupedMonthlyExpenses = remember(summary.monthExpenses) {
        ExpenseCategory.entries.associateWith { cat ->
            summary.monthExpenses
                .filter { it.categoryEnum() == cat }
                .sortedByDescending { it.createdAt?.seconds ?: 0L }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("home_screen_list"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Household Header & Share Action
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = state.household.name,
                        style = MaterialTheme.typography.headlineMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${state.household.members.size} roommates · Code ${state.household.inviteCode}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                val headerExtended = RoomLedgerThemeTokens.extended
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            width = 1.dp,
                            color = headerExtended.cardBorder.copy(alpha = if (headerExtended.isDark) 0.85f else 0.75f)
                        )
                    ) {
                        IconButton(
                            onClick = onShareMonthlySheet,
                            modifier = Modifier.testTag("share_sheet_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Share,
                                contentDescription = "Share monthly sheet",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            width = 1.dp,
                            color = headerExtended.cardBorder.copy(alpha = if (headerExtended.isDark) 0.85f else 0.75f)
                        )
                    ) {
                        IconButton(
                            onClick = onOpenSettings,
                            modifier = Modifier.testTag("open_settings_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = "Open settings",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }

        // Floating Pill Month Switcher (strictly bounded to months with data + current month)
        item {
            val extended = RoomLedgerThemeTokens.extended
            val currentMonthKey = remember { MonthlyLedgerCalculator.currentMonthKey() }
            var showMonthMenu by remember { mutableStateOf(false) }
            val hasMultipleMonths = state.availableMonthKeys.size > 1

            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .shadow(
                            elevation = if (extended.isDark) 2.dp else 6.dp,
                            shape = RoundedCornerShape(999.dp),
                            ambientColor = extended.subtleShadow,
                            spotColor = extended.subtleShadow
                        ),
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        width = 1.dp,
                        color = extended.cardBorder.copy(alpha = if (extended.isDark) 0.7f else 0.55f)
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        IconButton(
                            onClick = onPreviousMonth,
                            enabled = state.canGoPreviousMonth,
                            modifier = Modifier.testTag("prev_month_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                                contentDescription = "Previous month",
                                tint = MaterialTheme.colorScheme.onSurface.copy(
                                    alpha = if (state.canGoPreviousMonth) 1f else 0.25f
                                )
                            )
                        }
                        Box {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable(enabled = hasMultipleMonths) { showMonthMenu = true }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                AnimatedContent(
                                    targetState = summary.monthLabel,
                                    transitionSpec = {
                                        (fadeIn(tween(200)) + slideInVertically { it / 5 })
                                            .togetherWith(fadeOut(tween(150)) + slideOutVertically { -it / 5 })
                                    },
                                    label = "month_label_transition"
                                ) { label ->
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.testTag("selected_month_label")
                                    )
                                }
                                if (hasMultipleMonths) {
                                    Icon(
                                        imageVector = Icons.Rounded.ExpandMore,
                                        contentDescription = "Choose available month",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            DropdownMenu(
                                expanded = showMonthMenu,
                                onDismissRequest = { showMonthMenu = false }
                            ) {
                                state.availableMonthKeys.reversed().forEach { key ->
                                    val isCurrent = key == currentMonthKey
                                    val isSelected = key == state.selectedMonthKey
                                    val label = MonthlyLedgerCalculator.formatMonthLabel(key)
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = if (isCurrent) "$label (Current)" else label,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                                color = if (isSelected) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurface
                                                }
                                            )
                                        },
                                        onClick = {
                                            showMonthMenu = false
                                            onSelectMonth(key)
                                        }
                                    )
                                }
                            }
                        }
                        IconButton(
                            onClick = onNextMonth,
                            enabled = state.canGoNextMonth,
                            modifier = Modifier.testTag("next_month_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = "Next month",
                                tint = MaterialTheme.colorScheme.onSurface.copy(
                                    alpha = if (state.canGoNextMonth) 1f else 0.25f
                                )
                            )
                        }
                    }
                }
            }
        }

        // Incoming Payment Nudges Banner
        if (incomingNudges.isNotEmpty()) {
            item {
                AnimatedVisibility(visible = true) {
                    NudgeAlertCard(
                        nudge = incomingNudges.first(),
                        senderName = state.household.memberName(incomingNudges.first().fromMemberId),
                        currencySymbol = sym,
                        onDismiss = { onAcknowledgeNudge(incomingNudges.first().id) }
                    )
                }
            }
        }

        // 2. Emerald-Glass Hero Card: Account Owner's Monthly Spending on Top, Total Spend Below
        item {
            NetPositionHeroCard(
                mySpentCents = myRow?.spentCents ?: 0L,
                myName = myRow?.name ?: state.userProfile.displayName,
                isHomeowner = state.isHomeowner,
                totalCents = summary.totalCents,
                perPersonCents = summary.perPersonAverageCents,
                myPendingCents = myRow?.thisMonthPendingCents ?: 0L,
                currencySymbol = sym,
                expenseCount = summary.monthExpenses.size
            )
        }

        // 3. Visual Per-Person Balance Cards Strip
        if (summary.memberRows.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Per-Person Balances",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "${summary.memberRows.size} roommates",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    PerPersonBalanceCardsRow(
                        rows = summary.memberRows,
                        currentMemberId = state.currentMemberId,
                        currencySymbol = sym
                    )
                }
            }
        }

        // 4. Compact Category-Grouped Current Month Expenses
        item {
            GroupedMonthlyExpensesCard(
                monthLabel = summary.monthLabel,
                groupedExpenses = groupedMonthlyExpenses,
                monthTotalCents = summary.totalCents,
                totalCount = summary.monthExpenses.size,
                memberNameResolver = { state.household.memberName(it) },
                currencySymbol = sym,
                onExpenseClick = { exp ->
                    inspectedExpense = exp
                    onInspectExpense(exp)
                },
                onAddExpense = onOpenAddExpense
            )
        }

        // 5. Monthly Balance Sheet Matrix (Mirrors User's Spreadsheet)
        item {
            MonthlySheetTableCard(
                rows = summary.memberRows,
                totalSpentCents = summary.totalCents,
                totalLastMonthCents = summary.totalLastMonthBalanceCents,
                totalPendingCents = summary.totalPendingCheckCents,
                currentMemberId = state.currentMemberId,
                currencySymbol = sym,
                canEditLastMonth = state.isHomeowner,
                onEditLastMonthBalances = onEditLastMonthBalances
            )
        }

        // 6. Zelle & Automatic Debt Settlement Tracker
        item {
            SuggestedSettlementsCard(
                transfers = summary.suggestedTransfers,
                memberRows = summary.memberRows,
                monthSettlements = summary.monthSettlements,
                memberNameResolver = { state.household.memberName(it) },
                currencySymbol = sym,
                onSettleClick = { settlingTransfer = it },
                onRemindClick = onSendNudge
            )
        }
    }

    settlingTransfer?.let { transfer ->
        SettleUpDialog(
            transfer = transfer,
            currencySymbol = sym,
            onDismiss = { settlingTransfer = null },
            onConfirm = { cents, note ->
                onRecordSettlement(transfer, cents, note)
                settlingTransfer = null
            }
        )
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
private fun PerPersonBalanceCardsRow(
    rows: List<MemberSheetRow>,
    currentMemberId: String,
    currencySymbol: String
) {
    val extended = RoomLedgerThemeTokens.extended
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("per_person_balances_row")
    ) {
        items(rows, key = { it.memberId }) { row ->
            val isMe = row.memberId == currentMemberId
            val isCreditor = row.thisMonthPendingCents < 0L
            val isDebtor = row.thisMonthPendingCents > 0L

            val badgeBg = when {
                isCreditor -> extended.positiveContainer
                isDebtor -> extended.negativeContainer
                else -> MaterialTheme.colorScheme.surfaceVariant
            }
            val badgeFg = when {
                isCreditor -> extended.positive
                isDebtor -> extended.negative
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            val statusLabel = when {
                isCreditor -> "Owed ${MonthlyLedgerCalculator.formatMoney(-row.thisMonthPendingCents, currencySymbol)}"
                isDebtor -> "Owes ${MonthlyLedgerCalculator.formatMoney(row.thisMonthPendingCents, currencySymbol)}"
                else -> "Clear"
            }

            val cardShape = MaterialTheme.shapes.medium
            Surface(
                modifier = Modifier
                    .width(176.dp)
                    .shadow(
                        elevation = if (extended.isDark) 2.dp else 7.dp,
                        shape = cardShape,
                        ambientColor = extended.subtleShadow,
                        spotColor = extended.subtleShadow
                    )
                    .testTag("balance_card_${row.memberId}"),
                shape = cardShape,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    width = if (isMe) 1.5.dp else 1.dp,
                    color = if (isMe) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.75f)
                    } else {
                        extended.cardBorder.copy(alpha = if (extended.isDark) 0.7f else 0.5f)
                    }
                ),
                tonalElevation = 0.dp
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MemberAvatar(name = row.name, colorHex = row.avatarColorHex, size = 34.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = row.name,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (isMe) {
                                Text(
                                    text = "You",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Spent this month",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = MonthlyLedgerCalculator.formatMoney(row.spentCents, currencySymbol),
                            style = MonoAmountMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (row.lastMonthBalanceCents != 0L) {
                            Text(
                                text = "Carryover: ${MonthlyLedgerCalculator.formatMoney(row.lastMonthBalanceCents, currencySymbol)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Surface(
                        color = badgeBg,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = badgeFg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupedMonthlyExpensesCard(
    monthLabel: String,
    groupedExpenses: Map<ExpenseCategory, List<Expense>>,
    monthTotalCents: Long,
    totalCount: Int,
    memberNameResolver: (String) -> String,
    currencySymbol: String,
    onExpenseClick: (Expense) -> Unit,
    onAddExpense: () -> Unit
) {
    // Expand categories that contain expenses by default; users can collapse/expand each group
    var collapsedCategories by remember(monthLabel) { mutableStateOf(setOf<ExpenseCategory>()) }

    LedgerCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("dashboard_grouped_expenses_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "$monthLabel Expenses",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = if (totalCount == 0) {
                            "Grouped by category"
                        } else {
                            "$totalCount ${if (totalCount == 1) "item" else "items"} grouped by category"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(
                    onClick = onAddExpense,
                    modifier = Modifier.testTag("dashboard_add_expense_inline")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Add")
                }
            }

            if (totalCount == 0) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Receipt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(32.dp)
                        )
                        Text(
                            text = "No expenses logged for $monthLabel yet",
                            style = MaterialTheme.typography.titleSmall,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "Snap a receipt or log House Rent, Electricity, Internet, or Groceries to populate this month's ledger.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        FilledTonalButton(
                            onClick = onAddExpense,
                            modifier = Modifier.testTag("empty_add_expense_button")
                        ) {
                            Text("Log First Expense")
                        }
                    }
                }
            } else {
                val nonEmptyCategories = ExpenseCategory.entries.filter {
                    !groupedExpenses[it].isNullOrEmpty()
                }
                nonEmptyCategories.forEachIndexed { idx, cat ->
                    if (idx > 0) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
                    }
                    val catItems = groupedExpenses[cat].orEmpty()
                    val catTotal = catItems.sumOf { it.totalCents }
                    val fraction = if (monthTotalCents > 0L) {
                        (catTotal.toFloat() / monthTotalCents.toFloat()).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    val isExpanded = cat !in collapsedCategories
                    val chevronRotation by animateFloatAsState(
                        targetValue = if (isExpanded) 180f else 0f,
                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                        label = "chevron_rotation_${cat.name}"
                    )

                    Column(
                        modifier = Modifier.animateContentSize(
                            animationSpec = spring(stiffness = Spring.StiffnessMediumLow)
                        ),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        // Compact clickable Category Group Header (>=48dp touch target)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .clip(MaterialTheme.shapes.small)
                                .clickable {
                                    collapsedCategories = if (isExpanded) {
                                        collapsedCategories + cat
                                    } else {
                                        collapsedCategories - cat
                                    }
                                }
                                .padding(vertical = 4.dp)
                                .testTag("dashboard_cat_header_${cat.name.lowercase()}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CategoryBadgeIcon(category = cat, size = 36.dp)
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(
                                            text = cat.label,
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Surface(
                                            color = MaterialTheme.colorScheme.surfaceVariant,
                                            shape = RoundedCornerShape(999.dp)
                                        ) {
                                            Text(
                                                text = "${catItems.size}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = MonthlyLedgerCalculator.formatMoney(catTotal, currencySymbol),
                                        style = MonoAmountCompact.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                LinearProgressIndicator(
                                    progress = { fraction },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(5.dp)
                                        .clip(RoundedCornerShape(999.dp)),
                                    color = categoryAccentColor(cat),
                                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                                    strokeCap = StrokeCap.Round
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.ExpandMore,
                                contentDescription = if (isExpanded) "Collapse ${cat.label}" else "Expand ${cat.label}",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .size(20.dp)
                                    .rotate(chevronRotation)
                            )
                        }

                        // Compact Expense Rows inside this category
                        AnimatedVisibility(
                            visible = isExpanded,
                            enter = expandVertically(spring(stiffness = Spring.StiffnessMediumLow)) + fadeIn(tween(180)),
                            exit = shrinkVertically(spring(stiffness = Spring.StiffnessMediumLow)) + fadeOut(tween(140))
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(MaterialTheme.shapes.small)
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.38f))
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                catItems.forEachIndexed { rowIdx, exp ->
                                    if (rowIdx > 0) {
                                        HorizontalDivider(
                                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                                        )
                                    }
                                    CompactDashboardExpenseRow(
                                        expense = exp,
                                        payerName = memberNameResolver(exp.paidByMemberId),
                                        currencySymbol = currencySymbol,
                                        onClick = { onExpenseClick(exp) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactDashboardExpenseRow(
    expense: Expense,
    payerName: String,
    currencySymbol: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp)
            .testTag("dashboard_expense_row_${expense.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = expense.title,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (expense.hasReceipt) {
                    Icon(
                        imageVector = Icons.Rounded.Receipt,
                        contentDescription = "Receipt attached",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
            val subtitle = buildList {
                add("Paid by $payerName")
                if (!expense.receiptDateLabel.isNullOrBlank()) add(expense.receiptDateLabel)
                else if (!expense.note.isNullOrBlank()) add(expense.note)
            }.joinToString(" · ")
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = MonthlyLedgerCalculator.formatMoney(expense.totalCents, currencySymbol),
            style = MonoAmountCompact.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun NudgeAlertCard(
    nudge: PaymentNudge,
    senderName: String,
    currencySymbol: String,
    onDismiss: () -> Unit
) {
    Surface(
        color = RoomLedgerThemeTokens.extended.warningContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.NotificationsActive,
                contentDescription = "Payment reminder",
                tint = RoomLedgerThemeTokens.extended.warning
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Reminder from $senderName · ${MonthlyLedgerCalculator.formatMoney(nudge.amountCents, currencySymbol)}",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = nudge.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(onClick = onDismiss) {
                Text("Got it")
            }
        }
    }
}

@Composable
private fun NetPositionHeroCard(
    mySpentCents: Long,
    myName: String,
    isHomeowner: Boolean,
    totalCents: Long,
    perPersonCents: Long,
    myPendingCents: Long,
    currencySymbol: String,
    expenseCount: Int
) {
    val extended = RoomLedgerThemeTokens.extended
    val heroShape = MaterialTheme.shapes.large
    val statusText = when {
        myPendingCents < 0L -> "You are owed ${MonthlyLedgerCalculator.formatMoney(-myPendingCents, currencySymbol)}"
        myPendingCents > 0L -> "You owe ${MonthlyLedgerCalculator.formatMoney(myPendingCents, currencySymbol)}"
        else -> "You're all settled up"
    }
    val statusColor = when {
        myPendingCents < 0L -> Emerald400
        myPendingCents > 0L -> Coral400
        else -> Slate200
    }
    val roleLabel = if (isHomeowner) "Owner · $myName" else myName

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = if (extended.isDark) 6.dp else 14.dp,
                shape = heroShape,
                ambientColor = extended.heroEnd.copy(alpha = 0.30f),
                spotColor = extended.heroStart.copy(alpha = 0.28f)
            )
            .clip(heroShape)
            .background(
                Brush.linearGradient(
                    colors = listOf(extended.heroStart, extended.heroMid, extended.heroEnd)
                )
            )
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            extended.heroGlow.copy(alpha = 0.16f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.88f, size.height * 0.14f),
                        radius = size.width * 0.56f
                    ),
                    radius = size.width * 0.56f,
                    center = Offset(size.width * 0.88f, size.height * 0.14f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            extended.heroGlow.copy(alpha = 0.08f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.12f, size.height * 0.92f),
                        radius = size.width * 0.44f
                    ),
                    radius = size.width * 0.44f,
                    center = Offset(size.width * 0.12f, size.height * 0.92f)
                )
            }
            .border(
                width = 1.dp,
                color = Color.White.copy(alpha = 0.12f),
                shape = heroShape
            )
            .padding(20.dp)
            .testTag("hero_spending_card")
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            // Top Section: Account Owner's / Current User's Monthly Spending
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "YOUR MONTHLY SPENDING",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = Slate300
                    )
                    Surface(
                        color = Color.White.copy(alpha = 0.11f),
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.16f))
                    ) {
                        Text(
                            text = roleLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                AnimatedContent(
                    targetState = mySpentCents,
                    transitionSpec = {
                        (fadeIn(tween(220)) + slideInVertically { it / 6 })
                            .togetherWith(fadeOut(tween(140)))
                    },
                    label = "owner_spend_anim"
                ) { amount ->
                    Text(
                        text = MonthlyLedgerCalculator.formatMoney(amount, currencySymbol),
                        style = MonoAmountHero,
                        color = Color.White,
                        modifier = Modifier.testTag("hero_owner_spend_amount")
                    )
                }

                // Refined Standing Pill
                Surface(
                    color = Color.White.copy(alpha = 0.09f),
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(0.75.dp, statusColor.copy(alpha = 0.28f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(statusColor)
                        )
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = statusColor
                        )
                    }
                }
            }

            // Bottom Frosted Obsidian Strip: Total Household Spend -> Per Person Avg -> Entries
            Surface(
                color = Color.White.copy(alpha = 0.08f),
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier.weight(1.2f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Total Spend",
                            style = MaterialTheme.typography.labelSmall,
                            color = Slate300
                        )
                        AnimatedContent(
                            targetState = totalCents,
                            transitionSpec = { fadeIn(tween(200)).togetherWith(fadeOut(tween(140))) },
                            label = "total_spend_anim"
                        ) { total ->
                            Text(
                                text = MonthlyLedgerCalculator.formatMoney(total, currencySymbol),
                                style = MonoAmountLarge,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("hero_total_spend_amount")
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(30.dp)
                            .background(Color.White.copy(alpha = 0.14f))
                    )

                    Column(
                        modifier = Modifier
                            .weight(1.1f)
                            .padding(start = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Per Person",
                            style = MaterialTheme.typography.labelSmall,
                            color = Slate300
                        )
                        Text(
                            text = MonthlyLedgerCalculator.formatMoney(perPersonCents, currencySymbol),
                            style = MonoAmountLarge,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(30.dp)
                            .background(Color.White.copy(alpha = 0.14f))
                    )

                    Column(
                        modifier = Modifier
                            .weight(0.65f)
                            .padding(start = 12.dp),
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Entries",
                            style = MaterialTheme.typography.labelSmall,
                            color = Slate300
                        )
                        Text(
                            text = "$expenseCount",
                            style = MonoAmountLarge,
                            color = Color.White,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthlySheetTableCard(
    rows: List<MemberSheetRow>,
    totalSpentCents: Long,
    totalLastMonthCents: Long,
    totalPendingCents: Long,
    currentMemberId: String,
    currencySymbol: String,
    canEditLastMonth: Boolean,
    onEditLastMonthBalances: () -> Unit
) {
    val extended = RoomLedgerThemeTokens.extended
    LedgerCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Roommate Balance Sheet",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "- owed to you · + you owe",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (canEditLastMonth) {
                    TextButton(
                        onClick = onEditLastMonthBalances,
                        modifier = Modifier.testTag("edit_last_month_balances_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Last Mo.")
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Member",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1.25f)
                )
                Text(
                    text = "Spending",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "Last Mo.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(0.95f)
                )
                Text(
                    text = "Pending",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(1.05f)
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            rows.forEach { row ->
                val pendingColor = when {
                    row.thisMonthPendingCents < 0L -> extended.positive
                    row.thisMonthPendingCents > 0L -> extended.negative
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1.25f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MemberAvatar(name = row.name, colorHex = row.avatarColorHex, size = 26.dp)
                        Text(
                            text = if (row.memberId == currentMemberId) "${row.name} (You)" else row.name,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = MonthlyLedgerCalculator.formatMoney(row.spentCents, currencySymbol),
                        style = MonoAmountCompact,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = MonthlyLedgerCalculator.formatMoney(row.lastMonthBalanceCents, currencySymbol),
                        style = MonoAmountCompact,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(0.95f)
                    )
                    Text(
                        text = MonthlyLedgerCalculator.formatMoney(row.thisMonthPendingCents, currencySymbol),
                        style = MonoAmountCompact.copy(fontWeight = FontWeight.Bold),
                        color = pendingColor,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(1.05f)
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Total",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.weight(1.25f)
                )
                Text(
                    text = MonthlyLedgerCalculator.formatMoney(totalSpentCents, currencySymbol),
                    style = MonoAmountCompact.copy(fontWeight = FontWeight.Bold),
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = MonthlyLedgerCalculator.formatMoney(totalLastMonthCents, currencySymbol),
                    style = MonoAmountCompact,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(0.95f)
                )
                Text(
                    text = MonthlyLedgerCalculator.formatMoney(totalPendingCents, currencySymbol),
                    style = MonoAmountCompact.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(1.05f)
                )
            }
        }
    }
}

@Composable
private fun SuggestedSettlementsCard(
    transfers: List<SuggestedTransfer>,
    memberRows: List<MemberSheetRow>,
    monthSettlements: List<Settlement>,
    memberNameResolver: (String) -> String,
    currencySymbol: String,
    onSettleClick: (SuggestedTransfer) -> Unit,
    onRemindClick: (SuggestedTransfer) -> Unit
) {
    val extended = RoomLedgerThemeTokens.extended
    val clearCount = memberRows.count { it.thisMonthPendingCents <= 0L }
    val allClear = transfers.isEmpty()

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
                        imageVector = Icons.Rounded.Payments,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Zelle & Debt Settlement",
                        style = MaterialTheme.typography.titleMedium
                    )
                }
                if (memberRows.isNotEmpty()) {
                    Surface(
                        color = if (allClear) MaterialTheme.colorScheme.surfaceVariant else extended.warningContainer,
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = if (allClear) "All Clear" else "$clearCount/${memberRows.size} Clear",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = if (allClear) MaterialTheme.colorScheme.onSurface else extended.warning,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            if (transfers.isEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.small)
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "All settled",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                    Column {
                        Text(
                            text = "Everyone is clear!",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "No pending Zelle transfers needed for this month.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                transfers.forEachIndexed { idx, transfer ->
                    if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = transfer.fromName,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                    contentDescription = "pays",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = transfer.toName,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = MonthlyLedgerCalculator.formatMoney(transfer.amountCents, currencySymbol),
                                style = MonoAmountMedium,
                                color = extended.negative
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            FilledTonalButton(
                                onClick = { onSettleClick(transfer) },
                                modifier = Modifier
                                    .weight(1.25f)
                                    .testTag("settle_transfer_${idx}")
                            ) {
                                Text("Mark Paid (Zelle)")
                            }
                            OutlinedButton(
                                onClick = { onRemindClick(transfer) },
                                modifier = Modifier
                                    .weight(0.85f)
                                    .testTag("remind_transfer_${idx}")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.NotificationsActive,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Remind")
                            }
                        }
                    }
                }
            }

            // Cleared Payments Log for this month so everyone sees who already sent Zelle
            if (monthSettlements.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "CLEARED THIS MONTH",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = extended.positive
                    )
                    monthSettlements.forEach { settlement ->
                        val fromName = memberNameResolver(settlement.fromMemberId)
                        val toName = memberNameResolver(settlement.toMemberId)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.small)
                                .background(extended.positiveContainer.copy(alpha = 0.55f))
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "Cleared",
                                tint = extended.positive,
                                modifier = Modifier.size(18.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "$fromName paid $toName",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = settlement.note?.takeIf { it.isNotBlank() } ?: "Zelle",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = MonthlyLedgerCalculator.formatMoney(settlement.amountCents, currencySymbol),
                                style = MonoAmountCompact.copy(fontWeight = FontWeight.Bold),
                                color = extended.positive
                            )
                        }
                    }
                }
            }
        }
    }
}

private val PAYMENT_METHODS = listOf("Zelle", "Cash", "Venmo", "Bank")

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettleUpDialog(
    transfer: SuggestedTransfer,
    currencySymbol: String,
    onDismiss: () -> Unit,
    onConfirm: (Long, String?) -> Unit
) {
    var amountText by remember(transfer) {
        mutableStateOf(String.format(Locale.US, "%.2f", transfer.amountCents / 100.0))
    }
    var paymentMethod by remember(transfer) { mutableStateOf("Zelle") }
    var referenceNote by remember(transfer) { mutableStateOf("") }
    val parsedCents = MonthlyLedgerCalculator.parseAmountExpressionToCents(amountText)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Mark Payment Received") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "${transfer.fromName} pays ${transfer.toName}",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Amount ($currencySymbol)") },
                    supportingText = {
                        Text("Enter full amount to mark Clear, or a partial amount to carry the rest forward.")
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Payment Method",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PAYMENT_METHODS.forEach { method ->
                        val isSelected = paymentMethod == method
                        FilterChip(
                            selected = isSelected,
                            onClick = { paymentMethod = method },
                            label = { Text(method, fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal) },
                            colors = ledgerChoiceChipColors(),
                            border = ledgerChoiceChipBorder(isSelected)
                        )
                    }
                }
                OutlinedTextField(
                    value = referenceNote,
                    onValueChange = { referenceNote = it.take(120) },
                    label = { Text("$paymentMethod confirmation / memo (optional)") },
                    placeholder = { Text("e.g., Conf #8492 or Nov 30") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (parsedCents != null && parsedCents > 0L) {
                        val ref = referenceNote.trim()
                        val fullNote = if (ref.isNotEmpty()) "$paymentMethod · $ref" else paymentMethod
                        onConfirm(parsedCents, fullNote)
                    }
                },
                enabled = parsedCents != null && parsedCents > 0L
            ) {
                Text("Mark Paid")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
