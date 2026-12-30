package com.zzonotif.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Formats relay events as clean Bale plain text.
 * OTP always gets its own line right under the header so it is easy to spot and copy.
 */
object MessageFormatter {

    const val MAX_TEXT = 2500

    fun trimText(text: String, limit: Int = MAX_TEXT): String {
        val t = text.trim()
        return if (t.length > limit) t.substring(0, limit - 1) + "…" else t
    }

    fun trimPreview(text: String, limit: Int = 140): String {
        val t = text.replace('\n', ' ').replace('\r', ' ').trim()
        return if (t.length > limit) t.substring(0, limit - 1) + "…" else t
    }

    fun timeLabel(timestamp: Long): String {
        return try {
            SimpleDateFormat("HH:mm", Locale("fa", "IR")).format(Date(timestamp))
        } catch (_: Exception) {
            ""
        }
    }

    fun balePlain(event: RelayEvent): String {
        val sb = StringBuilder()

        if (event.source == "sms") {
            sb.append("📩 پیامک")
            if (event.title.isNotBlank()) sb.append(" — ").append(event.title)
        } else {
            sb.append("🔔 ").append(event.appName.ifBlank { "اعلان" })
            if (event.title.isNotBlank() && event.title != event.appName) {
                sb.append(" — ").append(event.title)
            }
        }

        sb.append("\n🕒 ").append(timeLabel(event.timestamp))

        event.otp?.takeIf { it.isNotBlank() }?.let {
            sb.append("\n🔐 کد: ").append(it)
        }

        val body = trimText(event.text)
        if (body.isNotEmpty()) {
            sb.append("\n\n").append(body)
        }
        return sb.toString()
    }
}
