package com.example.viewmodel

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.RoommateSession
import com.example.core.RoommateSessionStore
import com.example.core.unwrapFirestoreError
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

sealed interface ActiveSession {
    val actorId: String
    val displayName: String
    val isHomeowner: Boolean

    data class Homeowner(
        val uid: String,
        override val displayName: String,
        val email: String,
        val photoUrl: String?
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
    }
}

sealed interface HouseholdUiState {
    data object Loading : HouseholdUiState
    data class NeedsOnboarding(val userProfile: UserProfile?) : HouseholdUiState
    data class Ready(
        val isHomeowner: Boolean,
        val userProfile: UserProfile,
        val household: Household,
        val currentMemberId: String,
        val selectedMonthKey: String,
        val summary: MonthlySheetSummary,
        val allExpenses: List<Expense>,
        val allSettlements: List<Settlement>,
        val recurringBills: List<RecurringBill>,
        val activeNudges: List<PaymentNudge>
    ) : HouseholdUiState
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
    private val onSyncEndOfMonthReminder: (householdName: String, pendingSummary: String, enabled: Boolean) -> Unit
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
    private val autoPostedKeys = mutableSetOf<String>()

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
            started = SharingStarted.WhileSubscribed(5000L),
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
    ): Flow<HouseholdUiState> = combine(
        repository.observeHousehold(householdId),
        repository.observeExpenses(householdId, currentUid, accessCode),
        repository.observeSettlements(householdId, currentUid, accessCode),
        repository.observeRecurringBills(householdId, currentUid, accessCode),
        repository.observePaymentNudges(householdId, currentUid, accessCode),
        _selectedMonthKey
    ) { values ->
        val household = values[0] as Household?
        @Suppress("UNCHECKED_CAST")
        val expenses = values[1] as List<Expense>
        @Suppress("UNCHECKED_CAST")
        val settlements = values[2] as List<Settlement>
        @Suppress("UNCHECKED_CAST")
        val bills = values[3] as List<RecurringBill>
        @Suppress("UNCHECKED_CAST")
        val nudges = values[4] as List<PaymentNudge>
        val monthKey = values[5] as String

        if (household == null) {
            if (activeSession.isHomeowner) {
                HouseholdUiState.NeedsOnboarding(profile)
            } else {
                HouseholdUiState.Error("This household is no longer available. Ask your homeowner for a fresh code.")
            }
        } else {
            val currentMemberId = fixedMemberId ?: household.memberIdForUid(activeSession.actorId)
            val summary = MonthlyLedgerCalculator.calculateMonthlySheet(
                household = household,
                allExpenses = expenses,
                allSettlements = settlements,
                selectedMonthKey = monthKey
            )
            val activeNudges = nudges
                .filter { !it.acknowledged }
                .sortedByDescending { it.createdAt?.seconds ?: 0L }

            handleSideEffects(
                profile = profile,
                household = household,
                currentMemberId = currentMemberId,
                summary = summary,
                expenses = expenses,
                settlements = settlements,
                bills = bills,
                activeNudges = activeNudges
            )

            HouseholdUiState.Ready(
                isHomeowner = activeSession.isHomeowner,
                userProfile = profile,
                household = household,
                currentMemberId = currentMemberId,
                selectedMonthKey = monthKey,
                summary = summary,
                allExpenses = expenses,
                allSettlements = settlements,
                recurringBills = bills.sortedBy { it.dueDayOfMonth },
                activeNudges = activeNudges
            )
        }
    }

    private fun handleSideEffects(
        profile: UserProfile,
        household: Household,
        currentMemberId: String,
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

        if (activeSession.isHomeowner) {
            viewModelScope.launch {
                repository.syncHouseholdMetadataIfNeeded(household, expenses, settlements, bills, activeNudges)
            }
        }

        // Auto-post due fixed recurring bills (e.g., House Rent $935, Internet $40.21) idempotently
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
                            actorId = activeSession.actorId
                        )
                    }
                }
            }

        // Deliver explicit roommate nudges when sent
        if (profile.notificationsEnabled) {
            activeNudges.forEach { nudge ->
                val isForMe = nudge.toUid == activeSession.actorId || nudge.toMemberId == currentMemberId
                if (isForMe && nudge.createdByUid != activeSession.actorId && notifiedNudgeIds.add(nudge.id)) {
                    val sender = household.memberName(nudge.fromMemberId)
                    val amt = MonthlyLedgerCalculator.formatMoney(nudge.amountCents, household.currencySymbol)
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

    fun selectPreviousMonth() {
        _selectedMonthKey.value = MonthlyLedgerCalculator.shiftMonthKey(_selectedMonthKey.value, -1)
    }

    fun selectNextMonth() {
        _selectedMonthKey.value = MonthlyLedgerCalculator.shiftMonthKey(_selectedMonthKey.value, 1)
    }

    fun selectMonth(monthKey: String) {
        _selectedMonthKey.value = monthKey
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
                _snackbarEvents.tryEmit("Home created! Share your Homeowner Code with roommates—no sign-up needed for them.")
            }.onFailure { err ->
                _snackbarEvents.tryEmit(err.localizedMessage ?: "Failed to create household.")
            }
        }
    }

    fun joinHousehold(code: String) {
        viewModelScope.launch {
            _isActionBusy.value = true
            val result = repository.joinHouseholdByCode(
                rawCode = code,
                joinerName = activeSession.displayName.ifBlank { "Roommate" }
            )
            _isActionBusy.value = false
            result.onSuccess {
                _snackbarEvents.tryEmit("Joined household successfully!")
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
}
