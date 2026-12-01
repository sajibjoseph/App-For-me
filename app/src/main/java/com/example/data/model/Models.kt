package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class ExpenseCategory(val label: String, val shortLabel: String) {
    HOUSE_RENT("House Rent", "Rent"),
    ELECTRICITY("Electricity & Utilities", "Electricity"),
    INTERNET("Internet", "Internet"),
    FOOD_GROCERIES("Food & Groceries", "Food"),
    OTHER("Household & Other", "Other");

    companion object {
        fun fromRaw(raw: String?): ExpenseCategory =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: OTHER
    }
}

enum class SplitType(val label: String) {
    EQUAL("Equal"),
    EXACT("Exact $"),
    PERCENT("Percent %");

    companion object {
        fun fromRaw(raw: String?): SplitType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: EQUAL
    }
}

enum class BillFrequency(val label: String) {
    WEEKLY("Weekly"),
    BIWEEKLY("Bi-weekly"),
    MONTHLY("Monthly");

    companion object {
        fun fromRaw(raw: String?): BillFrequency =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: MONTHLY
    }
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val email: String = "",
    val photoUrl: String? = null,
    val householdId: String? = null,
    val notificationsEnabled: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class MemberProfile(
    val name: String = "",
    val avatarColorHex: String = "#059669",
    val openingBalanceCents: Long = 0L,
    val linkedUid: String = ""
)

@Keep
@IgnoreExtraProperties
data class Household(
    @DocumentId val id: String = "",
    val name: String = "",
    val inviteCode: String = "",
    val currencySymbol: String = "$",
    val memberUids: List<String> = emptyList(),
    val members: Map<String, MemberProfile> = emptyMap(),
    val rentIncludesElectricity: Boolean = true,
    val fixedRentCents: Long = 93_500L,
    val allowRoommatesRentSplit: Boolean = true,
    val createdByUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun effectiveFixedRentCents(bills: List<RecurringBill>): Long {
        val rentBill = bills.firstOrNull {
            it.id == "fixed_house_rent" || it.categoryEnum() == ExpenseCategory.HOUSE_RENT
        }
        return rentBill?.amountCents?.takeIf { it > 0L }
            ?: fixedRentCents.takeIf { it > 0L }
            ?: 93_500L
    }

    fun memberList(): List<RoommateEntry> =
        members.entries
            .map { (key, profile) ->
                RoommateEntry(
                    memberId = key,
                    name = profile.name.ifBlank { "Roommate" },
                    avatarColorHex = profile.avatarColorHex.ifBlank { "#059669" },
                    openingBalanceCents = profile.openingBalanceCents,
                    linkedUid = profile.linkedUid
                )
            }
            .sortedBy { it.name.lowercase() }

    fun memberIdForUid(uid: String): String {
        if (members.containsKey(uid)) return uid
        return members.entries.firstOrNull { it.value.linkedUid == uid }?.key ?: uid
    }

    fun memberName(memberId: String): String =
        members[memberId]?.name?.ifBlank { "Roommate" } ?: "Roommate"
}

data class RoommateEntry(
    val memberId: String,
    val name: String,
    val avatarColorHex: String,
    val openingBalanceCents: Long,
    val linkedUid: String
)

@Keep
@IgnoreExtraProperties
data class ExpenseLineItem(
    val name: String = "",
    val amountCents: Long = 0L
)

@Keep
@IgnoreExtraProperties
data class Expense(
    @DocumentId val id: String = "",
    val title: String = "",
    val merchant: String = "",
    val category: String = ExpenseCategory.FOOD_GROCERIES.name,
    val monthKey: String = "",
    val totalCents: Long = 0L,
    val paidByMemberId: String = "",
    val splitType: String = SplitType.EQUAL.name,
    val splits: Map<String, Long> = emptyMap(),
    val note: String? = null,
    val lineItems: List<ExpenseLineItem>? = null,
    val hasReceipt: Boolean = false,
    val receiptDateLabel: String? = null,
    val receiptTimeLabel: String? = null,
    val receiptLocationLabel: String? = null,
    val receiptLatitude: Double? = null,
    val receiptLongitude: Double? = null,
    val recurringBillId: String? = null,
    val billingPeriodKey: String? = null,
    val accessCode: String = "",
    val memberUids: List<String> = emptyList(),
    val createdByUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun categoryEnum(): ExpenseCategory = ExpenseCategory.fromRaw(category)
    fun splitTypeEnum(): SplitType = SplitType.fromRaw(splitType)
}

@Keep
@IgnoreExtraProperties
data class ReceiptImage(
    @DocumentId val id: String = "",
    val expenseId: String = "",
    val imageBase64: String = "",
    val mimeType: String = "image/jpeg",
    val accessCode: String = "",
    val memberUids: List<String> = emptyList(),
    val uploadedByUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Settlement(
    @DocumentId val id: String = "",
    val fromMemberId: String = "",
    val toMemberId: String = "",
    val amountCents: Long = 0L,
    val monthKey: String = "",
    val note: String? = null,
    val accessCode: String = "",
    val memberUids: List<String> = emptyList(),
    val recordedByUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class RecurringBill(
    @DocumentId val id: String = "",
    val title: String = "",
    val category: String = ExpenseCategory.HOUSE_RENT.name,
    val amountCents: Long = 0L,
    val frequency: String = BillFrequency.MONTHLY.name,
    val dueDayOfMonth: Int = 1,
    val paidByMemberId: String = "",
    val splitType: String = SplitType.EQUAL.name,
    val splits: Map<String, Long> = emptyMap(),
    val autoPost: Boolean = false,
    val active: Boolean = true,
    val lastPostedPeriodKey: String? = null,
    val accessCode: String = "",
    val memberUids: List<String> = emptyList(),
    val createdByUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun categoryEnum(): ExpenseCategory = ExpenseCategory.fromRaw(category)
    fun frequencyEnum(): BillFrequency = BillFrequency.fromRaw(frequency)
    fun splitTypeEnum(): SplitType = SplitType.fromRaw(splitType)
}

@Keep
@IgnoreExtraProperties
data class PaymentNudge(
    @DocumentId val id: String = "",
    val fromMemberId: String = "",
    val toMemberId: String = "",
    val toUid: String = "",
    val amountCents: Long = 0L,
    val message: String = "",
    val acknowledged: Boolean = false,
    val accessCode: String = "",
    val memberUids: List<String> = emptyList(),
    val createdByUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AppUpdateConfig(
    @DocumentId val id: String = "",
    val latestVersionCode: Int = 1,
    val latestVersionName: String = "1.0",
    val minRequiredVersionCode: Int = 0,
    val releaseNotes: String = "",
    val updateUrl: String = "",
    val updatedByUid: String = "",
    @ServerTimestamp val updatedAt: Timestamp? = null
)

