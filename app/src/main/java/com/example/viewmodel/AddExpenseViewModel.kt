package com.example.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.Expense
import com.example.data.model.ExpenseCategory
import com.example.data.model.ExpenseLineItem
import com.example.data.model.Household
import com.example.data.model.RecurringBill
import com.example.data.model.SplitType
import com.example.data.repository.HouseholdRepository
import com.example.domain.MonthlyLedgerCalculator
import com.example.service.ReceiptAiService
import com.example.service.ReceiptMetadata
import com.example.service.ReceiptMetadataExtractor
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

sealed interface AiScanStatus {
    data object Idle : AiScanStatus
    data object Scanning : AiScanStatus
    data class Success(val itemCount: Int) : AiScanStatus
    data class Error(val message: String) : AiScanStatus
}

data class AddExpenseUiState(
    val title: String = "",
    val merchant: String = "",
    val amountInput: String = "",
    val note: String = "",
    val category: ExpenseCategory = ExpenseCategory.FOOD_GROCERIES,
    val monthKey: String = MonthlyLedgerCalculator.currentMonthKey(),
    val paidByMemberId: String = "",
    val splitType: SplitType = SplitType.EQUAL,
    val selectedMemberIds: Set<String> = emptySet(),
    val exactInputs: Map<String, String> = emptyMap(),
    val percentInputs: Map<String, String> = emptyMap(),
    val lineItems: List<ExpenseLineItem> = emptyList(),
    val receiptUri: Uri? = null,
    val receiptBase64: String? = null,
    val metadata: ReceiptMetadata? = null,
    val aiStatus: AiScanStatus = AiScanStatus.Idle,
    val canUseRentElectricitySplit: Boolean = false,
    val splitRentAndElectricity: Boolean = false,
    val fixedRentCents: Long = 93_500L,
    val rentAlreadyLoggedThisMonth: Boolean = false,
    val rentBill: RecurringBill? = null,
    val isSaving: Boolean = false,
    val saveError: String? = null
) {
    val parsedTotalCents: Long?
        get() = MonthlyLedgerCalculator.parseAmountExpressionToCents(amountInput)

    val isExpressionInput: Boolean
        get() = amountInput.contains("+")

    val isRentElectricitySplitApplicable: Boolean
        get() = category == ExpenseCategory.HOUSE_RENT && canUseRentElectricitySplit

    val electricityRemainderCents: Long?
        get() = if (isRentElectricitySplitApplicable && splitRentAndElectricity) {
            parsedTotalCents?.let { it - fixedRentCents }?.takeIf { it > 0L }
        } else {
            null
        }
}

