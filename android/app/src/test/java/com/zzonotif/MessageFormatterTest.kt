package com.zzonotif

import com.zzonotif.core.MessageFormatter
import com.zzonotif.core.RelayEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageFormatterTest {

    private val smsEvent = RelayEvent(
        source = "sms",
        appName = "پیامک",
        title = "BankMellat",
        text = "کد تایید شما: 123456",
        otp = "123456",
        timestamp = 1_700_000_000_000L
    )

    private val notifEvent = RelayEvent(
        source = "notification",
        appName = "Telegram",
        title = "Ali",
        text = "Hello <b>world</b> & \"friends\"",
        otp = null,
        timestamp = 1_700_000_000_000L
    )

    @Test
    fun escapesHtml() {
        assertEquals("a &amp; &lt;b&gt; &quot;c&quot;", MessageFormatter.escapeHtml("a & <b> \"c\""))
    }

    @Test
    fun telegramPutsOtpInCodeTagOnOwnLine() {
        val msg = MessageFormatter.telegramHtml(smsEvent)
        assertTrue(msg.contains("🔐 کد: <code>123456</code>"))
        assertTrue(msg.contains("📩 <b>پیامک</b> — BankMellat"))
        assertTrue(msg.split("\n").any { it == "🔐 کد: <code>123456</code>" })
    }

    @Test
    fun telegramEscapesNotificationBody() {
        val msg = MessageFormatter.telegramHtml(notifEvent)
        assertFalse(msg.contains("<b>world</b>"))
        assertTrue(msg.contains("&lt;b&gt;world&lt;/b&gt; &amp; &quot;friends&quot;"))
        assertTrue(msg.contains("🔔 <b>Telegram</b> — Ali"))
        assertFalse(msg.contains("<code>"))
    }

    @Test
    fun balePlainHasNoHtmlMarkup() {
        val ev = RelayEvent(
            source = "notification",
            appName = "Telegram",
            title = "Ali",
            text = "سلام & hello",
            otp = null,
            timestamp = 1_700_000_000_000L
        )
        val msg = MessageFormatter.balePlain(ev)
        assertFalse(msg.contains("<b>"))
        assertFalse(msg.contains("&amp;"))
        assertTrue(msg.contains("سلام & hello"))
        assertTrue(msg.contains("🔔 Telegram — Ali"))
    }

    @Test
    fun balePlainOtpOnOwnLine() {
        val msg = MessageFormatter.balePlain(smsEvent)
        assertTrue(msg.split("\n").any { it == "🔐 کد: 123456" })
    }

    @Test
    fun fallbackIndicatorIncluded() {
        val fb = smsEvent.copy(fallback = true)
        assertTrue(MessageFormatter.balePlain(fb).contains("فال‌بک"))
        assertTrue(MessageFormatter.telegramHtml(fb).contains("فال‌بک"))
    }

    @Test
    fun trimTextLimitsLength() {
        val long = "x".repeat(5000)
        val trimmed = MessageFormatter.trimText(long)
        assertEquals(MessageFormatter.MAX_TEXT, trimmed.length)
        assertTrue(trimmed.endsWith("…"))
    }

    @Test
    fun trimPreviewCollapsesNewlines() {
        assertEquals("a b", MessageFormatter.trimPreview("a\nb"))
    }
}
