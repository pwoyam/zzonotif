package com.zzonotif.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Formats relay events for Telegram (HTML) and Bale (plain text).
 * OTP always gets its own line, wrapped in <code> for Telegram (one-tap copy).
 */
object MessageFormatter {

    const val MAX_TEXT = 2500

    fun escapeHtml(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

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

    fun telegramHtml(event: RelayEvent): String {
        val sb = StringBuilder()
        val icon = if (event.source == "sms") "📩" else "🔔"

        if (event.source == "sms") {
            sb.append(icon).append(" <b>پیامک</b>")
            if (event.title.isNotBlank()) sb.append(" — ").append(escapeHtml(event.title))
        } else {
            sb.append(icon).append(" <b>")
                .append(escapeHtml(event.appName.ifBlank { "اعلان" })).append("</b>")
            if (event.title.isNotBlank() && event.title != event.appName) {
                sb.append(" — ").append(escapeHtml(event.title))
            }
        }

        sb.append("\n🕒 ").append(escapeHtml(timeLabel(event.timestamp)))

        event.otp?.takeIf { it.isNotBlank() }?.let {
            sb.append("\n🔐 کد: <code>").append(escapeHtml(it)).append("</code>")
        }

        val body = trimText(event.text)
        if (body.isNotEmpty()) {
            sb.append("\n\n").append(escapeHtml(body))
        }

        if (event.fallback) {
            sb.append("\n\n↩️ <i>فال‌بک بله (تلگرام در دسترس نبود)</i>")
        }
        return sb.toString()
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

        if (event.fallback) {
            sb.append("\n\n↩️ فال‌بک بله (تلگرام در دسترس نبود)")
        }
        return sb.toString()
    }
}
