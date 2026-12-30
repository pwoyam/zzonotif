package com.zzonotif.data

import android.content.Context
import com.zzonotif.core.MessageFormatter
import com.zzonotif.core.RelayEvent
import com.zzonotif.relay.DispatchResult
import org.json.JSONArray
import org.json.JSONObject

data class LogEntry(
    val ts: Long,
    val label: String,
    val status: String,
    val preview: String,
    val otp: Boolean = false
)

/** Keeps the last 30 relay results (newest first) in EncryptedSharedPreferences. */
object ActivityLog {

    private const val KEY = "entries"
    private const val MAX = 30

    @Synchronized
    fun all(context: Context): List<LogEntry> {
        val raw = try {
            Prefs.history(context).getString(KEY, null)
        } catch (_: Exception) {
            null
        } ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = ArrayList<LogEntry>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(
                    LogEntry(
                        ts = o.optLong("ts"),
                        label = o.optString("label"),
                        status = o.optString("status"),
                        preview = o.optString("preview"),
                        otp = o.optBoolean("otp", false)
                    )
                )
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun record(context: Context, event: RelayEvent, result: DispatchResult, settings: AppSettings) {
        val label = if (event.source == "sms") {
            "پیامک — ${event.title.ifBlank { "نامشخص" }}"
        } else {
            val base = event.appName.ifBlank { "اعلان" }
            if (event.title.isNotBlank() && event.title != event.appName) "$base — ${event.title}" else base
        }
        val preview = if (settings.redactHistory) {
            "•••• پیش‌نمایش مخفی ••••"
        } else {
            MessageFormatter.trimPreview(event.text, 140)
        }
        val entry = LogEntry(
            ts = event.timestamp,
            // Titles can be arbitrarily long; history must stay bounded.
            label = MessageFormatter.trimPreview(label, 120),
            status = result.statusLabel(),
            preview = preview,
            otp = !event.otp.isNullOrBlank()
        )

        val list = ArrayList(all(context))
        list.add(0, entry)
        while (list.size > MAX) list.removeAt(list.size - 1)

        val arr = JSONArray()
        for (e in list) {
            arr.put(
                JSONObject()
                    .put("ts", e.ts)
                    .put("label", e.label)
                    .put("status", e.status)
                    .put("preview", e.preview)
                    .put("otp", e.otp)
            )
        }
        try {
            Prefs.history(context).edit().putString(KEY, arr.toString()).apply()
        } catch (_: Exception) {
            // History is diagnostics only; never break the relay for it.
        }
    }

    @Synchronized
    fun clear(context: Context) {
        try {
            Prefs.history(context).edit().remove(KEY).apply()
        } catch (_: Exception) {
        }
    }
}
