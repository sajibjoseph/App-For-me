package com.example.service

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.R
import com.example.domain.MonthlyLedgerCalculator
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
import java.util.concurrent.TimeUnit

private const val PREFS_SYNC = "roomledger_expense_sync_worker"
private const val KEY_HOUSEHOLD_ID = "household_id"
private const val KEY_CURRENCY_SYMBOL = "currency_symbol"
private const val KEY_ACTOR_ID = "actor_id"
private const val KEY_ENABLED = "enabled"
private const val WORK_NAME = "roomledger_background_expense_alerts"

/**
 * Periodically checks Firestore for newly added household expenses even when the app
 * has been closed or swiped away, popping high-priority heads-up notifications.
 */
class ExpenseSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val prefs = applicationContext.getSharedPreferences(PREFS_SYNC, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_ENABLED, true)) return Result.success()
        if (!NotificationHelper.hasNotificationPermission(applicationContext)) return Result.success()

        val householdId = prefs.getString(KEY_HOUSEHOLD_ID, null)?.takeIf { it.isNotBlank() }
            ?: return Result.success()
        val actorId = prefs.getString(KEY_ACTOR_ID, null) ?: Firebase.auth.currentUser?.uid ?: return Result.success()
        if (Firebase.auth.currentUser == null) return Result.success()

        return try {
            val dbId = applicationContext.getString(R.string.firestore_database_id)
            val db = FirebaseFirestore.getInstance(dbId)
            val hhSnap = db.collection("households").document(householdId).get().await()
            if (!hhSnap.exists()) return Result.success()

            val sym = hhSnap.getString("currencySymbol")
                ?: prefs.getString(KEY_CURRENCY_SYMBOL, "$")
                ?: "$"
            @Suppress("UNCHECKED_CAST")
            val membersMap = hhSnap.get("members") as? Map<String, Map<String, Any?>> ?: emptyMap()

            val expSnap = db.collection("households")
                .document(householdId)
                .collection("expenses")
                .get()
                .await()

            val docs = expSnap.documents
            if (!NotificationHelper.hasSeededExpenseBaseline(applicationContext, householdId)) {
                NotificationHelper.seedExpenseBaseline(
                    context = applicationContext,
                    householdId = householdId,
                    expenseIds = docs.map { it.id }
                )
                return Result.success()
            }

            docs.forEach { doc ->
                val expId = doc.id
                if (NotificationHelper.markExpenseSeen(applicationContext, householdId, expId)) {
                    val createdBy = doc.getString("createdByUid") ?: ""
                    val isLocal = NotificationHelper.isLocallyCreatedExpense(expId)
                    if (!isLocal && createdBy != actorId) {
                        val paidById = doc.getString("paidByMemberId") ?: ""
                        val payerName = (membersMap[paidById]?.get("name") as? String)
                            ?.takeIf { it.isNotBlank() }
                            ?: "Roommate"
                        val title = doc.getString("title")?.takeIf { it.isNotBlank() } ?: "Expense"
                        val totalCents = (doc.get("totalCents") as? Number)?.toLong() ?: 0L
                        val amt = MonthlyLedgerCalculator.formatMoney(totalCents, sym)
                        NotificationHelper.showPaymentNotification(
                            context = applicationContext,
                            notificationId = expId.hashCode(),
                            title = "$payerName added $title",
                            body = "Total: $amt",
                            isPaymentReminder = false
                        )
                    }
                }
            }
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        fun syncSchedule(
            context: Context,
            householdId: String,
            currencySymbol: String,
            actorId: String,
            enabled: Boolean
        ) {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_SYNC, Context.MODE_PRIVATE)
            prefs.edit()
                .putString(KEY_HOUSEHOLD_ID, householdId)
                .putString(KEY_CURRENCY_SYMBOL, currencySymbol)
                .putString(KEY_ACTOR_ID, actorId)
                .putBoolean(KEY_ENABLED, enabled)
                .apply()

            val workManager = WorkManager.getInstance(context.applicationContext)
            if (enabled) {
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
                val request = PeriodicWorkRequestBuilder<ExpenseSyncWorker>(15, TimeUnit.MINUTES)
                    .setConstraints(constraints)
                    .build()
                workManager.enqueueUniquePeriodicWork(
                    WORK_NAME,
                    ExistingPeriodicWorkPolicy.UPDATE,
                    request
                )
            } else {
                workManager.cancelUniqueWork(WORK_NAME)
            }
        }
    }
}
