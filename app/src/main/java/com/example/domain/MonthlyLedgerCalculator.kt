package com.example.domain

import com.example.data.model.Expense
import com.example.data.model.ExpenseCategory
import com.example.data.model.Household
import com.example.data.model.RoommateEntry
import com.example.data.model.Settlement
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

data class MemberSheetRow(
    val memberId: String,
    val name: String,
    val avatarColorHex: String,
    val linkedUid: String,
    val spentCents: Long,
    val shareCents: Long,
    val lastMonthBalanceCents: Long,
    val settledOutCents: Long,
    val settledInCents: Long,
    /**
     * Matches the roommate sheet convention:
     * Positive = roommate still owes money this month.
     * Negative = roommate is owed money (credit) this month.
     */
    val thisMonthPendingCents: Long
)

data class SuggestedTransfer(
    val fromMemberId: String,
    val fromName: String,
    val toMemberId: String,
    val toName: String,
    val toUid: String,
    val fromUid: String,
    val amountCents: Long
)

data class MonthlySheetSummary(
    val monthKey: String,
    val monthLabel: String,
    val totalCents: Long,
    val perPersonAverageCents: Long,
    val categoryTotals: Map<ExpenseCategory, Long>,
    val memberRows: List<MemberSheetRow>,
    val totalLastMonthBalanceCents: Long,
    val totalPendingCheckCents: Long,
    val suggestedTransfers: List<SuggestedTransfer>,
    val monthExpenses: List<Expense>,
    val monthSettlements: List<Settlement>
)

object MonthlyLedgerCalculator {

    fun currentMonthKey(): String {
        val cal = Calendar.getInstance()
        val year = cal.get(Calendar.YEAR)
        val month = cal.get(Calendar.MONTH) + 1
        return String.format(Locale.US, "%04d-%02d", year, month)
    }

