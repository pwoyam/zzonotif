package com.zzonotif.core

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Formats relay events as clean Bale plain text.
 * OTP always gets its own line right under the header so it is easy to spot and copy.
 * Header fields are capped too: an unbounded notification title must not push the
 * message over Bale's length limit and turn into a permanent API rejection.
 */
object MessageFormatter {

    const val MAX_TEXT = 2500
    private const val MAX_TITLE = 200
    private const val MAX_APP = 80

    // SimpleDateFormat is not thread-safe and expensive to build per message.
    private val timeFormat = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat =
            SimpleDateFormat("HH:mm", Locale("fa", "IR"))
    }
    private val dateTimeFormat = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat =
            SimpleDateFormat("yyyy/MM/dd HH:mm", Locale("fa", "IR"))
    }

    fun trimText(text: String, limit: Int = MAX_TEXT): String {
        val t = text.trim()
        if (t.length <= limit) return t
        var cut = limit - 1
        // Never split a surrogate pair (emoji) at the cut point.
        if (cut > 0 && t[cut - 1].isHighSurrogate()) cut--
        return t.substring(0, cut) + "…"
    }

    fun trimPreview(text: String, limit: Int = 140): String {
        val t = text.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ').trim()
        return if (t.length > limit) trimText(t, limit) else t
    }

    fun timeLabel(timestamp: Long, now: Long = System.currentTimeMillis()): String {
        return try {
            // Queued messages can arrive a day late; a bare HH:mm would lie.
            val format = if (isSameDay(timestamp, now)) timeFormat else dateTimeFormat
            format.get()!!.format(Date(timestamp))
        } catch (_: Exception) {
            ""
        }
    }

    private fun isSameDay(a: Long, b: Long): Boolean {
        val ca = Calendar.getInstance().apply { timeInMillis = a }
        val cb = Calendar.getInstance().apply { timeInMillis = b }
        return ca.get(Calendar.YEAR) == cb.get(Calendar.YEAR) &&
            ca.get(Calendar.DAY_OF_YEAR) == cb.get(Calendar.DAY_OF_YEAR)
    }

    fun balePlain(event: RelayEvent): String {
        val sb = StringBuilder()
        val title = trimText(event.title, MAX_TITLE)
        val appName = trimText(event.appName, MAX_APP)

        if (event.source == "sms") {
            sb.append("📩 پیامک")
            if (title.isNotBlank()) sb.append(" — ").append(title)
        } else {
            sb.append("🔔 ").append(appName.ifBlank { "اعلان" })
            if (title.isNotBlank() && title != appName) {
                sb.append(" — ").append(title)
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
