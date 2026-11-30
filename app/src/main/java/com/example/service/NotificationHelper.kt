package com.example.service

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import java.util.Collections

object NotificationHelper {

    const val CHANNEL_PAYMENTS = "roomledger_payment_reminders"
    const val CHANNEL_ACTIVITY = "roomledger_household_activity"
    // Fresh HIGH-importance channel so Android 8–16 shows heads-up popup banners even on devices
    // that previously created CHANNEL_ACTIVITY with IMPORTANCE_DEFAULT.
    const val CHANNEL_EXPENSE_ALERTS = "roomledger_expense_alerts_v2"

    private const val PREFS_EXPENSE_NOTIFS = "roomledger_expense_notif_state"
    private const val KEY_SEEDED_PREFIX = "seeded_"
    private const val KEY_SEEN_IDS_PREFIX = "seen_ids_"

    private val localCreatedIds: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val paymentsChannel = NotificationChannel(
            CHANNEL_PAYMENTS,
            context.getString(R.string.notif_channel_payments_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.notif_channel_payments_desc)
            enableVibration(true)
            setShowBadge(true)
        }

        val expenseAlertsChannel = NotificationChannel(
            CHANNEL_EXPENSE_ALERTS,
            "New Expense Alerts",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Instant heads-up alerts when a roommate adds an expense"
            enableVibration(true)
            setShowBadge(true)
        }

        val activityChannel = NotificationChannel(
            CHANNEL_ACTIVITY,
            context.getString(R.string.notif_channel_activity_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.notif_channel_activity_desc)
            enableVibration(true)
        }

        manager.createNotificationChannel(paymentsChannel)
        manager.createNotificationChannel(expenseAlertsChannel)
        manager.createNotificationChannel(activityChannel)
    }

    fun hasNotificationPermission(context: Context): Boolean {
        val runtimeGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        return runtimeGranted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun hasRuntimeNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun openAppNotificationSettings(context: Context) {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = android.net.Uri.parse("package:${context.packageName}")
            }
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            // Ignore if settings activity is unavailable
        }
    }

    fun markLocallyCreatedExpense(expenseId: String) {
        if (expenseId.isNotBlank()) {
            localCreatedIds.add(expenseId)
        }
    }

    fun isLocallyCreatedExpense(expenseId: String): Boolean {
        return localCreatedIds.contains(expenseId)
    }

    fun hasSeededExpenseBaseline(context: Context, householdId: String): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_EXPENSE_NOTIFS, Context.MODE_PRIVATE)
        return prefs.getBoolean("$KEY_SEEDED_PREFIX$householdId", false)
    }

    fun seedExpenseBaseline(context: Context, householdId: String, expenseIds: Collection<String>) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_EXPENSE_NOTIFS, Context.MODE_PRIVATE)
        val merged = getSeenExpenseIds(context, householdId).toMutableSet()
        merged.addAll(expenseIds)
        val trimmed = if (merged.size > 400) merged.toList().takeLast(400).toSet() else merged
        prefs.edit()
            .putBoolean("$KEY_SEEDED_PREFIX$householdId", true)
            .putStringSet("$KEY_SEEN_IDS_PREFIX$householdId", trimmed)
            .apply()
    }

    fun getSeenExpenseIds(context: Context, householdId: String): Set<String> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_EXPENSE_NOTIFS, Context.MODE_PRIVATE)
        return prefs.getStringSet("$KEY_SEEN_IDS_PREFIX$householdId", emptySet())?.toSet() ?: emptySet()
    }

    fun markExpenseSeen(context: Context, householdId: String, expenseId: String): Boolean {
        if (expenseId.isBlank()) return false
        val prefs = context.applicationContext.getSharedPreferences(PREFS_EXPENSE_NOTIFS, Context.MODE_PRIVATE)
        val current = prefs.getStringSet("$KEY_SEEN_IDS_PREFIX$householdId", emptySet())?.toMutableSet()
            ?: mutableSetOf()
        val added = current.add(expenseId)
        if (added) {
            val trimmed = if (current.size > 400) current.toList().takeLast(400).toSet() else current
            prefs.edit()
                .putBoolean("$KEY_SEEDED_PREFIX$householdId", true)
                .putStringSet("$KEY_SEEN_IDS_PREFIX$householdId", trimmed)
                .apply()
        }
        return added
    }

    fun showPaymentNotification(
        context: Context,
        notificationId: Int,
        title: String,
        body: String,
        isPaymentReminder: Boolean = true
    ): Boolean {
        if (!hasNotificationPermission(context)) return false
        ensureChannels(context)

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val channelId = if (isPaymentReminder) CHANNEL_PAYMENTS else CHANNEL_EXPENSE_ALERTS
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification_receipt)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(
                if (isPaymentReminder) NotificationCompat.CATEGORY_REMINDER
                else NotificationCompat.CATEGORY_MESSAGE
            )
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        return try {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }
}
