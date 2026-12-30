package com.zzonotif.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * All settings (Bale token, chat ID, filters) and the local activity
 * history live exclusively in EncryptedSharedPreferences (AES256-GCM).
 */
object Prefs {

    private const val SECURE_FILE = "zzonotif_secure"
    private const val HISTORY_FILE = "zzonotif_history"

    @Volatile
    private var secure: SharedPreferences? = null

    @Volatile
    private var history: SharedPreferences? = null

    @Synchronized
    private fun securePrefs(context: Context): SharedPreferences {
        secure?.let { return it }
        val prefs = createEncrypted(context.applicationContext, SECURE_FILE)
        secure = prefs
        return prefs
    }

    @Synchronized
    private fun historyPrefs(context: Context): SharedPreferences {
        history?.let { return it }
        val prefs = createEncrypted(context.applicationContext, HISTORY_FILE)
        history = prefs
        return prefs
    }

    private fun createEncrypted(context: Context, file: String): SharedPreferences {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        return EncryptedSharedPreferences.create(
            context,
            file,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    fun history(context: Context): SharedPreferences = historyPrefs(context)

    fun load(context: Context): AppSettings {
        val p = securePrefs(context)
        return AppSettings(
            baleEnabled = p.getBoolean("bale_enabled", true),
            baleToken = p.getString("bale_token", "") ?: "",
            baleChatId = p.getString("bale_chat_id", "") ?: "",
            ignoreOngoingSilent = p.getBoolean("ignore_ongoing", true),
            smsOnly = p.getBoolean("sms_only", false),
            otpOnlySms = p.getBoolean("otp_only_sms", false),
            redactHistory = p.getBoolean("redact_history", true),
            allowlistMode = p.getBoolean("allowlist_mode", false),
            filterApps = p.getStringSet("filter_apps", emptySet())?.toSet() ?: emptySet()
        )
    }

    fun save(context: Context, s: AppSettings) {
        securePrefs(context).edit()
            .putBoolean("bale_enabled", s.baleEnabled)
            .putString("bale_token", s.baleToken)
            .putString("bale_chat_id", s.baleChatId)
            .putBoolean("ignore_ongoing", s.ignoreOngoingSilent)
            .putBoolean("sms_only", s.smsOnly)
            .putBoolean("otp_only_sms", s.otpOnlySms)
            .putBoolean("redact_history", s.redactHistory)
            .putBoolean("allowlist_mode", s.allowlistMode)
            .putStringSet("filter_apps", s.filterApps.toSet())
            .apply()
    }
}
