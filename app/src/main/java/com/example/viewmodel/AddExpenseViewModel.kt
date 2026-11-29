package com.example.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.ExpenseCategory
import com.example.data.model.ExpenseLineItem
import com.example.data.model.Household
import com.example.data.model.SplitType
import com.example.data.repository.HouseholdRepository
import com.example.domain.MonthlyLedgerCalculator
import com.example.service.ReceiptAiService
import com.example.service.ReceiptMetadata
import com.example.service.ReceiptMetadataExtractor
import kotlinx.coroutines.async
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
    val isSaving: Boolean = false,
    val saveError: String? = null
) {
    val parsedTotalCents: Long?
        get() = MonthlyLedgerCalculator.parseAmountExpressionToCents(amountInput)

    val isExpressionInput: Boolean
        get() = amountInput.contains("+")
}

class AddExpenseViewModel(
    private val repository: HouseholdRepository,
    private val actorId: String,
    private val receiptAiService: ReceiptAiService = ReceiptAiService(),
    private val metadataExtractor: ReceiptMetadataExtractor = ReceiptMetadataExtractor()
) : ViewModel() {

    private val _state = MutableStateFlow(AddExpenseUiState())
    val state: StateFlow<AddExpenseUiState> = _state.asStateFlow()

    fun resetForHousehold(household: Household, currentMemberId: String, monthKey: String) {
        val members = household.memberList()
        val memberIds = members.map { it.memberId }.toSet()
        val equalPct = if (members.isNotEmpty()) {
            String.format(Locale.US, "%.1f", 100.0 / members.size)
        } else {
            "100"
        }
        _state.value = AddExpenseUiState(
            monthKey = monthKey,
            paidByMemberId = currentMemberId.ifBlank { members.firstOrNull()?.memberId.orEmpty() },
            selectedMemberIds = memberIds,
            percentInputs = members.associate { it.memberId to equalPct }
        )
    }

    fun updateTitle(value: String) = _state.update { it.copy(title = value, saveError = null) }
    fun updateMerchant(value: String) = _state.update { it.copy(merchant = value) }
    fun updateAmountInput(value: String) = _state.update { it.copy(amountInput = value, saveError = null) }
    fun updateNote(value: String) = _state.update { it.copy(note = value) }
    fun updateCategory(category: ExpenseCategory) = _state.update { it.copy(category = category) }
    fun updatePaidBy(memberId: String) = _state.update { it.copy(paidByMemberId = memberId) }
    fun updateSplitType(splitType: SplitType) = _state.update { it.copy(splitType = splitType, saveError = null) }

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
        _state.update {
            it.copy(
                receiptUri = uri,
                aiStatus = AiScanStatus.Scanning,
                saveError = null
            )
        }
        viewModelScope.launch {
            val metadataDeferred = async {
                metadataExtractor.extractInBackground(appContext, uri)
            }
            val bitmapDeferred = async {
                receiptAiService.loadBitmapFromUri(appContext, uri)
            }

            val metadata = metadataDeferred.await()
            _state.update { it.copy(metadata = metadata) }

            val bitmap = bitmapDeferred.await()
            if (bitmap == null) {
                _state.update {
                    it.copy(aiStatus = AiScanStatus.Error("Unable to read selected image. Please try another photo."))
                }
                return@launch
            }

            val compressDeferred = async { receiptAiService.compressReceiptForFirestore(bitmap) }
            val aiDeferred = async { receiptAiService.analyzeReceipt(bitmap) }

            val base64 = compressDeferred.await()
            val aiResult = aiDeferred.await()

            aiResult.onSuccess { parsed ->
                _state.update { current ->
                    val resolvedLocation = current.metadata?.locationLabel ?: parsed.storeLocation
                    val resolvedDate = current.metadata?.dateLabel ?: parsed.purchaseDate ?: ""
                    val updatedMeta = current.metadata?.copy(
                        locationLabel = resolvedLocation,
                        dateLabel = resolvedDate.ifBlank { current.metadata.dateLabel }
                    )
                    val formattedAmount = if (parsed.totalCents > 0L) {
                        String.format(Locale.US, "%.2f", parsed.totalCents / 100.0)
                    } else {
                        current.amountInput
                    }
                    current.copy(
                        receiptBase64 = base64,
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
                    current.copy(
                        receiptBase64 = base64,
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
            _state.update { it.copy(metadata = meta) }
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

    fun saveExpense(household: Household, onSaved: () -> Unit) {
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

        viewModelScope.launch {
            _state.update { it.copy(isSaving = true, saveError = null) }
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
                onSaved()
            }.onFailure { err ->
                _state.update { it.copy(saveError = err.localizedMessage ?: "Failed to save expense.") }
            }
        }
    }
}
