package com.example.core

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val WEB_PREFS_NAME = "roomledger_webapp_prefs"
private const val KEY_WEB_APP_URL = "web_app_base_url"

const val DEFAULT_WEB_APP_URL = "https://gen-lang-client-0389003474.web.app"

class WebAppLinkStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(WEB_PREFS_NAME, Context.MODE_PRIVATE)

    private val _baseUrl = MutableStateFlow(readStored())
    val baseUrl: StateFlow<String> = _baseUrl.asStateFlow()

    private fun readStored(): String {
        val raw = prefs.getString(KEY_WEB_APP_URL, DEFAULT_WEB_APP_URL).orEmpty()
        return sanitizeHttpsUrl(raw) ?: DEFAULT_WEB_APP_URL
    }

    fun updateBaseUrl(rawUrl: String): Boolean {
        val clean = sanitizeHttpsUrl(rawUrl) ?: return false
        prefs.edit().putString(KEY_WEB_APP_URL, clean).apply()
        _baseUrl.value = clean
        return true
    }

    fun resetToDefault() {
        prefs.edit().putString(KEY_WEB_APP_URL, DEFAULT_WEB_APP_URL).apply()
        _baseUrl.value = DEFAULT_WEB_APP_URL
    }

    companion object {
        fun sanitizeHttpsUrl(raw: String): String? {
            val trimmed = raw.trim().trimEnd('/')
            if (trimmed.isEmpty() || trimmed.length > 240) return null
            val withScheme = if (trimmed.startsWith("https://", ignoreCase = true)) {
                trimmed
            } else if (!trimmed.contains("://")) {
                "https://$trimmed"
            } else {
                return null // Strictly allow https:// URLs only
            }
            val parsed = try {
                Uri.parse(withScheme)
            } catch (_: Exception) {
                return null
            }
            val host = parsed.host?.trim().orEmpty()
            if (parsed.scheme?.lowercase() != "https" || host.isEmpty() || !host.contains(".")) {
                return null
            }
            return withScheme
        }

        fun buildInviteUrl(baseUrl: String, inviteCode: String): String {
            val safeBase = sanitizeHttpsUrl(baseUrl) ?: DEFAULT_WEB_APP_URL
            val cleanCode = inviteCode.trim().uppercase().filter { it.isLetterOrDigit() }
            return if (cleanCode.isNotEmpty()) "$safeBase/?code=$cleanCode" else safeBase
        }
    }
}
