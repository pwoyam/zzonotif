package com.zzonotif.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * All settings (Bale token, chat ID, filters) and the local activity
 * history live exclusively in EncryptedSharedPreferences (AES256-GCM).
 *
 * Settings are cached in memory after the first load: EncryptedSharedPreferences
 * decrypts on every getString(), and the notification listener used to pay that
 * (plus a MasterKey lookup) on the main thread for every single notification.
 * The app is single-process and settings only change through [save], so the
 * cache cannot go stale.
 */
object Prefs {

    private const val SECURE_FILE = "zzonotif_secure"
    private const val HISTORY_FILE = "zzonotif_history"

    @Volatile
    private var secure: SharedPreferences? = null

    @Volatile
    private var history: SharedPreferences? = null

    @Volatile
    private var cachedSettings: AppSettings? = null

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
        try {
            return buildEncrypted(context, file)
        } catch (_: Exception) {
            // Corrupted keyset / invalidated Keystore key (seen after some OEM
            // updates and restores) otherwise crash-loops the app forever.
            // Resetting loses the stored token, but the user can re-enter it;
            // a permanently crashing relay forwards nothing at all.
            try {
                context.deleteSharedPreferences(file)
            } catch (_: Exception) {
            }
            return buildEncrypted(context, file)
        }
    }

    private fun buildEncrypted(context: Context, file: String): SharedPreferences {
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

    @Synchronized
    fun load(context: Context): AppSettings {
        cachedSettings?.let { return it }
        return try {
            val p = securePrefs(context)
            val settings = AppSettings(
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
            cachedSettings = settings
            settings
        } catch (_: Exception) {
            // Never crash the listener/activity because storage is unavailable
            // (e.g. before first unlock); defaults mean "not configured".
            AppSettings()
        }
    }

    /**
     * @param commit true for the explicit Save button: apply() is async and an
     *   OEM process kill right after saving would silently lose the token.
     * @return false if the write failed.
     */
    @Synchronized
    fun save(context: Context, s: AppSettings, commit: Boolean = false): Boolean {
        val editor = try {
            securePrefs(context).edit()
        } catch (_: Exception) {
            return false
        }
        editor
            .putBoolean("bale_enabled", s.baleEnabled)
            .putString("bale_token", s.baleToken)
            .putString("bale_chat_id", s.baleChatId)
            .putBoolean("ignore_ongoing", s.ignoreOngoingSilent)
            .putBoolean("sms_only", s.smsOnly)
            .putBoolean("otp_only_sms", s.otpOnlySms)
            .putBoolean("redact_history", s.redactHistory)
            .putBoolean("allowlist_mode", s.allowlistMode)
            .putStringSet("filter_apps", s.filterApps.toSet())
        val ok = if (commit) {
            try {
                editor.commit()
            } catch (_: Exception) {
                false
            }
        } else {
            editor.apply()
            true
        }
        if (ok) cachedSettings = s
        return ok
    }
}
