package com.example.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.domain.MonthlyLedgerCalculator
import java.util.Calendar
import java.util.concurrent.TimeUnit

private const val PREFS_NAME = "roomledger_eom_reminders"
private const val KEY_HOUSEHOLD_NAME = "household_name"
private const val KEY_PENDING_SUMMARY = "pending_summary"
private const val KEY_ENABLED = "reminders_enabled"
private const val KEY_LAST_NOTIFIED_MONTH = "last_notified_month"
private const val WORK_NAME = "roomledger_end_of_month_payment_reminder"

/**
 * Fires an automatic payment settlement notification strictly on the LAST DAY of each month
 * (no mid-month payment nags).
 */
class BillReminderWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val prefs = applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_ENABLED, true)) return Result.success()

        val cal = Calendar.getInstance()
        val today = cal.get(Calendar.DAY_OF_MONTH)
        val lastDayOfMonth = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
        if (today != lastDayOfMonth) {
            return Result.success()
        }

        val currentMonthKey = MonthlyLedgerCalculator.currentMonthKey()
        if (prefs.getString(KEY_LAST_NOTIFIED_MONTH, null) == currentMonthKey) {
            return Result.success()
        }

        val summaryText = prefs.getString(KEY_PENDING_SUMMARY, null)?.takeIf { it.isNotBlank() }
            ?: return Result.success()
        val householdName = prefs.getString(KEY_HOUSEHOLD_NAME, "RoomLedger") ?: "RoomLedger"

        NotificationHelper.showPaymentNotification(
            context = applicationContext,
            notificationId = 5100 + cal.get(Calendar.MONTH),
            title = "$householdName · Month-End Settlement Due",
            body = summaryText,
            isPaymentReminder = true
        )
        prefs.edit().putString(KEY_LAST_NOTIFIED_MONTH, currentMonthKey).apply()
        return Result.success()
    }

    companion object {
        fun syncEndOfMonthSchedule(
            context: Context,
            householdName: String,
            pendingSummary: String,
            enabled: Boolean
        ) {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit()
                .putString(KEY_HOUSEHOLD_NAME, householdName)
                .putString(KEY_PENDING_SUMMARY, pendingSummary)
                .putBoolean(KEY_ENABLED, enabled)
                .apply()

            val workManager = WorkManager.getInstance(context.applicationContext)
            if (enabled) {
                val request = PeriodicWorkRequestBuilder<BillReminderWorker>(12, TimeUnit.HOURS).build()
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
