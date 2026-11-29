package com.example.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class RoommateSession(
    val householdId: String,
    val homeownerCode: String,
    val memberId: String,
    val username: String,
    val notificationsEnabled: Boolean = true
)

class RoommateSessionStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _session = MutableStateFlow(loadFromPrefs())
    val session: StateFlow<RoommateSession?> = _session.asStateFlow()

    private fun loadFromPrefs(): RoommateSession? {
        val hhId = prefs.getString(KEY_HOUSEHOLD_ID, null)?.trim().orEmpty()
        val code = prefs.getString(KEY_HOMEOWNER_CODE, null)?.trim().orEmpty()
        val memberId = prefs.getString(KEY_MEMBER_ID, null)?.trim().orEmpty()
        val username = prefs.getString(KEY_USERNAME, null)?.trim().orEmpty()
        if (hhId.isEmpty() || code.isEmpty() || memberId.isEmpty() || username.isEmpty()) {
            return null
        }
        return RoommateSession(
            householdId = hhId,
            homeownerCode = code,
            memberId = memberId,
            username = username,
            notificationsEnabled = prefs.getBoolean(KEY_NOTIFICATIONS_ENABLED, true)
        )
    }

    fun save(session: RoommateSession) {
        prefs.edit()
            .putString(KEY_HOUSEHOLD_ID, session.householdId)
            .putString(KEY_HOMEOWNER_CODE, session.homeownerCode)
            .putString(KEY_MEMBER_ID, session.memberId)
            .putString(KEY_USERNAME, session.username)
            .putBoolean(KEY_NOTIFICATIONS_ENABLED, session.notificationsEnabled)
            .apply()
        _session.value = session
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        val current = _session.value ?: return
        prefs.edit().putBoolean(KEY_NOTIFICATIONS_ENABLED, enabled).apply()
        _session.value = current.copy(notificationsEnabled = enabled)
    }

    fun clear() {
        prefs.edit().clear().apply()
        _session.value = null
    }

    private companion object {
        const val PREFS_NAME = "roomledger_roommate_session"
        const val KEY_HOUSEHOLD_ID = "household_id"
        const val KEY_HOMEOWNER_CODE = "homeowner_code"
        const val KEY_MEMBER_ID = "member_id"
        const val KEY_USERNAME = "username"
        const val KEY_NOTIFICATIONS_ENABLED = "notifications_enabled"
    }
}
