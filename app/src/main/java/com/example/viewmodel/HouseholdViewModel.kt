package com.example.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.RoommateSession
import com.example.core.RoommateSessionStore
import com.example.core.unwrapFirestoreError
import com.example.data.model.AppUpdateConfig
import com.example.data.model.BillFrequency
import com.example.data.model.Expense
import com.example.data.model.ExpenseCategory
import com.example.data.model.Household
import com.example.data.model.PaymentNudge
import com.example.data.model.ReceiptImage
import com.example.data.model.RecurringBill
import com.example.data.model.Settlement
import com.example.data.model.SplitType
import com.example.data.model.UserProfile
import com.example.data.repository.HouseholdRepository
import com.example.domain.MonthlyLedgerCalculator
import com.example.domain.MonthlySheetSummary
import com.example.domain.SuggestedTransfer
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar

private const val TAG = "HouseholdVM"
private val MONTH_KEY_REGEX = Regex("^20\\d{2}-(0[1-9]|1[0-2])$")

sealed interface ActiveSession {
    val actorId: String
    val displayName: String
    val isHomeowner: Boolean
    val authProviderLabel: String
    val isEmailPasswordAccount: Boolean

    data class Homeowner(
        val uid: String,
        override val displayName: String,
        val email: String,
        val photoUrl: String?,
        override val authProviderLabel: String = "Google (Gmail)",
        override val isEmailPasswordAccount: Boolean = false
    ) : ActiveSession {
        override val actorId: String get() = uid
        override val isHomeowner: Boolean get() = true
    }

    data class Roommate(
        val session: RoommateSession
    ) : ActiveSession {
        override val actorId: String get() = session.memberId
        override val displayName: String get() = session.username
        override val isHomeowner: Boolean get() = false
        override val authProviderLabel: String get() = "Google (Gmail)"
        override val isEmailPasswordAccount: Boolean get() = false
    }
}

sealed interface HouseholdUiState {
    data object Loading : HouseholdUiState
    data class NeedsOnboarding(val userProfile: UserProfile?) : HouseholdUiState
    data class Ready(
        val isHomeowner: Boolean,
        val userProfile: UserProfile,
        val authProviderLabel: String,
        val isEmailPasswordAccount: Boolean,
        val household: Household,
        val currentMemberId: String,
        val selectedMonthKey: String,
        val availableMonthKeys: List<String>,
        val canGoPreviousMonth: Boolean,
        val canGoNextMonth: Boolean,
        val summary: MonthlySheetSummary,
        val allExpenses: List<Expense>,
        val allSettlements: List<Settlement>,
        val recurringBills: List<RecurringBill>,
        val activeNudges: List<PaymentNudge>,
        val appUpdateConfig: AppUpdateConfig? = null
    ) : HouseholdUiState {
        val isHouseOwner: Boolean
            get() = isHomeowner && household.createdByUid == currentMemberId
    }
    data class Error(val message: String) : HouseholdUiState
}

sealed interface ReceiptViewerState {
    data object Idle : ReceiptViewerState
    data object Loading : ReceiptViewerState
    data class Loaded(val receipt: ReceiptImage?) : ReceiptViewerState
    data class Error(val message: String) : ReceiptViewerState
}