    fun shiftMonthKey(monthKey: String, deltaMonths: Int): String {
        val parts = monthKey.split("-")
        val year = parts.getOrNull(0)?.toIntOrNull() ?: Calendar.getInstance().get(Calendar.YEAR)
        val month = (parts.getOrNull(1)?.toIntOrNull() ?: (Calendar.getInstance().get(Calendar.MONTH) + 1)) - 1
        val cal = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month)
            add(Calendar.MONTH, deltaMonths)
        }
        return String.format(Locale.US, "%04d-%02d", cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1)
    }

    fun formatMonthLabel(monthKey: String): String {
        val parts = monthKey.split("-")
        val year = parts.getOrNull(0)?.toIntOrNull() ?: return monthKey
        val month = (parts.getOrNull(1)?.toIntOrNull() ?: 1) - 1
        val cal = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month)
        }
        return SimpleDateFormat("MMM yyyy", Locale.US).format(cal.time)
    }

    fun formatMoney(cents: Long, symbol: String = "$", signed: Boolean = false): String {
        val absDollars = abs(cents) / 100.0
        val nf = NumberFormat.getNumberInstance(Locale.US).apply {
            minimumFractionDigits = 2
            maximumFractionDigits = 2
        }
        val formatted = "$symbol${nf.format(absDollars)}"
        return when {
            cents < 0 -> "-$formatted"
            signed && cents > 0 -> "+$formatted"
            else -> formatted
        }
    }

    /**
     * Supports plain decimals ("42.89") and inline addition ("6+6.5" -> 1250 cents)
     * matching the roommate spreadsheet habit.
     */
    fun parseAmountExpressionToCents(raw: String): Long? {
        val cleaned = raw.replace("$", "").replace(",", "").trim()
        if (cleaned.isBlank()) return null
        val terms = cleaned.split("+").map { it.trim() }.filter { it.isNotEmpty() }
        if (terms.isEmpty()) return null
        var sum = 0.0
        for (term in terms) {
            val value = term.toDoubleOrNull() ?: return null
            if (value < 0.0) return null
            sum += value
        }
        val cents = (sum * 100.0).roundToLong()
        return if (cents > 0L && cents <= 100_000_000L) cents else null
    }

    fun computeEqualSplits(totalCents: Long, memberIds: List<String>): Map<String, Long> {
        if (memberIds.isEmpty() || totalCents <= 0L) return emptyMap()
        val count = memberIds.size.toLong()
        val base = totalCents / count
        var remainder = (totalCents % count).toInt()
        val result = LinkedHashMap<String, Long>()
        for (id in memberIds) {
            val extra = if (remainder > 0) {
                remainder -= 1
                1L
            } else {
                0L
            }
            result[id] = base + extra
        }
        return result
    }

    fun computePercentSplits(totalCents: Long, percentages: Map<String, Double>): Map<String, Long> {
        if (percentages.isEmpty() || totalCents <= 0L) return emptyMap()
        val entries = percentages.entries.filter { it.value > 0.0 }
        if (entries.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, Long>()
        var allocated = 0L
        entries.forEachIndexed { index, (memberId, pct) ->
            val share = if (index == entries.lastIndex) {
                (totalCents - allocated).coerceAtLeast(0L)
            } else {
                ((totalCents * pct) / 100.0).roundToLong()
            }
            allocated += share
            result[memberId] = share
        }
        return result
    }

    fun calculateMonthlySheet(
        household: Household,
        allExpenses: List<Expense>,
        allSettlements: List<Settlement>,
        selectedMonthKey: String
    ): MonthlySheetSummary {
        val members: List<RoommateEntry> = household.memberList()
        val monthExpenses = allExpenses
            .filter { it.monthKey == selectedMonthKey }
            .sortedByDescending { it.createdAt?.seconds ?: 0L }
        val monthSettlements = allSettlements
            .filter { it.monthKey == selectedMonthKey }
            .sortedByDescending { it.createdAt?.seconds ?: 0L }

        val priorExpenses = allExpenses.filter { it.monthKey.isNotBlank() && it.monthKey < selectedMonthKey }
        val priorSettlements = allSettlements.filter { it.monthKey.isNotBlank() && it.monthKey < selectedMonthKey }

        val totalCents = monthExpenses.sumOf { it.totalCents }
        val perPersonAverageCents = if (members.isNotEmpty()) {
            (totalCents.toDouble() / members.size.toDouble()).roundToLong()
        } else {
            0L
        }

        val categoryTotals = ExpenseCategory.entries.associateWith { cat ->
            monthExpenses.filter { it.categoryEnum() == cat }.sumOf { it.totalCents }
        }

        val memberRows = members.map { member ->
            val id = member.memberId

            // Prior months net balance (+ means owes, - means owed)
            val priorSpent = priorExpenses.filter { it.paidByMemberId == id }.sumOf { it.totalCents }
            val priorShare = priorExpenses.sumOf { it.splits[id] ?: 0L }
            val priorSettledOut = priorSettlements.filter { it.fromMemberId == id }.sumOf { it.amountCents }
            val priorSettledIn = priorSettlements.filter { it.toMemberId == id }.sumOf { it.amountCents }
            val lastMonthBalanceCents = member.openingBalanceCents + priorShare - priorSpent - priorSettledOut + priorSettledIn

            // Selected month activity
            val spentCents = monthExpenses.filter { it.paidByMemberId == id }.sumOf { it.totalCents }
            val shareCents = monthExpenses.sumOf { it.splits[id] ?: 0L }
            val settledOutCents = monthSettlements.filter { it.fromMemberId == id }.sumOf { it.amountCents }
            val settledInCents = monthSettlements.filter { it.toMemberId == id }.sumOf { it.amountCents }

            // Positive = roommate owes money; Negative = roommate is owed money (matches sheet!)
            val thisMonthPendingCents = lastMonthBalanceCents + shareCents - spentCents - settledOutCents + settledInCents

            MemberSheetRow(
                memberId = id,
                name = member.name,
                avatarColorHex = member.avatarColorHex,
                linkedUid = member.linkedUid,
                spentCents = spentCents,
                shareCents = shareCents,
                lastMonthBalanceCents = lastMonthBalanceCents,
                settledOutCents = settledOutCents,
                settledInCents = settledInCents,
                thisMonthPendingCents = thisMonthPendingCents
            )
        }

        val suggestedTransfers = simplifyDebts(memberRows)

        return MonthlySheetSummary(
            monthKey = selectedMonthKey,
            monthLabel = formatMonthLabel(selectedMonthKey),
            totalCents = totalCents,
            perPersonAverageCents = perPersonAverageCents,
            categoryTotals = categoryTotals,
            memberRows = memberRows,
            totalLastMonthBalanceCents = memberRows.sumOf { it.lastMonthBalanceCents },
            totalPendingCheckCents = memberRows.sumOf { it.thisMonthPendingCents },
            suggestedTransfers = suggestedTransfers,
            monthExpenses = monthExpenses,
            monthSettlements = monthSettlements
        )
    }

    /**
     * Minimum-cash-flow greedy debt simplification.
     * In MemberSheetRow: positive pending = debtor (owes), negative pending = creditor (is owed).
     */
    fun simplifyDebts(rows: List<MemberSheetRow>): List<SuggestedTransfer> {
        data class MutableBalance(val row: MemberSheetRow, var remainingCents: Long)

        val debtors = rows
            .filter { it.thisMonthPendingCents > 0L }
            .map { MutableBalance(it, it.thisMonthPendingCents) }
            .sortedByDescending { it.remainingCents }
            .toMutableList()

        val creditors = rows
            .filter { it.thisMonthPendingCents < 0L }
            .map { MutableBalance(it, -it.thisMonthPendingCents) }
            .sortedByDescending { it.remainingCents }
            .toMutableList()

        val transfers = mutableListOf<SuggestedTransfer>()
        var i = 0
        var j = 0
        while (i < debtors.size && j < creditors.size) {
            val debtor = debtors[i]
            val creditor = creditors[j]
            val transferAmount = minOf(debtor.remainingCents, creditor.remainingCents)
            if (transferAmount > 0L) {
                transfers += SuggestedTransfer(
                    fromMemberId = debtor.row.memberId,
                    fromName = debtor.row.name,
                    toMemberId = creditor.row.memberId,
                    toName = creditor.row.name,
                    toUid = creditor.row.linkedUid,
                    fromUid = debtor.row.linkedUid,
                    amountCents = transferAmount
                )
            }
            debtor.remainingCents -= transferAmount
            creditor.remainingCents -= transferAmount
            if (debtor.remainingCents == 0L) i++
            if (creditor.remainingCents == 0L) j++
        }
        return transfers
    }

    fun buildShareableSheetText(household: Household, summary: MonthlySheetSummary): String {
        val sym = household.currencySymbol
        val sb = StringBuilder()
        sb.appendLine("${household.name} — ${summary.monthLabel} Ledger")
        sb.appendLine("================================")
        ExpenseCategory.entries.forEach { cat ->
            val amt = summary.categoryTotals[cat] ?: 0L
            if (amt > 0L) {
                sb.appendLine("${cat.label}: ${formatMoney(amt, sym)}")
            }
        }
        sb.appendLine("--------------------------------")
        sb.appendLine("Total: ${formatMoney(summary.totalCents, sym)}")
        sb.appendLine("Per Person: ${formatMoney(summary.perPersonAverageCents, sym)}")
        sb.appendLine()
        sb.appendLine("Roommate | Spent | Last Mo. | Pending")
        summary.memberRows.forEach { row ->
            sb.appendLine(
                "${row.name} | ${formatMoney(row.spentCents, sym)} | ${formatMoney(row.lastMonthBalanceCents, sym)} | ${formatMoney(row.thisMonthPendingCents, sym)}"
            )
        }
        if (summary.suggestedTransfers.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("Suggested Settlements:")
            summary.suggestedTransfers.forEach { t ->
                sb.appendLine("- ${t.fromName} pays ${t.toName}: ${formatMoney(t.amountCents, sym)}")
            }
        } else {
            sb.appendLine()
            sb.appendLine("All settled up!")
        }
        return sb.toString().trim()
    }
}