class AddExpenseViewModel(
    private val repository: HouseholdRepository,
    private val actorId: String,
    private val receiptAiService: ReceiptAiService = ReceiptAiService(),
    private val metadataExtractor: ReceiptMetadataExtractor = ReceiptMetadataExtractor()
) : ViewModel() {

    private val _state = MutableStateFlow(AddExpenseUiState())
    val state: StateFlow<AddExpenseUiState> = _state.asStateFlow()

    private var scanJob: Job? = null
    private var metadataJob: Job? = null
    private var aiParsedDate: String? = null
    private var aiParsedTime: String? = null
    private var aiParsedLocation: String? = null

    fun resetForHousehold(
        household: Household,
        currentMemberId: String,
        monthKey: String,
        isHomeowner: Boolean = true,
        recurringBills: List<RecurringBill> = emptyList(),
        existingExpenses: List<Expense> = emptyList(),
        initialCategory: ExpenseCategory = ExpenseCategory.FOOD_GROCERIES
    ) {
        scanJob?.cancel()
        metadataJob?.cancel()
        aiParsedDate = null
        aiParsedTime = null
        aiParsedLocation = null
        val members = household.memberList()
        val memberIds = members.map { it.memberId }.toSet()
        val equalPct = if (members.isNotEmpty()) {
            String.format(Locale.US, "%.1f", 100.0 / members.size)
        } else {
            "100"
        }
        val rentBill = recurringBills.firstOrNull {
            it.id == "fixed_house_rent" || it.categoryEnum() == ExpenseCategory.HOUSE_RENT
        }
        val fixedRent = household.effectiveFixedRentCents(recurringBills)
        val canUseSplit = isHomeowner || household.allowRoommatesRentSplit
        val splitDefault = canUseSplit && household.rentIncludesElectricity
        val rentAlreadyLogged = existingExpenses.any {
            it.monthKey == monthKey && (
                it.categoryEnum() == ExpenseCategory.HOUSE_RENT ||
                    (rentBill != null && it.recurringBillId == rentBill.id)
                )
        }
        val initialTitle = if (initialCategory == ExpenseCategory.HOUSE_RENT && splitDefault) {
            "House Rent + Electricity"
        } else {
            ""
        }

        _state.value = AddExpenseUiState(
            title = initialTitle,
            category = initialCategory,
            monthKey = monthKey,
            paidByMemberId = currentMemberId.ifBlank { members.firstOrNull()?.memberId.orEmpty() },
            selectedMemberIds = memberIds,
            percentInputs = members.associate { it.memberId to equalPct },
            canUseRentElectricitySplit = canUseSplit,
            splitRentAndElectricity = splitDefault,
            fixedRentCents = fixedRent,
            rentAlreadyLoggedThisMonth = rentAlreadyLogged,
            rentBill = rentBill
        )
    }

    fun updateTitle(value: String) = _state.update { it.copy(title = value, saveError = null) }
    fun updateMerchant(value: String) = _state.update { it.copy(merchant = value) }
    fun updateAmountInput(value: String) = _state.update { it.copy(amountInput = value, saveError = null) }
    fun updateNote(value: String) = _state.update { it.copy(note = value) }
    fun updateCategory(category: ExpenseCategory) = _state.update { it.copy(category = category, saveError = null) }
    fun updatePaidBy(memberId: String) = _state.update { it.copy(paidByMemberId = memberId) }
    fun updateSplitType(splitType: SplitType) = _state.update { it.copy(splitType = splitType, saveError = null) }
    fun toggleSplitRentAndElectricity(enabled: Boolean) = _state.update {
        it.copy(splitRentAndElectricity = enabled, saveError = null)
    }

    fun toggleMemberInSplit(memberId: String) {
        _state.update { current ->
            val updated = current.selectedMemberIds.toMutableSet()
            if (memberId in updated && updated.size > 1) {
                updated.remove(memberId)
            } else {
                updated.add(memberId)
            }
            current.copy(selectedMemberIds = updated, saveError = null)
        }
    }

    fun updateExactInput(memberId: String, value: String) {
        _state.update { it.copy(exactInputs = it.exactInputs + (memberId to value), saveError = null) }
    }

    fun updatePercentInput(memberId: String, value: String) {
        _state.update { it.copy(percentInputs = it.percentInputs + (memberId to value), saveError = null) }
    }

    fun clearReceipt() {
        scanJob?.cancel()
        metadataJob?.cancel()
        aiParsedDate = null
        aiParsedTime = null
        aiParsedLocation = null
        _state.update {
            it.copy(
                receiptUri = null,
                receiptBase64 = null,
                metadata = null,
                aiStatus = AiScanStatus.Idle
            )
        }
    }

    fun onReceiptImageSelected(context: Context, uri: Uri) {
        val appContext = context.applicationContext
        scanJob?.cancel()
        metadataJob?.cancel()
        aiParsedDate = null
        aiParsedTime = null
        aiParsedLocation = null
        _state.update {
            it.copy(
                receiptUri = uri,
                receiptBase64 = null,
                aiStatus = AiScanStatus.Scanning,
                saveError = null
            )
        }

        // 1. Run EXIF + location metadata completely in parallel (NEVER blocks OCR!)
        metadataJob = viewModelScope.launch {
            val metadata = metadataExtractor.extractInBackground(appContext, uri)
            _state.update { current ->
                if (current.receiptUri != uri) return@update current
                val mergedDate = if (metadata.dateFromExif) {
                    metadata.dateLabel
                } else {
                    aiParsedDate ?: metadata.dateLabel
                }
                val mergedTime = if (metadata.dateFromExif) {
                    metadata.timeLabel
                } else {
                    aiParsedTime ?: metadata.timeLabel
                }
                val mergedLocation = metadata.locationLabel ?: aiParsedLocation ?: current.metadata?.locationLabel
                current.copy(
                    metadata = metadata.copy(
                        dateLabel = mergedDate,
                        timeLabel = mergedTime,
                        locationLabel = mergedLocation
                    )
                )
            }
        }

        // 2. Decode bitmap and immediately fire AI OCR + archive JPEG compression in parallel
        scanJob = viewModelScope.launch {
            val bitmap = receiptAiService.loadBitmapFromUri(appContext, uri)
            if (bitmap == null) {
                _state.update {
                    it.copy(aiStatus = AiScanStatus.Error("Unable to read selected image. Please try another photo."))
                }
                return@launch
            }

            // Compress archive image in background so it never delays OCR results
            launch {
                val base64 = receiptAiService.compressReceiptForFirestore(bitmap)
                _state.update { current ->
                    if (current.receiptUri != uri) current else current.copy(receiptBase64 = base64)
                }
            }

            val aiResult = receiptAiService.analyzeReceipt(bitmap)
            aiResult.onSuccess { parsed ->
                aiParsedDate = parsed.purchaseDate
                aiParsedTime = parsed.purchaseTime
                aiParsedLocation = parsed.storeLocation
                _state.update { current ->
                    if (current.receiptUri != uri) return@update current
                    val existingMeta = current.metadata
                    val updatedMeta = if (existingMeta != null) {
                        val dateLabel = if (existingMeta.dateFromExif) {
                            existingMeta.dateLabel
                        } else {
                            parsed.purchaseDate ?: existingMeta.dateLabel
                        }
                        val timeLabel = if (existingMeta.dateFromExif) {
                            existingMeta.timeLabel
                        } else {
                            parsed.purchaseTime ?: existingMeta.timeLabel
                        }
                        existingMeta.copy(
                            dateLabel = dateLabel,
                            timeLabel = timeLabel,
                            locationLabel = existingMeta.locationLabel ?: parsed.storeLocation
                        )
                    } else if (
                        !parsed.purchaseDate.isNullOrBlank() ||
                        !parsed.purchaseTime.isNullOrBlank() ||
                        !parsed.storeLocation.isNullOrBlank()
                    ) {
                        ReceiptMetadata(
                            dateLabel = parsed.purchaseDate.orEmpty(),
                            timeLabel = parsed.purchaseTime.orEmpty(),
                            locationLabel = parsed.storeLocation,
                            latitude = null,
                            longitude = null,
                            locationPermissionGranted = metadataExtractor.hasForegroundLocationPermission(appContext),
                            dateFromExif = false
                        )
                    } else {
                        null
                    }
                    val formattedAmount = if (parsed.totalCents > 0L) {
                        String.format(Locale.US, "%.2f", parsed.totalCents / 100.0)
                    } else {
                        current.amountInput
                    }
                    current.copy(
                        metadata = updatedMeta,
                        title = parsed.title.ifBlank { current.title },
                        merchant = parsed.merchant.ifBlank { current.merchant },
                        amountInput = formattedAmount,
                        category = parsed.category,
                        lineItems = parsed.lineItems,
                        aiStatus = AiScanStatus.Success(parsed.lineItems.size)
                    )
                }
            }.onFailure { err ->
                _state.update { current ->
                    if (current.receiptUri != uri) return@update current
                    current.copy(
                        aiStatus = AiScanStatus.Error(
                            err.localizedMessage ?: "AI scan couldn't read receipt. You can enter the total manually."
                        )
                    )
                }
            }
        }
    }

    fun refreshBackgroundMetadata(context: Context) {
        val uri = _state.value.receiptUri ?: return
        val appContext = context.applicationContext
        viewModelScope.launch {
            val meta = metadataExtractor.extractInBackground(appContext, uri)
            _state.update { current ->
                if (current.receiptUri != uri) return@update current
                val mergedDate = if (meta.dateFromExif) meta.dateLabel else (aiParsedDate ?: meta.dateLabel)
                val mergedTime = if (meta.dateFromExif) meta.timeLabel else (aiParsedTime ?: meta.timeLabel)
                val mergedLocation = meta.locationLabel ?: aiParsedLocation ?: current.metadata?.locationLabel
                current.copy(
                    metadata = meta.copy(
                        dateLabel = mergedDate,
                        timeLabel = mergedTime,
                        locationLabel = mergedLocation
                    )
                )
            }
        }
    }

    fun computeValidatedSplits(): Pair<Map<String, Long>?, String?> {
        val s = _state.value
        val totalCents = s.parsedTotalCents ?: return null to "Enter a valid amount (e.g. 42.89 or 6+6.5)."
        val members = s.selectedMemberIds.toList()
        if (members.isEmpty()) return null to "Select at least one roommate."

        return when (s.splitType) {
            SplitType.EQUAL -> {
                MonthlyLedgerCalculator.computeEqualSplits(totalCents, members) to null
            }
            SplitType.EXACT -> {
                val map = linkedMapOf<String, Long>()
                var sum = 0L
                for (id in members) {
                    val raw = s.exactInputs[id]?.trim().orEmpty()
                    val cents = if (raw.isEmpty()) 0L else ((raw.toDoubleOrNull() ?: -1.0) * 100.0).roundToLong()
                    if (cents < 0L) return null to "Enter valid exact dollar amounts."
                    map[id] = cents
                    sum += cents
                }
                val diff = totalCents - sum
                if (diff != 0L) {
                    val hint = MonthlyLedgerCalculator.formatMoney(abs(diff))
                    val dir = if (diff > 0) "remaining to assign" else "over the total"
                    null to "Exact amounts off by $hint ($dir)."
                } else {
                    map to null
                }
            }
            SplitType.PERCENT -> {
                val pcts = linkedMapOf<String, Double>()
                var pctSum = 0.0
                for (id in members) {
                    val raw = s.percentInputs[id]?.trim().orEmpty()
                    val pct = if (raw.isEmpty()) 0.0 else (raw.toDoubleOrNull() ?: -1.0)
                    if (pct < 0.0) return null to "Enter valid percentages."
                    pcts[id] = pct
                    pctSum += pct
                }
                if (abs(pctSum - 100.0) > 0.5) {
                    null to String.format(Locale.US, "Percentages sum to %.1f%% (must equal 100%%).", pctSum)
                } else {
                    MonthlyLedgerCalculator.computePercentSplits(totalCents, pcts) to null
                }
            }
        }
    }

    private fun computeSubSplitsForAmount(
        targetCents: Long,
        totalCents: Long,
        totalSplits: Map<String, Long>,
        state: AddExpenseUiState
    ): Map<String, Long> {
        val members = state.selectedMemberIds.toList()
        return when (state.splitType) {
            SplitType.EQUAL -> MonthlyLedgerCalculator.computeEqualSplits(targetCents, members)
            SplitType.PERCENT -> {
                val pcts = members.associateWith { id ->
                    state.percentInputs[id]?.trim()?.toDoubleOrNull() ?: 0.0
                }
                MonthlyLedgerCalculator.computePercentSplits(targetCents, pcts)
            }
            SplitType.EXACT -> {
                if (totalCents <= 0L) {
                    MonthlyLedgerCalculator.computeEqualSplits(targetCents, members)
                } else {
                    val pcts = members.associateWith { id ->
                        ((totalSplits[id] ?: 0L).toDouble() / totalCents.toDouble()) * 100.0
                    }
                    MonthlyLedgerCalculator.computePercentSplits(targetCents, pcts)
                }
            }
        }
    }

    fun saveExpense(household: Household, onSaved: (String) -> Unit) {
        val s = _state.value
        val totalCents = s.parsedTotalCents
        if (totalCents == null || totalCents <= 0L) {
            _state.update { it.copy(saveError = "Enter a valid expense amount.") }
            return
        }
        val title = s.title.trim().ifBlank { s.merchant.trim().ifBlank { s.category.label } }
        val (splits, splitErr) = computeValidatedSplits()
        if (splits == null || splitErr != null) {
            _state.update { it.copy(saveError = splitErr ?: "Check split amounts.") }
            return
        }

        val combinedNote = buildList {
            if (s.isExpressionInput) add(s.amountInput.trim())
            if (s.note.isNotBlank()) add(s.note.trim())
        }.joinToString(" · ").takeIf { it.isNotBlank() }

        val sym = household.currencySymbol
        val monthLabel = MonthlyLedgerCalculator.formatMonthLabel(s.monthKey)
        val shouldSplitRentAndElec = s.isRentElectricitySplitApplicable &&
            s.splitRentAndElectricity &&
            totalCents > s.fixedRentCents

        viewModelScope.launch {
            _state.update { it.copy(isSaving = true, saveError = null) }
            if (shouldSplitRentAndElec) {
                val elecCents = totalCents - s.fixedRentCents
                val rentSplits = computeSubSplitsForAmount(s.fixedRentCents, totalCents, splits, s)
                val elecSplits = computeSubSplitsForAmount(elecCents, totalCents, splits, s)
                val result = repository.saveCombinedRentAndElectricity(
                    household = household,
                    merchant = s.merchant.trim(),
                    monthKey = s.monthKey,
                    totalCents = totalCents,
                    fixedRentCents = s.fixedRentCents,
                    paidByMemberId = s.paidByMemberId,
                    splitType = s.splitType,
                    rentSplits = rentSplits,
                    electricitySplits = elecSplits,
                    note = combinedNote,
                    receiptBase64 = s.receiptBase64,
                    receiptDateLabel = s.metadata?.dateLabel,
                    receiptTimeLabel = s.metadata?.timeLabel,
                    receiptLocationLabel = s.metadata?.locationLabel,
                    receiptLatitude = s.metadata?.latitude,
                    receiptLongitude = s.metadata?.longitude,
                    rentBill = s.rentBill,
                    rentAlreadyLoggedThisMonth = s.rentAlreadyLoggedThisMonth,
                    actorId = actorId
                )
                _state.update { it.copy(isSaving = false) }
                result.onSuccess { saved ->
                    val rentStr = MonthlyLedgerCalculator.formatMoney(saved.rentCents, sym)
                    val elecStr = MonthlyLedgerCalculator.formatMoney(saved.electricityCents, sym)
                    val msg = if (saved.rentAdded) {
                        "Saved House Rent ($rentStr) + Room Electricity ($elecStr) to $monthLabel."
                    } else {
                        "House Rent ($rentStr) already logged — added Room Electricity ($elecStr) to $monthLabel."
                    }
                    onSaved(msg)
                }.onFailure { err ->
                    _state.update { it.copy(saveError = err.localizedMessage ?: "Failed to save Rent + Electricity.") }
                }
            } else {
                val result = repository.saveExpenseWithReceipt(
                    household = household,
                    title = title,
                    merchant = s.merchant.trim(),
                    category = s.category,
                    monthKey = s.monthKey,
                    totalCents = totalCents,
                    paidByMemberId = s.paidByMemberId,
                    splitType = s.splitType,
                    splits = splits,
                    note = combinedNote,
                    lineItems = s.lineItems.takeIf { it.isNotEmpty() },
                    receiptBase64 = s.receiptBase64,
                    receiptDateLabel = s.metadata?.dateLabel,
                    receiptTimeLabel = s.metadata?.timeLabel,
                    receiptLocationLabel = s.metadata?.locationLabel,
                    receiptLatitude = s.metadata?.latitude,
                    receiptLongitude = s.metadata?.longitude,
                    actorId = actorId
                )
                _state.update { it.copy(isSaving = false) }
                result.onSuccess {
                    onSaved("Expense saved to $monthLabel ledger.")
                }.onFailure { err ->
                    _state.update { it.copy(saveError = err.localizedMessage ?: "Failed to save expense.") }
                }
            }
        }
    }
}