@OptIn(ExperimentalCoroutinesApi::class)
class HouseholdViewModel(
    private val repository: HouseholdRepository,
    val activeSession: ActiveSession,
    private val roommateSessionStore: RoommateSessionStore,
    private val onPostNotification: (id: Int, title: String, body: String, isPaymentReminder: Boolean) -> Unit,
    private val onSyncEndOfMonthReminder: (householdName: String, pendingSummary: String, enabled: Boolean) -> Unit,
    private val onSyncExpenseWorker: (householdId: String, currencySymbol: String, actorId: String, enabled: Boolean) -> Unit = { _, _, _, _ -> },
    private val hasSeededExpenseBaseline: (householdId: String) -> Boolean = { false },
    private val seedExpenseBaseline: (householdId: String, expenseIds: Collection<String>) -> Unit = { _, _ -> },
    private val markExpenseSeen: (householdId: String, expenseId: String) -> Boolean = { _, _ -> true },
    private val isLocallyCreatedExpense: (expenseId: String) -> Boolean = { false }
) : ViewModel() {

    private val _selectedMonthKey = MutableStateFlow(MonthlyLedgerCalculator.currentMonthKey())
    val selectedMonthKey: StateFlow<String> = _selectedMonthKey.asStateFlow()

    private val _isActionBusy = MutableStateFlow(false)
    val isActionBusy: StateFlow<Boolean> = _isActionBusy.asStateFlow()

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    private val _receiptViewerState = MutableStateFlow<ReceiptViewerState>(ReceiptViewerState.Idle)
    val receiptViewerState: StateFlow<ReceiptViewerState> = _receiptViewerState.asStateFlow()

    private val notifiedNudgeIds = mutableSetOf<String>()
    private val notifiedExpenseIds = mutableSetOf<String>()
    private val autoPostedKeys = mutableSetOf<String>()
    private val seededDefaultBillsHouseholds = mutableSetOf<String>()
    private val clearedStaleHouseholdIds = mutableSetOf<String>()

    init {
        if (activeSession is ActiveSession.Homeowner) {
            viewModelScope.launch {
                repository.ensureUserProfile(
                    userId = activeSession.uid,
                    displayName = activeSession.displayName,
                    email = activeSession.email,
                    photoUrl = activeSession.photoUrl
                )
            }
        }
    }

    val uiState: StateFlow<HouseholdUiState> = buildUiStateFlow()
        .catch { error ->
            val rootError = unwrapFirestoreError(error) ?: throw error
            Log.w(TAG, "Error observing household data", rootError)
            emit(HouseholdUiState.Error(rootError.localizedMessage ?: "Failed to load household ledger."))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = HouseholdUiState.Loading
        )

    private fun buildUiStateFlow(): Flow<HouseholdUiState> = when (activeSession) {
        is ActiveSession.Homeowner -> {
            repository.observeUserProfile(activeSession.uid).flatMapLatest { profile ->
                val householdId = profile?.householdId
                if (profile == null || householdId.isNullOrBlank()) {
                    flowOf<HouseholdUiState>(HouseholdUiState.NeedsOnboarding(profile))
                } else {
                    observeHouseholdBundle(
                        householdId = householdId,
                        profile = profile,
                        currentUid = activeSession.uid,
                        accessCode = null,
                        fixedMemberId = null
                    )
                }
            }
        }

        is ActiveSession.Roommate -> {
            val s = activeSession.session
            roommateSessionStore.session.flatMapLatest { latestSession ->
                val current = latestSession ?: s
                val syntheticProfile = UserProfile(
                    id = current.memberId,
                    userId = current.memberId,
                    displayName = current.username,
                    email = "",
                    householdId = current.householdId,
                    notificationsEnabled = current.notificationsEnabled
                )
                observeHouseholdBundle(
                    householdId = current.householdId,
                    profile = syntheticProfile,
                    currentUid = null,
                    accessCode = current.homeownerCode,
                    fixedMemberId = current.memberId
                )
            }
        }
    }

    private fun observeHouseholdBundle(
        householdId: String,
        profile: UserProfile,
        currentUid: String?,
        accessCode: String?,
        fixedMemberId: String?
    ): Flow<HouseholdUiState> = repository.observeHousehold(householdId).flatMapLatest { household ->
        val uid = currentUid ?: activeSession.actorId
        if (household == null || uid !in household.memberUids) {
            if (clearedStaleHouseholdIds.add(householdId)) {
                viewModelScope.launch {
                    repository.clearUserHouseholdId(uid)
                }
                if (household != null) {
                    _snackbarEvents.tryEmit("You are no longer a member of ${household.name}.")
                }
            }
            flowOf<HouseholdUiState>(HouseholdUiState.NeedsOnboarding(profile))
        } else {
            clearedStaleHouseholdIds.remove(householdId)
            val ledgerStateFlow = combine(
                repository.observeExpenses(householdId, currentUid, accessCode),
                repository.observeSettlements(householdId, currentUid, accessCode),
                repository.observeRecurringBills(householdId, currentUid, accessCode),
                repository.observePaymentNudges(householdId, currentUid, accessCode),
                _selectedMonthKey
            ) { expenses, settlements, bills, nudges, monthKey ->
                val currentMonth = MonthlyLedgerCalculator.currentMonthKey()
                val availableMonthKeys = buildSet {
                    add(currentMonth)
                    expenses.forEach { exp ->
                        if (MONTH_KEY_REGEX.matches(exp.monthKey)) add(exp.monthKey)
                    }
                    settlements.forEach { s ->
                        if (MONTH_KEY_REGEX.matches(s.monthKey)) add(s.monthKey)
                    }
                }.sorted()

                val effectiveMonthKey = if (monthKey in availableMonthKeys) monthKey else currentMonth
                val selectedIndex = availableMonthKeys.indexOf(effectiveMonthKey)

                val currentMemberId = fixedMemberId ?: household.memberIdForUid(uid)
                val isOwner = household.createdByUid == currentMemberId
                val summary = MonthlyLedgerCalculator.calculateMonthlySheet(
                    household = household,
                    allExpenses = expenses,
                    allSettlements = settlements,
                    selectedMonthKey = effectiveMonthKey
                )
                val activeNudges = nudges
                    .filter { !it.acknowledged }
                    .sortedByDescending { it.createdAt?.seconds ?: 0L }

                handleSideEffects(
                    profile = profile,
                    household = household,
                    currentMemberId = currentMemberId,
                    isOwner = isOwner,
                    summary = summary,
                    expenses = expenses,
                    settlements = settlements,
                    bills = bills,
                    activeNudges = activeNudges
                )

                HouseholdUiState.Ready(
                    isHomeowner = isOwner,
                    userProfile = profile,
                    authProviderLabel = activeSession.authProviderLabel,
                    isEmailPasswordAccount = activeSession.isEmailPasswordAccount,
                    household = household,
                    currentMemberId = currentMemberId,
                    selectedMonthKey = effectiveMonthKey,
                    availableMonthKeys = availableMonthKeys,
                    canGoPreviousMonth = selectedIndex > 0,
                    canGoNextMonth = selectedIndex in 0 until availableMonthKeys.lastIndex,
                    summary = summary,
                    allExpenses = expenses,
                    allSettlements = settlements,
                    recurringBills = bills.sortedBy { it.dueDayOfMonth },
                    activeNudges = activeNudges
                )
            }
            combine(
                ledgerStateFlow,
                repository.observeAppUpdateConfig(householdId)
            ) { readyState, updateConfig ->
                readyState.copy(appUpdateConfig = updateConfig)
            }
        }
    }

    private fun handleSideEffects(
        profile: UserProfile,
        household: Household,
        currentMemberId: String,
        isOwner: Boolean,
        summary: MonthlySheetSummary,
        expenses: List<Expense>,
        settlements: List<Settlement>,
        bills: List<RecurringBill>,
        activeNudges: List<PaymentNudge>
    ) {
        // Schedule automatic payment notification strictly for the LAST DAY of the month
        val pendingText = if (summary.suggestedTransfers.isEmpty()) {
            ""
        } else {
            summary.suggestedTransfers.joinToString(" · ") { t ->
                "${t.fromName} owes ${t.toName} ${MonthlyLedgerCalculator.formatMoney(t.amountCents, household.currencySymbol)}"
            }
        }
        onSyncEndOfMonthReminder(household.name, pendingText, profile.notificationsEnabled)
        onSyncExpenseWorker(
            household.id,
            household.currencySymbol,
            activeSession.actorId,
            profile.notificationsEnabled
        )

        if (isOwner) {
            viewModelScope.launch {
                repository.syncHouseholdMetadataIfNeeded(household, expenses, settlements, bills, activeNudges)
            }
        }

        // Backfill default fixed bills (House Rent $935.00 & Internet $40.21) once for existing households with no bills
        if (bills.isEmpty() && seededDefaultBillsHouseholds.add(household.id)) {
            viewModelScope.launch {
                repository.ensureDefaultFixedBills(
                    household = household,
                    existingBills = bills,
                    actorId = activeSession.actorId
                )
            }
        }

        // Auto-post due fixed recurring bills (e.g., House Rent $935, Internet $40.21) idempotently on/after their monthly day
        val currentMonth = MonthlyLedgerCalculator.currentMonthKey()
        val todayDay = Calendar.getInstance().get(Calendar.DAY_OF_MONTH)
        bills.filter { it.active && it.autoPost && todayDay >= it.dueDayOfMonth && it.lastPostedPeriodKey != currentMonth }
            .forEach { bill ->
                val guardKey = "${bill.id}_$currentMonth"
                if (autoPostedKeys.add(guardKey)) {
                    viewModelScope.launch {
                        repository.postRecurringBillForPeriod(
                            household = household,
                            bill = bill,
                            monthKey = currentMonth,
                            periodKey = currentMonth,
                            existingExpenses = expenses,
                            actorId = activeSession.actorId
                        )
                    }
                }
            }

        // Deliver real-time expense notifications & roommate nudges via Firebase
        if (!hasSeededExpenseBaseline(household.id)) {
            val allIds = expenses.map { it.id }
            seedExpenseBaseline(household.id, allIds)
            notifiedExpenseIds.addAll(allIds)
            activeNudges.filter { it.id.startsWith("exp_nudge_") }.forEach { notifiedNudgeIds.add(it.id) }
        } else {
            expenses.forEach { exp ->
                val isNewInPrefs = markExpenseSeen(household.id, exp.id)
                val isNewInSession = notifiedExpenseIds.add(exp.id)
                if (isNewInPrefs && isNewInSession) {
                    val expectedNudgeId = "exp_nudge_${exp.id}_$currentMemberId"
                        .replace(Regex("[^a-zA-Z0-9_-]"), "_")
                        .take(120)
                    notifiedNudgeIds.add(expectedNudgeId)

                    val createdLocallyOnThisDevice = isLocallyCreatedExpense(exp.id)
                    if (profile.notificationsEnabled && !createdLocallyOnThisDevice) {
                        val payerName = household.memberName(exp.paidByMemberId)
                        val amt = MonthlyLedgerCalculator.formatMoney(exp.totalCents, household.currencySymbol)
                        onPostNotification(
                            exp.id.hashCode(),
                            "$payerName added ${exp.title}",
                            "Total: $amt",
                            false
                        )
                        _snackbarEvents.tryEmit("$payerName added ${exp.title} · $amt")
                    }
                }
            }
        }

        if (profile.notificationsEnabled) {
            activeNudges.forEach { nudge ->
                val isForMe = nudge.toUid == activeSession.actorId || nudge.toMemberId == currentMemberId
                if (isForMe && nudge.createdByUid != activeSession.actorId && notifiedNudgeIds.add(nudge.id)) {
                    val sender = household.memberName(nudge.fromMemberId)
                    val amt = MonthlyLedgerCalculator.formatMoney(nudge.amountCents, household.currencySymbol)
                    if (nudge.id.startsWith("exp_nudge_")) {
                        onPostNotification(
                            nudge.id.hashCode(),
                            "New Expense · $sender",
                            nudge.message,
                            false
                        )
                    } else {
                        onPostNotification(
                            nudge.id.hashCode(),
                            "Payment Reminder from $sender",
                            "$amt requested · ${nudge.message}",
                            true
                        )
                    }
                }
            }
        }
    }

    fun selectPreviousMonth() {
        val ready = uiState.value as? HouseholdUiState.Ready ?: return
        val idx = ready.availableMonthKeys.indexOf(ready.selectedMonthKey)
        if (idx > 0) {
            _selectedMonthKey.value = ready.availableMonthKeys[idx - 1]
        }
    }

    fun selectNextMonth() {
        val ready = uiState.value as? HouseholdUiState.Ready ?: return
        val idx = ready.availableMonthKeys.indexOf(ready.selectedMonthKey)
        if (idx in 0 until ready.availableMonthKeys.lastIndex) {
            _selectedMonthKey.value = ready.availableMonthKeys[idx + 1]
        }
    }

    fun selectMonth(monthKey: String) {
        val ready = uiState.value as? HouseholdUiState.Ready
        if (ready == null || monthKey in ready.availableMonthKeys) {
            _selectedMonthKey.value = monthKey
        }
    }

    fun createHousehold(roomName: String, roommatesCsv: String, currencySymbol: String = "$") {
        viewModelScope.launch {
            _isActionBusy.value = true
            val initialRoommates = roommatesCsv
                .split(",", "\n")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            val result = repository.createHousehold(
                householdName = roomName,
                creatorName = activeSession.displayName.ifBlank { "Homeowner" },
                initialRoommates = initialRoommates,
                currencySymbol = currencySymbol
            )
            _isActionBusy.value = false
            result.onSuccess {
                _snackbarEvents.tryEmit("Home created! Share your Homeowner Code with roommates so they can sign in and join.")
            }.onFailure { err ->
                _snackbarEvents.tryEmit(err.localizedMessage ?: "Failed to create household.")
            }
        }
    }

    fun joinHousehold(code: String, preferredName: String = "") {
        viewModelScope.launch {
            _isActionBusy.value = true
            val resolvedName = preferredName.trim().ifBlank { activeSession.displayName }.ifBlank { "Roommate" }
            val result = repository.joinHouseholdByCode(
                rawCode = code,
                joinerName = resolvedName
            )
            _isActionBusy.value = false
            result.onSuccess {
                _snackbarEvents.tryEmit("Joined household securely!")
            }.onFailure { err ->
                _snackbarEvents.tryEmit(err.localizedMessage ?: "Could not join household.")
            }
        }
    }

    fun addRoommate(name: String, openingBalanceCents: Long) {
        val ready = uiState.value as? HouseholdUiState.Ready ?: return
        if (!ready.isHomeowner) return
        viewModelScope.launch {
            _isActionBusy.value = true
            val res = repository.addRoommateProfile(ready.household, name, openingBalanceCents)
            _isActionBusy.value = false
            res.onSuccess {
                _snackbarEvents.tryEmit("Added $name to ${ready.household.name}.")
            }.onFailure {
                _snackbarEvents.tryEmit(it.localizedMessage ?: "Failed to add roommate.")
            }
        }
    }

    fun updateRoommate(memberId: String, name: String, openingBalanceCents: Long) {
        val ready = uiState.value as? HouseholdUiState.Ready ?: return
        if (!ready.isHomeowner) return
        viewModelScope.launch {
            _isActionBusy.value = true
            val res = repository.updateRoommateProfile(ready.household, memberId, name, openingBalanceCents)
            _isActionBusy.value = false
            res.onSuccess {
                _snackbarEvents.tryEmit("Updated roommate profile.")
            }.onFailure {
                _snackbarEvents.tryEmit(it.localizedMessage ?: "Failed to update roommate.")
            }
        }
    }

    fun kickRoommate(memberId: String) {
        val ready = uiState.value as? HouseholdUiState.Ready ?: return
        if (!ready.isHouseOwner) return
        viewModelScope.launch {
            _isActionBusy.value = true
            val res = repository.kickRoommate(ready.household, memberId)
            _isActionBusy.value = false
            res.onSuccess { removedName ->
                _snackbarEvents.tryEmit("Removed $removedName permanently from ${ready.household.name}.")
            }.onFailure {
                _snackbarEvents.tryEmit(it.localizedMessage ?: "Failed to kick roommate.")
            }
        }
    }

    fun leaveOrDeleteHouseholdPermanently() {
        val ready = uiState.value as? HouseholdUiState.Ready ?: return
        val houseName = ready.household.name
        val isDeletingHouse = ready.isHouseOwner
        viewModelScope.launch {
            _isActionBusy.value = true
            val res = repository.leaveHouseholdPermanently(
                household = ready.household,
                memberId = ready.currentMemberId,
                isHomeownerSession = ready.isHomeowner
            )
            _isActionBusy.value = false
            res.onSuccess {
                _snackbarEvents.tryEmit(
                    if (isDeletingHouse) {
                        "Deleted '$houseName' permanently."
                    } else {
                        "Left '$houseName' permanently."
                    }
                )
            }.onFailure {
                _snackbarEvents.tryEmit(it.localizedMessage ?: "Could not complete request.")
            }
        }
    }

    fun updateHouseholdSettings(newName: String, currencySymbol: String) {
        val ready = uiState.value as? HouseholdUiState.Ready ?: return
        if (!ready.isHomeowner) return
        viewModelScope.launch {
            _isActionBusy.value = true
            val res = repository.updateHouseholdSettings(ready.household.id, newName, currencySymbol)
            _isActionBusy.value = false
            res.onSuccess {
                _snackbarEvents.tryEmit("Household settings saved.")
            }.onFailure {
                _snackbarEvents.tryEmit(it.localizedMessage ?: "Failed to save household settings.")
            }
        }
    }

    fun updateRentElectricityRule(
        rentIncludesElectricity: Boolean,
        fixedRentCents: Long,
        allowRoommatesRentSplit: Boolean?
    ) {
        val ready = uiState.value as? HouseholdUiState.Ready ?: return
        if (!ready.isHomeowner && !ready.household.allowRoommatesRentSplit) {
            _snackbarEvents.tryEmit("Only the homeowner can edit the Rent + Electricity rule.")
            return
        }
        val rentBill = ready.recurringBills.firstOrNull {
            it.id == "fixed_house_rent" || it.categoryEnum() == ExpenseCategory.HOUSE_RENT
        }
        viewModelScope.launch {
            _isActionBusy.value = true
            val res = repository.updateRentElectricityRule(
                household = ready.household,
                rentIncludesElectricity = rentIncludesElectricity,
                fixedRentCents = fixedRentCents,
                allowRoommatesRentSplit = if (ready.isHomeowner) allowRoommatesRentSplit else null,
                rentBill = rentBill,
                currentMonthKey = ready.selectedMonthKey,
                existingExpenses = ready.allExpenses,
                actorId = activeSession.actorId
            )
            _isActionBusy.value = false
            res.onSuccess {
                val rentFormatted = MonthlyLedgerCalculator.formatMoney(fixedRentCents, ready.household.currencySymbol)
                val msg = if (rentIncludesElectricity) {
                    "Rent + Electricity rule saved: Fixed Rent $rentFormatted, remainder goes to Room Electricity."
                } else {
                    "Rent + Electricity auto-split turned off (Fixed Rent $rentFormatted)."
                }
                _snackbarEvents.tryEmit(msg)
            }.onFailure {
                _snackbarEvents.tryEmit(it.localizedMessage ?: "Failed to save Rent + Electricity rule.")
            }
        }
    }

    fun updateAllOpeningBalances(openingBalancesByMemberId: Map<String, Long>) {
        val ready = uiState.value as? HouseholdUiState.Ready ?: return
        if (!ready.isHomeowner) return
        viewModelScope.launch {
            _isActionBusy.value = true
            val res = repository.updateAllOpeningBalances(ready.household, openingBalancesByMemberId)
            _isActionBusy.value = false
            res.onSuccess {
                _snackbarEvents.tryEmit("Last month pending balances updated.")
            }.onFailure {
                _snackbarEvents.tryEmit(it.localizedMessage ?: "Failed to update pending balances.")
            }
        }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            if (activeSession is ActiveSession.Homeowner) {
                repository.updateNotificationsEnabled(activeSession.uid, enabled)
                    .onSuccess {
                        _snackbarEvents.tryEmit(
                            if (enabled) "End-of-month reminders enabled." else "End-of-month reminders paused."
                        )
                    }
            } else {
                roommateSessionStore.setNotificationsEnabled(enabled)
                _snackbarEvents.tryEmit(
                    if (enabled) "End-of-month reminders enabled." else "End-of-month reminders paused."
                )
            }
        }
    }

    fun recordSettlement(transfer: SuggestedTransfer, amountCents: Long, note: String?) {
        val ready = uiState.value as? HouseholdUiState.Ready ?: return
        viewModelScope.launch {
            _isActionBusy.value = true
            val res = repository.recordSettlement(
                household = ready.household,
                fromMemberId = transfer.fromMemberId,
                toMemberId = transfer.toMemberId,
                amountCents = amountCents,
                monthKey = ready.selectedMonthKey,
                note = note,
                actorId = activeSession.actorId
            )
            _isActionBusy.value = false
            res.onSuccess {
                val formatted = MonthlyLedgerCalculator.formatMoney(amountCents, ready.household.currencySymbol)
                _snackbarEvents.tryEmit("Recorded $formatted settlement (${transfer.fromName} -> ${transfer.toName}).")
            }.onFailure {
                _snackbarEvents.tryEmit(it.localizedMessage ?: "Failed to record settlement.")
            }
        }
    }

    fun sendPaymentNudge(transfer: SuggestedTransfer) {
        val ready = uiState.value as? HouseholdUiState.Ready ?: return
        viewModelScope.launch {
            val amt = MonthlyLedgerCalculator.formatMoney(transfer.amountCents, ready.household.currencySymbol)
            val msg = "${ready.summary.monthLabel} pending balance of $amt owed to ${transfer.toName}."
            val res = repository.sendPaymentNudge(
                household = ready.household,
                fromMemberId = ready.currentMemberId,
                toMemberId = transfer.fromMemberId,
                toUid = transfer.fromUid,
                amountCents = transfer.amountCents,
                message = msg,
                actorId = activeSession.actorId
            )
            res.onSuccess {
                _snackbarEvents.tryEmit("Payment reminder sent to ${transfer.fromName}.")
                if (ready.userProfile.notificationsEnabled) {
                    onPostNotification(
                        (transfer.fromMemberId + transfer.amountCents).hashCode(),
                        "Reminder Queued for ${transfer.fromName}",
                        msg,
                        true
                    )
                }
            }.onFailure {
                _snackbarEvents.tryEmit(it.localizedMessage ?: "Failed to send reminder.")
            }
        }
    }

    fun acknowledgeNudge(nudgeId: String) {
        val ready = uiState.value as? HouseholdUiState.Ready ?: return
        viewModelScope.launch {
            repository.acknowledgeNudge(ready.household.id, nudgeId, activeSession.actorId)
        }
    }

    fun deleteExpense(expense: Expense) {
        val ready = uiState.value as? HouseholdUiState.Ready ?: return
        viewModelScope.launch {
            repository.deleteExpense(ready.household.id, expense, activeSession.actorId)
                .onSuccess { _snackbarEvents.tryEmit("Removed '${expense.title}'.") }
                .onFailure { _snackbarEvents.tryEmit(it.localizedMessage ?: "Failed to remove expense.") }
        }
    }

    fun deleteSettlement(settlement: Settlement) {
        val ready = uiState.value as? HouseholdUiState.Ready ?: return
        viewModelScope.launch {
            repository.deleteSettlement(ready.household.id, settlement.id, activeSession.actorId)
                .onSuccess { _snackbarEvents.tryEmit("Settlement removed.") }
                .onFailure { _snackbarEvents.tryEmit(it.localizedMessage ?: "Failed to remove settlement.") }
        }
    }

    fun loadReceiptForExpense(expense: Expense) {
        val ready = uiState.value as? HouseholdUiState.Ready ?: return
        if (!expense.hasReceipt) {
            _receiptViewerState.value = ReceiptViewerState.Loaded(null)
            return
        }
        viewModelScope.launch {
            _receiptViewerState.value = ReceiptViewerState.Loading
            repository.fetchReceiptImage(ready.household.id, expense.id, activeSession.actorId)
                .onSuccess { _receiptViewerState.value = ReceiptViewerState.Loaded(it) }
                .onFailure { _receiptViewerState.value = ReceiptViewerState.Error(it.localizedMessage ?: "Could not load receipt.") }
        }
    }

    fun clearReceiptViewer() {
        _receiptViewerState.value = ReceiptViewerState.Idle
    }

    fun saveRecurringBill(
        title: String,
        category: ExpenseCategory,
        amountCents: Long,
        frequency: BillFrequency,
        dueDayOfMonth: Int,
        paidByMemberId: String,
        splitType: SplitType,
        splits: Map<String, Long>,
        autoPost: Boolean
    ) {
        val ready = uiState.value as? HouseholdUiState.Ready ?: return
        viewModelScope.launch {
            _isActionBusy.value = true
            val res = repository.saveRecurringBill(
                household = ready.household,
                title = title,
                category = category,
                amountCents = amountCents,
                frequency = frequency,
                dueDayOfMonth = dueDayOfMonth,
                paidByMemberId = paidByMemberId,
                splitType = splitType,
                splits = splits,
                autoPost = autoPost,
                actorId = activeSession.actorId
            )
            _isActionBusy.value = false
            res.onSuccess {
                _snackbarEvents.tryEmit("Recurring bill '$title' saved.")
            }.onFailure {
                _snackbarEvents.tryEmit(it.localizedMessage ?: "Failed to save recurring bill.")
            }
        }
    }

    fun updateRecurringBill(
        billId: String,
        title: String,
        category: ExpenseCategory,
        amountCents: Long,
        frequency: BillFrequency,
        dueDayOfMonth: Int,
        paidByMemberId: String,
        splitType: SplitType,
        splits: Map<String, Long>,
        autoPost: Boolean
    ) {
        val ready = uiState.value as? HouseholdUiState.Ready ?: return
        viewModelScope.launch {
            _isActionBusy.value = true
            val res = repository.updateRecurringBill(
                household = ready.household,
                billId = billId,
                title = title,
                category = category,
                amountCents = amountCents,
                frequency = frequency,
                dueDayOfMonth = dueDayOfMonth,
                paidByMemberId = paidByMemberId,
                splitType = splitType,
                splits = splits,
                autoPost = autoPost,
                currentMonthKey = ready.selectedMonthKey,
                existingExpenses = ready.allExpenses,
                actorId = activeSession.actorId
            )
            _isActionBusy.value = false
            res.onSuccess {
                _snackbarEvents.tryEmit("Updated '$title' (${MonthlyLedgerCalculator.formatMoney(amountCents, ready.household.currencySymbol)}).")
            }.onFailure {
                _snackbarEvents.tryEmit(it.localizedMessage ?: "Failed to update bill.")
            }
        }
    }

    fun updateFixedBillsAutoPostDay(dueDayOfMonth: Int) {
        val ready = uiState.value as? HouseholdUiState.Ready ?: return
        val safeDay = dueDayOfMonth.coerceIn(1, 28)
        viewModelScope.launch {
            _isActionBusy.value = true
            val res = repository.updateFixedBillsAutoPostDay(
                household = ready.household,
                bills = ready.recurringBills,
                dueDayOfMonth = safeDay,
                actorId = activeSession.actorId
            )
            _isActionBusy.value = false
            res.onSuccess {
                _snackbarEvents.tryEmit("Fixed bills will auto-add on day $safeDay of every month.")
            }.onFailure {
                _snackbarEvents.tryEmit(it.localizedMessage ?: "Failed to update bill auto-add date.")
            }
        }
    }

    fun restoreDefaultFixedBills() {
        val ready = uiState.value as? HouseholdUiState.Ready ?: return
        viewModelScope.launch {
            _isActionBusy.value = true
            val res = repository.ensureDefaultFixedBills(
                household = ready.household,
                existingBills = ready.recurringBills,
                actorId = activeSession.actorId
            )
            _isActionBusy.value = false
            res.onSuccess { count ->
                if (count > 0) {
                    _snackbarEvents.tryEmit("Added fixed House Rent ($935.00) & Internet ($40.21) bills.")
                } else {
                    _snackbarEvents.tryEmit("House Rent and Internet bills are already set up.")
                }
            }.onFailure {
                _snackbarEvents.tryEmit(it.localizedMessage ?: "Failed to add fixed bills.")
            }
        }
    }

    fun toggleRecurringBill(bill: RecurringBill, active: Boolean) {
        val ready = uiState.value as? HouseholdUiState.Ready ?: return
        viewModelScope.launch {
            repository.toggleRecurringBill(ready.household.id, bill.id, active, activeSession.actorId)
                .onFailure { _snackbarEvents.tryEmit(it.localizedMessage ?: "Failed to update bill.") }
        }
    }

    fun deleteRecurringBill(bill: RecurringBill) {
        val ready = uiState.value as? HouseholdUiState.Ready ?: return
        viewModelScope.launch {
            repository.deleteRecurringBill(ready.household.id, bill.id, activeSession.actorId)
                .onSuccess { _snackbarEvents.tryEmit("Deleted recurring bill '${bill.title}'.") }
                .onFailure { _snackbarEvents.tryEmit(it.localizedMessage ?: "Failed to delete bill.") }
        }
    }

    fun postRecurringBillNow(bill: RecurringBill) {
        val ready = uiState.value as? HouseholdUiState.Ready ?: return
        viewModelScope.launch {
            _isActionBusy.value = true
            val res = repository.postRecurringBillForPeriod(
                household = ready.household,
                bill = bill,
                monthKey = ready.selectedMonthKey,
                periodKey = ready.selectedMonthKey,
                existingExpenses = ready.allExpenses,
                actorId = activeSession.actorId
            )
            _isActionBusy.value = false
            res.onSuccess {
                _snackbarEvents.tryEmit("Posted '${bill.title}' to ${ready.summary.monthLabel}.")
            }.onFailure {
                _snackbarEvents.tryEmit(it.localizedMessage ?: "Failed to post bill.")
            }
        }
    }

    fun buildShareSheetText(): String? {
        val ready = uiState.value as? HouseholdUiState.Ready ?: return null
        return MonthlyLedgerCalculator.buildShareableSheetText(ready.household, ready.summary)
    }

    fun publishAppUpdate(
        latestVersionCode: Int,
        latestVersionName: String,
        minRequiredVersionCode: Int,
        releaseNotes: String,
        updateUrl: String
    ) {
        val ready = uiState.value as? HouseholdUiState.Ready ?: return
        if (!ready.isHouseOwner) {
            _snackbarEvents.tryEmit("Only the homeowner can publish app update popups.")
            return
        }
        viewModelScope.launch {
            _isActionBusy.value = true
            val res = repository.publishAppUpdateConfig(
                householdId = ready.household.id,
                latestVersionCode = latestVersionCode,
                latestVersionName = latestVersionName,
                minRequiredVersionCode = minRequiredVersionCode,
                releaseNotes = releaseNotes,
                updateUrl = updateUrl,
                actorId = activeSession.actorId
            )
            _isActionBusy.value = false
            res.onSuccess {
                _snackbarEvents.tryEmit("Published update popup for v$latestVersionName!")
            }.onFailure {
                _snackbarEvents.tryEmit(it.localizedMessage ?: "Failed to publish app update popup.")
            }
        }
    }

    fun clearAppUpdate() {
        val ready = uiState.value as? HouseholdUiState.Ready ?: return
        if (!ready.isHouseOwner) return
        viewModelScope.launch {
            _isActionBusy.value = true
            val res = repository.clearAppUpdateConfig(ready.household.id, activeSession.actorId)
            _isActionBusy.value = false
            res.onSuccess {
                _snackbarEvents.tryEmit("Cleared active app update popup.")
            }.onFailure {
                _snackbarEvents.tryEmit(it.localizedMessage ?: "Failed to clear update notice.")
            }
        }
    }
}
