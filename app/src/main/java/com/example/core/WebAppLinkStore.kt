package com.example.core

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val WEB_PREFS_NAME = "roomledger_webapp_prefs"
private const val KEY_WEB_APP_URL = "web_app_base_url"

const val DEFAULT_WEB_APP_URL = "https://room-ledger-marfa.web.app"
const val APP_DOWNLOAD_URL = "https://room-ledger-marfa.web.app/download"

class WebAppLinkStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(WEB_PREFS_NAME, Context.MODE_PRIVATE)

    init {
        if (prefs.getString(KEY_WEB_APP_URL, null) != DEFAULT_WEB_APP_URL) {
            prefs.edit().putString(KEY_WEB_APP_URL, DEFAULT_WEB_APP_URL).apply()
        }
    }

    private val _baseUrl = MutableStateFlow(DEFAULT_WEB_APP_URL)
    val baseUrl: StateFlow<String> = _baseUrl.asStateFlow()

    companion object {
        fun sanitizeHttpsUrl(raw: String): String? {
            val trimmed = raw.trim().trimEnd('/')
            if (trimmed.isEmpty() || trimmed.length > 240) return null
            val parsed = try {
                Uri.parse(trimmed)
            } catch (_: Exception) {
                return null
            }
            val host = parsed.host?.trim()?.lowercase().orEmpty()
            if (parsed.scheme?.lowercase() != "https" || host != "room-ledger-marfa.web.app") {
                return null
            }
            return trimmed
        }

        fun sanitizeExternalHttpsUrl(raw: String): String? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.length > 500 || trimmed.any { it.isWhitespace() || it.isISOControl() }) {
                return null
            }
            val parsed = try {
                Uri.parse(trimmed)
            } catch (_: Exception) {
                return null
            }
            val host = parsed.host?.trim().orEmpty()
            if (parsed.scheme?.lowercase() != "https" || host.isEmpty() || !host.contains('.')) {
                return null
            }
            return trimmed
        }

        fun buildInviteUrl(inviteCode: String): String {
            val cleanCode = inviteCode.trim().uppercase().filter { it.isLetterOrDigit() }
            return if (cleanCode.isNotEmpty()) "$DEFAULT_WEB_APP_URL/?code=$cleanCode" else "$DEFAULT_WEB_APP_URL/"
        }
    }
}
