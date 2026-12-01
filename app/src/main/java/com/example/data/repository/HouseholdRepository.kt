package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.core.OperationType
import com.example.core.RoommateSession
import com.example.core.handleFirestoreError
import com.example.core.unwrapFirestoreError
import com.example.data.model.AppUpdateConfig
import com.example.data.model.BillFrequency
import com.example.data.model.Expense
import com.example.data.model.ExpenseCategory
import com.example.data.model.ExpenseLineItem
import com.example.data.model.Household
import com.example.data.model.PaymentNudge
import com.example.data.model.ReceiptImage
import com.example.data.model.RecurringBill
import com.example.data.model.Settlement
import com.example.data.model.SplitType
import com.example.data.model.UserProfile
import com.example.domain.MonthlyLedgerCalculator
import com.example.service.NotificationHelper
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.security.SecureRandom
import java.util.UUID

data class CombinedRentSaveResult(
    val rentAdded: Boolean,
    val rentCents: Long,
    val electricityCents: Long
)

class HouseholdRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireHomeownerUid(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("Please sign in with Google or Email to continue.")

    private fun resolveActorId(@Suppress("UNUSED_PARAMETER") actorId: String?): String =
        requireHomeownerUid()

    // --- HOMEOWNER USER PROFILE ---

    fun observeUserProfile(userId: String): Flow<UserProfile?> =
        db.collection("users").document(userId)
            .snapshots()
            .map { snapshot ->
                if (snapshot.exists()) {
                    snapshot.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                } else {
                    null
                }
            }
            .catch { error ->
                val unwrapped = unwrapFirestoreError(error) ?: throw error
                if (auth.currentUser?.uid == userId) {
                    handleFirestoreError(unwrapped, OperationType.GET, "users/$userId")
                }
                throw error
            }

    suspend fun ensureUserProfile(
        userId: String,
        displayName: String,
        email: String,
        photoUrl: String?
    ): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireHomeownerUid()
            check(uid == userId) { "Signed-in user mismatch." }
            val ref = db.collection("users").document(uid)
            val existing = ref.get().await()
            val safeName = displayName.trim().ifBlank { "Homeowner" }.take(80)
            val safeEmail = email.trim().take(160)
            if (!existing.exists()) {
                val payload = mapOf<String, Any?>(
                    "userId" to uid,
                    "displayName" to safeName,
                    "email" to safeEmail,
                    "photoUrl" to photoUrl?.take(500),
                    "notificationsEnabled" to true,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                ref.set(payload).await()
            } else {
                val update = mapOf<String, Any?>(
                    "displayName" to safeName,
                    "email" to safeEmail,
                    "photoUrl" to photoUrl?.take(500),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                ref.update(update).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun clearUserHouseholdId(userId: String): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireHomeownerUid()
            check(uid == userId) { "Signed-in user mismatch." }
            db.collection("users").document(uid).update(
                mapOf(
                    "householdId" to null,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun updateNotificationsEnabled(userId: String, enabled: Boolean): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireHomeownerUid()
            check(uid == userId)
            db.collection("users").document(uid).update(
                mapOf(
                    "notificationsEnabled" to enabled,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // --- HOUSEHOLD CREATION (HOMEOWNER) & CODE JOIN (ROOMMATE / NO SIGNUP) ---

    suspend fun createHousehold(
        householdName: String,
        creatorName: String,
        initialRoommates: List<String>,
        currencySymbol: String = "$"
    ): Result<String> {
        var path = "households"
        return try {
            val uid = requireHomeownerUid()
            val cleanName = householdName.trim().take(60)
            require(cleanName.isNotEmpty()) { "Household name is required." }

            val hhRef = db.collection("households").document()
            path = hhRef.path
            val homeownerCode = generateHomeownerCode()
            val codeRef = db.collection("inviteCodes").document(homeownerCode)

            val palette = listOf("#059669", "#0284C7", "#7C3AED", "#D97706", "#0D9488", "#DC2626")
            val membersMap = linkedMapOf<String, Map<String, Any>>()
            membersMap[uid] = mapOf(
                "name" to creatorName.trim().ifBlank { "Homeowner" }.take(60),
                "avatarColorHex" to palette[0],
                "openingBalanceCents" to 0L,
                "linkedUid" to uid
            )
            initialRoommates
                .map { it.trim().take(60) }
                .filter { it.isNotBlank() }
                .take(10)
                .forEachIndexed { idx, roommateName ->
                    val slotId = "rm_${idx + 1}_${UUID.randomUUID().toString().take(6)}"
                    membersMap[slotId] = mapOf(
                        "name" to roommateName,
                        "avatarColorHex" to palette[(idx + 1) % palette.size],
                        "openingBalanceCents" to 0L,
                        "linkedUid" to ""
                    )
                }

            val batch = db.batch()
            batch.set(
                hhRef,
                mapOf(
                    "name" to cleanName,
                    "inviteCode" to homeownerCode,
                    "currencySymbol" to currencySymbol.trim().ifBlank { "$" }.take(4),
                    "memberUids" to listOf(uid),
                    "members" to membersMap,
                    "rentIncludesElectricity" to true,
                    "fixedRentCents" to 93_500L,
                    "allowRoommatesRentSplit" to true,
                    "createdByUid" to uid,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.set(
                codeRef,
                mapOf(
                    "code" to homeownerCode,
                    "householdId" to hhRef.id,
                    "householdName" to cleanName,
                    "createdByUid" to uid,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            )
            batch.update(
                db.collection("users").document(uid),
                mapOf(
                    "householdId" to hhRef.id,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()

            // Seed default fixed monthly bills: House Rent ($935.00) and Internet ($40.21)
            val allMemberIds = membersMap.keys.toList()
            val rentSplits = MonthlyLedgerCalculator.computeEqualSplits(93_500L, allMemberIds)
            val internetSplits = MonthlyLedgerCalculator.computeEqualSplits(4_021L, allMemberIds)
            val billsBatch = db.batch()
            billsBatch.set(
                hhRef.collection("recurringBills").document("fixed_house_rent"),
                mapOf(
                    "title" to "House Rent",
                    "category" to ExpenseCategory.HOUSE_RENT.name,
                    "amountCents" to 93_500L,
                    "frequency" to BillFrequency.MONTHLY.name,
                    "dueDayOfMonth" to 1,
                    "paidByMemberId" to uid,
                    "splitType" to SplitType.EQUAL.name,
                    "splits" to rentSplits,
                    "autoPost" to true,
                    "active" to true,
                    "accessCode" to homeownerCode,
                    "memberUids" to listOf(uid),
                    "createdByUid" to uid,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            billsBatch.set(
                hhRef.collection("recurringBills").document("fixed_internet"),
                mapOf(
                    "title" to "Internet",
                    "category" to ExpenseCategory.INTERNET.name,
                    "amountCents" to 4_021L,
                    "frequency" to BillFrequency.MONTHLY.name,
                    "dueDayOfMonth" to 1,
                    "paidByMemberId" to uid,
                    "splitType" to SplitType.EQUAL.name,
                    "splits" to internetSplits,
                    "autoPost" to true,
                    "active" to true,
                    "accessCode" to homeownerCode,
                    "memberUids" to listOf(uid),
                    "createdByUid" to uid,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            billsBatch.commit().await()

            Result.success(hhRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    /**
     * Joins an existing household using a Homeowner Invite Code for a signed-in user (Google/Gmail or Email).
     */
    suspend fun joinHouseholdByCode(rawCode: String, joinerName: String): Result<String> {
        val code = rawCode.trim().uppercase().filter { it.isLetterOrDigit() }
        var path = "inviteCodes/$code"
        return try {
            val uid = requireHomeownerUid()
            require(code.matches(Regex("^[A-Z0-9]{6,10}$"))) {
                "Homeowner code must be 6–10 letters or numbers."
            }

            val codeSnap = db.collection("inviteCodes").document(code).get().await()
            if (!codeSnap.exists()) {
                return Result.failure(IllegalArgumentException("Homeowner code '$code' was not found."))
            }
            val householdId = codeSnap.getString("householdId")
                ?: return Result.failure(IllegalStateException("Homeowner code is missing household ID."))

            path = "households/$householdId"
            val hhRef = db.collection("households").document(householdId)
            val hhSnap = hhRef.get().await()
            if (!hhSnap.exists()) {
                return Result.failure(IllegalStateException("This household no longer exists."))
            }
            val existingUids = (hhSnap.get("memberUids") as? List<*>)?.filterIsInstance<String>() ?: emptyList()
            val existingMembers = (hhSnap.get("members") as? Map<*, *>) ?: emptyMap<Any, Any>()

            if (uid !in existingUids) {
                require(existingUids.size < 12 && existingMembers.size < 16) {
                    "This household has reached its roommate limit."
                }
                val palette = listOf("#0284C7", "#7C3AED", "#D97706", "#0D9488", "#DC2626", "#059669")
                val color = palette[existingMembers.size % palette.size]
                val memberProfile = mapOf(
                    "name" to joinerName.trim().ifBlank { "Roommate" }.take(60),
                    "avatarColorHex" to color,
                    "openingBalanceCents" to 0L,
                    "linkedUid" to uid
                )
                hhRef.update(
                    mapOf(
                        "memberUids" to FieldValue.arrayUnion(uid),
                        "members.$uid" to memberProfile,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            db.collection("users").document(uid).update(
                mapOf(
                    "householdId" to householdId,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(householdId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun addRoommateProfile(
        household: Household,
        name: String,
        openingBalanceCents: Long
    ): Result<Unit> {
        val path = "households/${household.id}"
        return try {
            requireHomeownerUid()
            val cleanName = name.trim().take(60)
            require(cleanName.isNotEmpty()) { "Roommate name is required." }
            require(household.members.size < 16) { "Maximum roommate limit reached." }
            val palette = listOf("#059669", "#0284C7", "#7C3AED", "#D97706", "#0D9488", "#DC2626")
            val slotId = "rm_${UUID.randomUUID().toString().replace("-", "").take(10)}"
            val color = palette[household.members.size % palette.size]

            db.collection("households").document(household.id).update(
                mapOf(
                    "members.$slotId" to mapOf(
                        "name" to cleanName,
                        "avatarColorHex" to color,
                        "openingBalanceCents" to openingBalanceCents,
                        "linkedUid" to ""
                    ),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateRoommateProfile(
        household: Household,
        memberId: String,
        newName: String,
        openingBalanceCents: Long
    ): Result<Unit> {
        val path = "households/${household.id}"
        return try {
            requireHomeownerUid()
            val existing = household.members[memberId]
                ?: return Result.failure(IllegalArgumentException("Roommate not found."))
            val cleanName = newName.trim().take(60)
            require(cleanName.isNotEmpty()) { "Name cannot be empty." }

            db.collection("households").document(household.id).update(
                mapOf(
                    "members.$memberId" to mapOf(
                        "name" to cleanName,
                        "avatarColorHex" to existing.avatarColorHex,
                        "openingBalanceCents" to openingBalanceCents,
                        "linkedUid" to existing.linkedUid
                    ),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun kickRoommate(
        household: Household,
        memberId: String
    ): Result<String> {
        val path = "households/${household.id}"
        return try {
            val uid = requireHomeownerUid()
            require(uid == household.createdByUid) { "Only the homeowner can kick roommates." }
            require(memberId != household.createdByUid) { "The homeowner cannot be kicked." }
            val target = household.members[memberId]
                ?: return Result.failure(IllegalArgumentException("Roommate not found."))
            require(household.members.size > 1) { "Cannot remove the last member of the household." }

            val updates = mutableMapOf<String, Any>(
                "members.$memberId" to FieldValue.delete(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (target.linkedUid.isNotBlank() && target.linkedUid != household.createdByUid) {
                updates["memberUids"] = FieldValue.arrayRemove(target.linkedUid)
            }
            db.collection("households").document(household.id).update(updates).await()
            Result.success(target.name)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun leaveHouseholdPermanently(
        household: Household,
        @Suppress("UNUSED_PARAMETER") memberId: String,
        @Suppress("UNUSED_PARAMETER") isHomeownerSession: Boolean
    ): Result<Unit> {
        val path = "households/${household.id}"
        return try {
            val uid = requireHomeownerUid()
            val hhRef = db.collection("households").document(household.id)
            val userRef = db.collection("users").document(uid)
            val batch = db.batch()
            if (uid == household.createdByUid) {
                if (household.inviteCode.isNotBlank()) {
                    batch.delete(db.collection("inviteCodes").document(household.inviteCode))
                }
                batch.delete(hhRef)
                batch.update(
                    userRef,
                    mapOf(
                        "householdId" to null,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            } else {
                if (uid in household.memberUids || uid in household.members) {
                    batch.update(
                        hhRef,
                        mapOf(
                            "memberUids" to FieldValue.arrayRemove(uid),
                            "members.$uid" to FieldValue.delete(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
                batch.update(
                    userRef,
                    mapOf(
                        "householdId" to null,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun updateAllOpeningBalances(
        household: Household,
        openingBalancesByMemberId: Map<String, Long>
    ): Result<Unit> {
        val path = "households/${household.id}"
        return try {
            requireHomeownerUid()
            val updates = mutableMapOf<String, Any>(
                "updatedAt" to FieldValue.serverTimestamp()
            )
            household.members.forEach { (memberId, existing) ->
                val newCents = openingBalancesByMemberId[memberId] ?: existing.openingBalanceCents
                updates["members.$memberId"] = mapOf(
                    "name" to existing.name,
                    "avatarColorHex" to existing.avatarColorHex,
                    "openingBalanceCents" to newCents,
                    "linkedUid" to existing.linkedUid
                )
            }
            db.collection("households").document(household.id).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateHouseholdName(householdId: String, newName: String): Result<Unit> =
        updateHouseholdSettings(householdId = householdId, newName = newName, currencySymbol = null)

    suspend fun updateHouseholdSettings(
        householdId: String,
        newName: String,
        currencySymbol: String?
    ): Result<Unit> {
        val path = "households/$householdId"
        return try {
            requireHomeownerUid()
            val cleanName = newName.trim().take(60)
            require(cleanName.isNotEmpty()) { "Household name cannot be empty." }
            val updates = mutableMapOf<String, Any>(
                "name" to cleanName,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val cleanSymbol = currencySymbol?.trim()?.take(4)
            if (!cleanSymbol.isNullOrEmpty()) {
                updates["currencySymbol"] = cleanSymbol
            }
            db.collection("households").document(householdId).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateRentElectricityRule(
        household: Household,
        rentIncludesElectricity: Boolean,
        fixedRentCents: Long,
        allowRoommatesRentSplit: Boolean?,
        rentBill: RecurringBill?,
        currentMonthKey: String,
        existingExpenses: List<Expense>,
        actorId: String? = null
    ): Result<Unit> {
        val path = "households/${household.id}"
        return try {
            val uid = resolveActorId(actorId)
            val isHouseOwner = uid == household.createdByUid
            require(isHouseOwner || household.allowRoommatesRentSplit) {
                "Only the homeowner can change the Rent + Electricity rule."
            }
            require(fixedRentCents in 1L..100_000_000L) {
                "Fixed house rent must be greater than $0.00."
            }

            val hhRef = db.collection("households").document(household.id)
            val hhUpdates = mutableMapOf<String, Any>(
                "rentIncludesElectricity" to rentIncludesElectricity,
                "fixedRentCents" to fixedRentCents,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (isHouseOwner && allowRoommatesRentSplit != null) {
                hhUpdates["allowRoommatesRentSplit"] = allowRoommatesRentSplit
            }

            val batch = db.batch()
            batch.update(hhRef, hhUpdates)

            // Keep the fixed House Rent recurring bill (and this month's auto-posted rent if any) in sync
            if (rentBill != null && rentBill.amountCents != fixedRentCents) {
                val effectiveSplits = if (rentBill.splitTypeEnum() == SplitType.EQUAL && household.members.isNotEmpty()) {
                    MonthlyLedgerCalculator.computeEqualSplits(fixedRentCents, household.members.keys.toList())
                } else {
                    rentBill.splits
                }
                batch.update(
                    hhRef.collection("recurringBills").document(rentBill.id),
                    mapOf(
                        "amountCents" to fixedRentCents,
                        "splits" to effectiveSplits,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                val postedDocId = "rb_${rentBill.id}_${currentMonthKey.replace("-", "_")}".take(120)
                if (existingExpenses.any { it.id == postedDocId }) {
                    batch.update(
                        hhRef.collection("expenses").document(postedDocId),
                        mapOf(
                            "totalCents" to fixedRentCents,
                            "splits" to effectiveSplits,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }

            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // --- REALTIME OBSERVATION (HOMEOWNER AUTH OR ROOMMATE ACCESS CODE) ---

    fun observeHousehold(householdId: String): Flow<Household?> =
        db.collection("households").document(householdId)
            .snapshots()
            .map { snapshot ->
                if (snapshot.exists()) {
                    snapshot.toObject(Household::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                } else {
                    null
                }
            }
            .catch { error ->
                val unwrapped = unwrapFirestoreError(error) ?: throw error
                handleFirestoreError(unwrapped, OperationType.GET, "households/$householdId")
                throw error
            }

    fun observeExpenses(householdId: String, @Suppress("UNUSED_PARAMETER") currentUid: String? = null, @Suppress("UNUSED_PARAMETER") accessCode: String? = null): Flow<List<Expense>> {
        val collection = db.collection("households").document(householdId).collection("expenses")
        return collection.snapshots()
            .map { snap -> snap.toObjects(Expense::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
            .catch { error ->
                val unwrapped = unwrapFirestoreError(error) ?: throw error
                handleFirestoreError(unwrapped, OperationType.LIST, "households/$householdId/expenses")
                throw error
            }
    }

    fun observeSettlements(householdId: String, @Suppress("UNUSED_PARAMETER") currentUid: String? = null, @Suppress("UNUSED_PARAMETER") accessCode: String? = null): Flow<List<Settlement>> {
        val collection = db.collection("households").document(householdId).collection("settlements")
        return collection.snapshots()
            .map { snap -> snap.toObjects(Settlement::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
            .catch { error ->
                val unwrapped = unwrapFirestoreError(error) ?: throw error
                handleFirestoreError(unwrapped, OperationType.LIST, "households/$householdId/settlements")
                throw error
            }
    }

    fun observeRecurringBills(householdId: String, @Suppress("UNUSED_PARAMETER") currentUid: String? = null, @Suppress("UNUSED_PARAMETER") accessCode: String? = null): Flow<List<RecurringBill>> {
        val collection = db.collection("households").document(householdId).collection("recurringBills")
        return collection.snapshots()
            .map { snap -> snap.toObjects(RecurringBill::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
            .catch { error ->
                val unwrapped = unwrapFirestoreError(error) ?: throw error
                handleFirestoreError(unwrapped, OperationType.LIST, "households/$householdId/recurringBills")
                throw error
            }
    }

    fun observePaymentNudges(householdId: String, @Suppress("UNUSED_PARAMETER") currentUid: String? = null, @Suppress("UNUSED_PARAMETER") accessCode: String? = null): Flow<List<PaymentNudge>> {
        val collection = db.collection("households").document(householdId).collection("paymentNudges")
        return collection.snapshots()
            .map { snap -> snap.toObjects(PaymentNudge::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
            .catch { error ->
                val unwrapped = unwrapFirestoreError(error) ?: throw error
                handleFirestoreError(unwrapped, OperationType.LIST, "households/$householdId/paymentNudges")
                throw error
            }
    }

    /**
     * Backfills denormalized memberUids and accessCode when a homeowner opens an existing household
     * so roommates joining by code immediately see all prior bills, expenses, and receipts.
     */
    suspend fun syncHouseholdMetadataIfNeeded(
        household: Household,
        expenses: List<Expense>,
        settlements: List<Settlement>,
        bills: List<RecurringBill>,
        nudges: List<PaymentNudge>
    ) {
        val uid = auth.currentUser?.uid ?: return
        val targetUids = household.memberUids
        val code = household.inviteCode
        if (uid !in targetUids || code.isBlank()) return
        val targetSet = targetUids.toSet()

        try {
            val batch = db.batch()
            var ops = 0
            val hhRef = db.collection("households").document(household.id)

            expenses.filter { it.memberUids.toSet() != targetSet || it.accessCode != code }.take(40).forEach { exp ->
                batch.update(
                    hhRef.collection("expenses").document(exp.id),
                    mapOf(
                        "memberUids" to targetUids,
                        "accessCode" to code,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                ops++
                if (exp.hasReceipt) {
                    batch.update(
                        hhRef.collection("receipts").document(exp.id),
                        mapOf("memberUids" to targetUids, "accessCode" to code)
                    )
                    ops++
                }
            }
            settlements.filter { it.memberUids.toSet() != targetSet || it.accessCode != code }.take(30).forEach { s ->
                batch.update(
                    hhRef.collection("settlements").document(s.id),
                    mapOf("memberUids" to targetUids, "accessCode" to code)
                )
                ops++
            }
            bills.filter { it.memberUids.toSet() != targetSet || it.accessCode != code }.take(20).forEach { b ->
                batch.update(
                    hhRef.collection("recurringBills").document(b.id),
                    mapOf(
                        "memberUids" to targetUids,
                        "accessCode" to code,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                ops++
            }
            nudges.filter { it.memberUids.toSet() != targetSet || it.accessCode != code }.take(20).forEach { n ->
                batch.update(
                    hhRef.collection("paymentNudges").document(n.id),
                    mapOf("memberUids" to targetUids, "accessCode" to code)
                )
                ops++
            }
            if (ops > 0) {
                batch.commit().await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "households/${household.id}/syncMetadata")
        }
    }

    // --- EXPENSES & RECEIPTS ---

    suspend fun saveExpenseWithReceipt(
        household: Household,
        title: String,
        merchant: String,
        category: ExpenseCategory,
        monthKey: String,
        totalCents: Long,
        paidByMemberId: String,
        splitType: SplitType,
        splits: Map<String, Long>,
        note: String?,
        lineItems: List<ExpenseLineItem>?,
        receiptBase64: String?,
        receiptDateLabel: String?,
        receiptTimeLabel: String?,
        receiptLocationLabel: String?,
        receiptLatitude: Double?,
        receiptLongitude: Double?,
        actorId: String? = null,
        recurringBillId: String? = null,
        billingPeriodKey: String? = null,
        customDocumentId: String? = null
    ): Result<String> {
        var path = "households/${household.id}/expenses"
        return try {
            val resolvedActor = resolveActorId(actorId)
            val cleanTitle = title.trim().take(120)
            require(cleanTitle.isNotEmpty()) { "Title is required." }
            require(totalCents in 1L..100_000_000L) { "Amount must be greater than $0.00." }
            require(splits.isNotEmpty()) { "At least one roommate must share this expense." }

            val hhRef = db.collection("households").document(household.id)
            val expRef = if (!customDocumentId.isNullOrBlank()) {
                hhRef.collection("expenses").document(customDocumentId)
            } else {
                hhRef.collection("expenses").document()
            }
            path = expRef.path

            val cleanItems = lineItems?.take(50)?.map {
                mapOf("name" to it.name.take(80), "amountCents" to it.amountCents)
            }?.takeIf { it.isNotEmpty() }

            val hasReceipt = !receiptBase64.isNullOrBlank()
            val expensePayload = mapOf<String, Any?>(
                "title" to cleanTitle,
                "merchant" to merchant.trim().take(120),
                "category" to category.name,
                "monthKey" to monthKey,
                "totalCents" to totalCents,
                "paidByMemberId" to paidByMemberId,
                "splitType" to splitType.name,
                "splits" to splits,
                "note" to note?.trim()?.take(300)?.takeIf { it.isNotEmpty() },
                "lineItems" to cleanItems,
                "hasReceipt" to hasReceipt,
                "receiptDateLabel" to receiptDateLabel?.take(80)?.takeIf { it.isNotBlank() },
                "receiptTimeLabel" to receiptTimeLabel?.take(40)?.takeIf { it.isNotBlank() },
                "receiptLocationLabel" to receiptLocationLabel?.take(160)?.takeIf { it.isNotBlank() },
                "receiptLatitude" to receiptLatitude,
                "receiptLongitude" to receiptLongitude,
                "recurringBillId" to recurringBillId?.take(128),
                "billingPeriodKey" to billingPeriodKey?.take(32),
                "accessCode" to household.inviteCode,
                "memberUids" to household.memberUids,
                "createdByUid" to resolvedActor,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            val batch = db.batch()
            batch.set(expRef, expensePayload)
            if (hasReceipt) {
                val receiptRef = hhRef.collection("receipts").document(expRef.id)
                batch.set(
                    receiptRef,
                    mapOf(
                        "expenseId" to expRef.id,
                        "imageBase64" to receiptBase64!!.take(540_000),
                        "mimeType" to "image/jpeg",
                        "accessCode" to household.inviteCode,
                        "memberUids" to household.memberUids,
                        "uploadedByUid" to resolvedActor,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            NotificationHelper.markLocallyCreatedExpense(expRef.id)
            appendExpenseNudgesToBatch(
                batch = batch,
                hhRef = hhRef,
                household = household,
                actorId = resolvedActor,
                expenseId = expRef.id,
                paidByMemberId = paidByMemberId,
                expenseTitle = cleanTitle,
                totalCents = totalCents
            )
            batch.commit().await()
            Result.success(expRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    private fun appendExpenseNudgesToBatch(
        batch: com.google.firebase.firestore.WriteBatch,
        hhRef: com.google.firebase.firestore.DocumentReference,
        household: Household,
        actorId: String,
        expenseId: String,
        paidByMemberId: String,
        expenseTitle: String,
        totalCents: Long
    ) {
        val payerName = household.memberName(paidByMemberId)
        val cleanTitle = expenseTitle.trim().take(90).ifEmpty { "Expense" }
        val formattedTotal = MonthlyLedgerCalculator.formatMoney(totalCents, household.currencySymbol)
        val message = "$payerName added $cleanTitle ($formattedTotal)".take(240)
        val safeAmountCents = totalCents.coerceIn(1L, 100_000_000L)

        household.members.forEach { (targetMemberId, memberProfile) ->
            val targetUid = (memberProfile.linkedUid.takeIf { it.isNotBlank() } ?: targetMemberId).take(128)
            if (targetMemberId != actorId && targetUid != actorId) {
                val fromMemberId = if (paidByMemberId.isNotBlank() && paidByMemberId != targetMemberId) {
                    paidByMemberId
                } else {
                    actorId
                }
                if (fromMemberId.isNotBlank() && fromMemberId != targetMemberId) {
                    val rawNudgeId = "exp_nudge_${expenseId}_$targetMemberId"
                        .replace(Regex("[^a-zA-Z0-9_-]"), "_")
                        .take(120)
                    val nudgeRef = hhRef.collection("paymentNudges").document(rawNudgeId)
                    batch.set(
                        nudgeRef,
                        mapOf(
                            "fromMemberId" to fromMemberId.take(128),
                            "toMemberId" to targetMemberId.take(128),
                            "toUid" to targetUid,
                            "amountCents" to safeAmountCents,
                            "message" to message,
                            "acknowledged" to false,
                            "accessCode" to household.inviteCode,
                            "memberUids" to household.memberUids,
                            "createdByUid" to actorId,
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }
        }
    }

    /**
     * Atomically splits a combined House Rent + Electricity bill into:
     * 1. Fixed House Rent (skipped if already logged for monthKey to prevent duplicates)
     * 2. Room Electricity (totalCents - fixedRentCents)
     */
    suspend fun saveCombinedRentAndElectricity(
        household: Household,
        merchant: String,
        monthKey: String,
        totalCents: Long,
        fixedRentCents: Long,
        paidByMemberId: String,
        splitType: SplitType,
        rentSplits: Map<String, Long>,
        electricitySplits: Map<String, Long>,
        note: String?,
        receiptBase64: String?,
        receiptDateLabel: String?,
        receiptTimeLabel: String?,
        receiptLocationLabel: String?,
        receiptLatitude: Double?,
        receiptLongitude: Double?,
        rentBill: RecurringBill?,
        rentAlreadyLoggedThisMonth: Boolean,
        actorId: String? = null
    ): Result<CombinedRentSaveResult> {
        val path = "households/${household.id}/expenses"
        return try {
            val resolvedActor = resolveActorId(actorId)
            val electricityCents = totalCents - fixedRentCents
            require(fixedRentCents in 1L..100_000_000L) { "Fixed rent must be greater than $0.00." }
            require(electricityCents in 1L..100_000_000L) {
                "Total bill must be higher than fixed rent to split Room Electricity."
            }
            require(electricitySplits.isNotEmpty()) { "At least one roommate must share this bill." }

            val hhRef = db.collection("households").document(household.id)
            val sym = household.currencySymbol
            val formattedTotal = MonthlyLedgerCalculator.formatMoney(totalCents, sym)
            val formattedRent = MonthlyLedgerCalculator.formatMoney(fixedRentCents, sym)
            val hasReceipt = !receiptBase64.isNullOrBlank()
            val cleanMerchant = merchant.trim().take(120)
            val extraNote = note?.trim()?.takeIf { it.isNotEmpty() }

            val batch = db.batch()
            val receiptTargetDocId: String

            if (!rentAlreadyLoggedThisMonth) {
                val rentDocId = if (rentBill != null) {
                    "rb_${rentBill.id}_${monthKey.replace("-", "_")}".take(120)
                } else {
                    hhRef.collection("expenses").document().id
                }
                val rentRef = hhRef.collection("expenses").document(rentDocId)
                val rentNote = listOfNotNull(
                    "Fixed rent from $formattedTotal combined bill",
                    extraNote
                ).joinToString(" · ").take(300)

                val rentPayload = mapOf<String, Any?>(
                    "title" to (rentBill?.title?.ifBlank { "House Rent" } ?: "House Rent"),
                    "merchant" to cleanMerchant,
                    "category" to ExpenseCategory.HOUSE_RENT.name,
                    "monthKey" to monthKey,
                    "totalCents" to fixedRentCents,
                    "paidByMemberId" to paidByMemberId,
                    "splitType" to splitType.name,
                    "splits" to rentSplits,
                    "note" to rentNote,
                    "hasReceipt" to hasReceipt,
                    "receiptDateLabel" to receiptDateLabel?.take(80)?.takeIf { it.isNotBlank() },
                    "receiptTimeLabel" to receiptTimeLabel?.take(40)?.takeIf { it.isNotBlank() },
                    "receiptLocationLabel" to receiptLocationLabel?.take(160)?.takeIf { it.isNotBlank() },
                    "receiptLatitude" to receiptLatitude,
                    "receiptLongitude" to receiptLongitude,
                    "recurringBillId" to rentBill?.id?.take(128),
                    "billingPeriodKey" to if (rentBill != null) monthKey else null,
                    "accessCode" to household.inviteCode,
                    "memberUids" to household.memberUids,
                    "createdByUid" to resolvedActor,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                batch.set(rentRef, rentPayload)

                if (rentBill != null && rentBill.lastPostedPeriodKey != monthKey) {
                    batch.update(
                        hhRef.collection("recurringBills").document(rentBill.id),
                        mapOf(
                            "lastPostedPeriodKey" to monthKey,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
                receiptTargetDocId = rentDocId
            } else {
                receiptTargetDocId = ""
            }

            // Always create Room Electricity remainder expense
            val elecRef = hhRef.collection("expenses").document()
            val attachReceiptToElec = hasReceipt && rentAlreadyLoggedThisMonth
            val elecNote = listOfNotNull(
                "Combined rent bill $formattedTotal − Fixed rent $formattedRent",
                extraNote
            ).joinToString(" · ").take(300)

            val elecPayload = mapOf<String, Any?>(
                "title" to "Room Electricity",
                "merchant" to cleanMerchant,
                "category" to ExpenseCategory.ELECTRICITY.name,
                "monthKey" to monthKey,
                "totalCents" to electricityCents,
                "paidByMemberId" to paidByMemberId,
                "splitType" to splitType.name,
                "splits" to electricitySplits,
                "note" to elecNote,
                "hasReceipt" to attachReceiptToElec,
                "receiptDateLabel" to receiptDateLabel?.take(80)?.takeIf { it.isNotBlank() },
                "receiptTimeLabel" to receiptTimeLabel?.take(40)?.takeIf { it.isNotBlank() },
                "receiptLocationLabel" to receiptLocationLabel?.take(160)?.takeIf { it.isNotBlank() },
                "receiptLatitude" to receiptLatitude,
                "receiptLongitude" to receiptLongitude,
                "accessCode" to household.inviteCode,
                "memberUids" to household.memberUids,
                "createdByUid" to resolvedActor,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            batch.set(elecRef, elecPayload)

            if (hasReceipt) {
                val finalReceiptDocId = if (attachReceiptToElec) elecRef.id else receiptTargetDocId
                val receiptRef = hhRef.collection("receipts").document(finalReceiptDocId)
                batch.set(
                    receiptRef,
                    mapOf(
                        "expenseId" to finalReceiptDocId,
                        "imageBase64" to receiptBase64!!.take(540_000),
                        "mimeType" to "image/jpeg",
                        "accessCode" to household.inviteCode,
                        "memberUids" to household.memberUids,
                        "uploadedByUid" to resolvedActor,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
            }

            if (receiptTargetDocId.isNotBlank()) {
                NotificationHelper.markLocallyCreatedExpense(receiptTargetDocId)
            }
            NotificationHelper.markLocallyCreatedExpense(elecRef.id)
            appendExpenseNudgesToBatch(
                batch = batch,
                hhRef = hhRef,
                household = household,
                actorId = resolvedActor,
                expenseId = elecRef.id,
                paidByMemberId = paidByMemberId,
                expenseTitle = if (!rentAlreadyLoggedThisMonth) "House Rent & Room Electricity" else "Room Electricity",
                totalCents = if (!rentAlreadyLoggedThisMonth) totalCents else electricityCents
            )
            batch.commit().await()
            Result.success(
                CombinedRentSaveResult(
                    rentAdded = !rentAlreadyLoggedThisMonth,
                    rentCents = fixedRentCents,
                    electricityCents = electricityCents
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteExpense(householdId: String, expense: Expense, actorId: String? = null): Result<Unit> {
        val path = "households/$householdId/expenses/${expense.id}"
        return try {
            resolveActorId(actorId)
            require(expense.id.isNotBlank())
            val hhRef = db.collection("households").document(householdId)
            val batch = db.batch()
            batch.delete(hhRef.collection("expenses").document(expense.id))
            if (expense.hasReceipt) {
                batch.delete(hhRef.collection("receipts").document(expense.id))
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun fetchReceiptImage(householdId: String, expenseId: String, actorId: String? = null): Result<ReceiptImage?> {
        val path = "households/$householdId/receipts/$expenseId"
        return try {
            resolveActorId(actorId)
            val snap = db.collection("households").document(householdId)
                .collection("receipts").document(expenseId)
                .get().await()
            val image = if (snap.exists()) {
                snap.toObject(ReceiptImage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            } else {
                null
            }
            Result.success(image)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    // --- SETTLEMENTS ---

    suspend fun recordSettlement(
        household: Household,
        fromMemberId: String,
        toMemberId: String,
        amountCents: Long,
        monthKey: String,
        note: String?,
        actorId: String? = null
    ): Result<Unit> {
        var path = "households/${household.id}/settlements"
        return try {
            val resolvedActor = resolveActorId(actorId)
            require(fromMemberId != toMemberId) { "Payer and receiver must be different roommates." }
            require(amountCents in 1L..100_000_000L) { "Settlement amount must be positive." }
            val ref = db.collection("households").document(household.id).collection("settlements").document()
            path = ref.path
            val payload = mapOf<String, Any?>(
                "fromMemberId" to fromMemberId,
                "toMemberId" to toMemberId,
                "amountCents" to amountCents,
                "monthKey" to monthKey,
                "note" to note?.trim()?.take(200)?.takeIf { it.isNotEmpty() },
                "accessCode" to household.inviteCode,
                "memberUids" to household.memberUids,
                "recordedByUid" to resolvedActor,
                "createdAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            ref.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteSettlement(householdId: String, settlementId: String, actorId: String? = null): Result<Unit> {
        val path = "households/$householdId/settlements/$settlementId"
        return try {
            resolveActorId(actorId)
            db.collection("households").document(householdId)
                .collection("settlements").document(settlementId)
                .delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- RECURRING BILLS ---

    suspend fun saveRecurringBill(
        household: Household,
        title: String,
        category: ExpenseCategory,
        amountCents: Long,
        frequency: BillFrequency,
        dueDayOfMonth: Int,
        paidByMemberId: String,
        splitType: SplitType,
        splits: Map<String, Long>,
        autoPost: Boolean,
        actorId: String? = null
    ): Result<Unit> {
        var path = "households/${household.id}/recurringBills"
        return try {
            val resolvedActor = resolveActorId(actorId)
            val cleanTitle = title.trim().take(120)
            require(cleanTitle.isNotEmpty()) { "Bill title is required." }
            require(amountCents in 1L..100_000_000L) { "Bill amount must be positive." }
            val ref = db.collection("households").document(household.id).collection("recurringBills").document()
            path = ref.path
            ref.set(
                mapOf(
                    "title" to cleanTitle,
                    "category" to category.name,
                    "amountCents" to amountCents,
                    "frequency" to frequency.name,
                    "dueDayOfMonth" to dueDayOfMonth.coerceIn(1, 28),
                    "paidByMemberId" to paidByMemberId,
                    "splitType" to splitType.name,
                    "splits" to splits,
                    "autoPost" to autoPost,
                    "active" to true,
                    "accessCode" to household.inviteCode,
                    "memberUids" to household.memberUids,
                    "createdByUid" to resolvedActor,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateRecurringBill(
        household: Household,
        billId: String,
        title: String,
        category: ExpenseCategory,
        amountCents: Long,
        frequency: BillFrequency,
        dueDayOfMonth: Int,
        paidByMemberId: String,
        splitType: SplitType,
        splits: Map<String, Long>,
        autoPost: Boolean,
        currentMonthKey: String,
        existingExpenses: List<Expense> = emptyList(),
        actorId: String? = null
    ): Result<Unit> {
        val path = "households/${household.id}/recurringBills/$billId"
        return try {
            resolveActorId(actorId)
            val cleanTitle = title.trim().take(120)
            require(cleanTitle.isNotEmpty()) { "Bill title is required." }
            require(amountCents in 1L..100_000_000L) { "Bill amount must be positive." }

            val hhRef = db.collection("households").document(household.id)
            val billRef = hhRef.collection("recurringBills").document(billId)
            val effectiveSplits = if (splitType == SplitType.EQUAL && household.members.isNotEmpty()) {
                MonthlyLedgerCalculator.computeEqualSplits(amountCents, household.members.keys.toList())
            } else {
                splits
            }

            // Also sync the current month's auto-posted expense if it already exists in the live snapshot
            val postedDocId = "rb_${billId}_${currentMonthKey.replace("-", "_")}".take(120)
            val postedExpRef = hhRef.collection("expenses").document(postedDocId)
            val postedExists = existingExpenses.any { it.id == postedDocId }

            val batch = db.batch()
            batch.update(
                billRef,
                mapOf(
                    "title" to cleanTitle,
                    "category" to category.name,
                    "amountCents" to amountCents,
                    "frequency" to frequency.name,
                    "dueDayOfMonth" to dueDayOfMonth.coerceIn(1, 28),
                    "paidByMemberId" to paidByMemberId,
                    "splitType" to splitType.name,
                    "splits" to effectiveSplits,
                    "autoPost" to autoPost,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            if (postedExists) {
                batch.update(
                    postedExpRef,
                    mapOf(
                        "title" to cleanTitle,
                        "category" to category.name,
                        "totalCents" to amountCents,
                        "paidByMemberId" to paidByMemberId,
                        "splitType" to splitType.name,
                        "splits" to effectiveSplits,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            if ((billId == "fixed_house_rent" || category == ExpenseCategory.HOUSE_RENT) &&
                (auth.currentUser != null || household.allowRoommatesRentSplit)
            ) {
                batch.update(
                    hhRef,
                    mapOf(
                        "fixedRentCents" to amountCents,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateFixedBillsAutoPostDay(
        household: Household,
        bills: List<RecurringBill>,
        dueDayOfMonth: Int,
        actorId: String? = null
    ): Result<Unit> {
        val path = "households/${household.id}/recurringBills"
        return try {
            resolveActorId(actorId)
            val safeDay = dueDayOfMonth.coerceIn(1, 28)
            if (bills.isEmpty()) return Result.success(Unit)
            val hhRef = db.collection("households").document(household.id)
            val batch = db.batch()
            bills.forEach { bill ->
                batch.update(
                    hhRef.collection("recurringBills").document(bill.id),
                    mapOf(
                        "dueDayOfMonth" to safeDay,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    /**
     * Ensures default fixed monthly bills — House Rent ($935.00) and Internet ($40.21) — exist
     * for households created prior to default seeding or when restored from Bills/Settings.
     */
    suspend fun ensureDefaultFixedBills(
        household: Household,
        existingBills: List<RecurringBill>,
        actorId: String? = null
    ): Result<Int> {
        val path = "households/${household.id}/recurringBills"
        return try {
            val resolvedActor = resolveActorId(actorId)
            val allMemberIds = household.members.keys.toList()
            if (allMemberIds.isEmpty()) return Result.success(0)

            val defaultPayer = household.createdByUid.takeIf { it in household.members } ?: allMemberIds.first()
            val hhRef = db.collection("households").document(household.id)
            val batch = db.batch()
            var createdCount = 0

            val hasHouseRent = existingBills.any {
                it.id == "fixed_house_rent" || it.categoryEnum() == ExpenseCategory.HOUSE_RENT
            }
            if (!hasHouseRent) {
                val rentRef = hhRef.collection("recurringBills").document("fixed_house_rent")
                val alreadyOnServer = runCatching { rentRef.get().await().exists() }.getOrDefault(false)
                if (!alreadyOnServer) {
                    val rentSplits = MonthlyLedgerCalculator.computeEqualSplits(93_500L, allMemberIds)
                    batch.set(
                        rentRef,
                        mapOf(
                            "title" to "House Rent",
                            "category" to ExpenseCategory.HOUSE_RENT.name,
                            "amountCents" to 93_500L,
                            "frequency" to BillFrequency.MONTHLY.name,
                            "dueDayOfMonth" to 1,
                            "paidByMemberId" to defaultPayer,
                            "splitType" to SplitType.EQUAL.name,
                            "splits" to rentSplits,
                            "autoPost" to true,
                            "active" to true,
                            "accessCode" to household.inviteCode,
                            "memberUids" to household.memberUids,
                            "createdByUid" to resolvedActor,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                    createdCount++
                }
            }

            val hasInternet = existingBills.any {
                it.id == "fixed_internet" || it.categoryEnum() == ExpenseCategory.INTERNET
            }
            if (!hasInternet) {
                val internetRef = hhRef.collection("recurringBills").document("fixed_internet")
                val alreadyOnServer = runCatching { internetRef.get().await().exists() }.getOrDefault(false)
                if (!alreadyOnServer) {
                    val internetSplits = MonthlyLedgerCalculator.computeEqualSplits(4_021L, allMemberIds)
                    batch.set(
                        internetRef,
                        mapOf(
                            "title" to "Internet",
                            "category" to ExpenseCategory.INTERNET.name,
                            "amountCents" to 4_021L,
                            "frequency" to BillFrequency.MONTHLY.name,
                            "dueDayOfMonth" to 1,
                            "paidByMemberId" to defaultPayer,
                            "splitType" to SplitType.EQUAL.name,
                            "splits" to internetSplits,
                            "autoPost" to true,
                            "active" to true,
                            "accessCode" to household.inviteCode,
                            "memberUids" to household.memberUids,
                            "createdByUid" to resolvedActor,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                    createdCount++
                }
            }

            if (createdCount > 0) {
                batch.commit().await()
            }
            Result.success(createdCount)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun toggleRecurringBill(
        householdId: String,
        billId: String,
        active: Boolean,
        actorId: String? = null
    ): Result<Unit> {
        val path = "households/$householdId/recurringBills/$billId"
        return try {
            resolveActorId(actorId)
            db.collection("households").document(householdId)
                .collection("recurringBills").document(billId)
                .update(
                    mapOf(
                        "active" to active,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteRecurringBill(householdId: String, billId: String, actorId: String? = null): Result<Unit> {
        val path = "households/$householdId/recurringBills/$billId"
        return try {
            resolveActorId(actorId)
            db.collection("households").document(householdId)
                .collection("recurringBills").document(billId)
                .delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    /**
     * Posts a recurring bill for the given monthKey idempotently using a deterministic document ID.
     * Uses the live in-memory expenses snapshot to avoid calling get() on non-existent docs.
     */
    suspend fun postRecurringBillForPeriod(
        household: Household,
        bill: RecurringBill,
        monthKey: String,
        periodKey: String = monthKey,
        existingExpenses: List<Expense> = emptyList(),
        actorId: String? = null
    ): Result<Unit> {
        val docId = "rb_${bill.id}_${periodKey.replace("-", "_")}".take(120)
        val path = "households/${household.id}/expenses/$docId"
        return try {
            val resolvedActor = resolveActorId(actorId)
            val hhRef = db.collection("households").document(household.id)
            val expRef = hhRef.collection("expenses").document(docId)

            val alreadyInLedger = existingExpenses.any {
                it.id == docId || (it.recurringBillId == bill.id && it.monthKey == monthKey)
            }
            if (alreadyInLedger) {
                if (bill.lastPostedPeriodKey != periodKey) {
                    hhRef.collection("recurringBills").document(bill.id).update(
                        mapOf(
                            "lastPostedPeriodKey" to periodKey,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
                return Result.success(Unit)
            }

            val effectiveSplits = if (bill.splitTypeEnum() == SplitType.EQUAL && household.members.isNotEmpty()) {
                MonthlyLedgerCalculator.computeEqualSplits(
                    totalCents = bill.amountCents,
                    memberIds = household.members.keys.toList()
                )
            } else {
                bill.splits
            }

            val batch = db.batch()
            batch.set(
                expRef,
                mapOf(
                    "title" to bill.title,
                    "merchant" to "Recurring Bill",
                    "category" to bill.categoryEnum().name,
                    "monthKey" to monthKey,
                    "totalCents" to bill.amountCents,
                    "paidByMemberId" to bill.paidByMemberId,
                    "splitType" to bill.splitTypeEnum().name,
                    "splits" to effectiveSplits,
                    "note" to "Auto-split (${bill.frequencyEnum().label})",
                    "hasReceipt" to false,
                    "recurringBillId" to bill.id,
                    "billingPeriodKey" to periodKey,
                    "accessCode" to household.inviteCode,
                    "memberUids" to household.memberUids,
                    "createdByUid" to resolvedActor,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.update(
                hhRef.collection("recurringBills").document(bill.id),
                mapOf(
                    "lastPostedPeriodKey" to periodKey,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    // --- PAYMENT NUDGES ---

    suspend fun sendPaymentNudge(
        household: Household,
        fromMemberId: String,
        toMemberId: String,
        toUid: String,
        amountCents: Long,
        message: String,
        actorId: String? = null
    ): Result<Unit> {
        var path = "households/${household.id}/paymentNudges"
        return try {
            val resolvedActor = resolveActorId(actorId)
            require(fromMemberId != toMemberId)
            val ref = db.collection("households").document(household.id).collection("paymentNudges").document()
            path = ref.path
            ref.set(
                mapOf(
                    "fromMemberId" to fromMemberId,
                    "toMemberId" to toMemberId,
                    "toUid" to toUid.take(128),
                    "amountCents" to amountCents,
                    "message" to message.trim().take(240),
                    "acknowledged" to false,
                    "accessCode" to household.inviteCode,
                    "memberUids" to household.memberUids,
                    "createdByUid" to resolvedActor,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun acknowledgeNudge(householdId: String, nudgeId: String, actorId: String? = null): Result<Unit> {
        val path = "households/$householdId/paymentNudges/$nudgeId"
        return try {
            resolveActorId(actorId)
            db.collection("households").document(householdId)
                .collection("paymentNudges").document(nudgeId)
                .update(mapOf("acknowledged" to true))
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // --- APP UPDATE POPUP CONFIG ---

    fun observeAppUpdateConfig(householdId: String): Flow<AppUpdateConfig?> {
        val docRef = db.collection("households")
            .document(householdId)
            .collection("appUpdates")
            .document("latest")
        return docRef.snapshots()
            .map { snap -> if (snap.exists()) snap.toObject(AppUpdateConfig::class.java) else null }
            .catch { emit(null) }
    }

    suspend fun publishAppUpdateConfig(
        householdId: String,
        latestVersionCode: Int,
        latestVersionName: String,
        minRequiredVersionCode: Int,
        releaseNotes: String,
        updateUrl: String,
        actorId: String? = null
    ): Result<Unit> {
        val path = "households/$householdId/appUpdates/latest"
        return try {
            val resolvedActor = resolveActorId(actorId)
            val safeCode = latestVersionCode.coerceIn(1, 9999)
            val safeMinCode = minRequiredVersionCode.coerceIn(0, 9999)
            val cleanName = latestVersionName.trim().take(30)
            val cleanNotes = releaseNotes.trim().take(600)
            val cleanUrl = updateUrl.trim().take(500)
            require(cleanName.isNotEmpty()) { "Version name is required." }
            require(cleanUrl.startsWith("https://")) { "Update URL must start with https://" }

            db.collection("households").document(householdId)
                .collection("appUpdates").document("latest")
                .set(
                    mapOf(
                        "latestVersionCode" to safeCode,
                        "latestVersionName" to cleanName,
                        "minRequiredVersionCode" to safeMinCode,
                        "releaseNotes" to cleanNotes,
                        "updateUrl" to cleanUrl,
                        "updatedByUid" to resolvedActor,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun clearAppUpdateConfig(householdId: String, actorId: String? = null): Result<Unit> {
        val path = "households/$householdId/appUpdates/latest"
        return try {
            resolveActorId(actorId)
            db.collection("households").document(householdId)
                .collection("appUpdates").document("latest")
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    private fun generateHomeownerCode(): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val random = SecureRandom()
        return buildString(8) {
            repeat(8) {
                append(chars[random.nextInt(chars.length)])
            }
        }
    }
}
