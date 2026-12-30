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
        appName = "WhatsApp",
        title = "Ali",
        text = "Hello <b>world</b> & \"friends\"",
        otp = null,
        timestamp = 1_700_000_000_000L
    )

    @Test
    fun smsHeaderHasSenderAndLabel() {
        val msg = MessageFormatter.balePlain(smsEvent)
        assertTrue(msg.startsWith("📩 پیامک — BankMellat"))
    }

    @Test
    fun smsPutsOtpOnOwnLine() {
        val msg = MessageFormatter.balePlain(smsEvent)
        assertTrue(msg.split("\n").any { it == "🔐 کد: 123456" })
        assertTrue(msg.contains("🕒 "))
        assertTrue(msg.contains("کد تایید شما: 123456"))
    }

    @Test
    fun notificationHeaderHasAppAndTitle() {
        val msg = MessageFormatter.balePlain(notifEvent)
        assertTrue(msg.startsWith("🔔 WhatsApp — Ali"))
    }

    @Test
    fun notificationBodyIsPlainTextWithoutEscaping() {
        val msg = MessageFormatter.balePlain(notifEvent)
        assertTrue(msg.contains("Hello <b>world</b> & \"friends\""))
        assertFalse(msg.contains("&lt;"))
        assertFalse(msg.contains("&amp;"))
        assertFalse(msg.contains("🔐"))
    }

    @Test
    fun notificationWithoutTitleOmitsSeparator() {
        val ev = notifEvent.copy(title = "", text = "سلام")
        val msg = MessageFormatter.balePlain(ev)
        assertTrue(msg.startsWith("🔔 WhatsApp\n"))
    }

    @Test
    fun blankOtpIsOmitted() {
        val ev = smsEvent.copy(otp = "  ")
        assertFalse(MessageFormatter.balePlain(ev).contains("🔐"))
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

    @Test
    fun hugeTitleIsCapped() {
        val ev = notifEvent.copy(title = "x".repeat(5000))
        val msg = MessageFormatter.balePlain(ev)
        assertTrue(msg.length < 1000)
    }

    @Test
    fun trimDoesNotSplitSurrogatePair() {
        val text = "a".repeat(10) + "😀" + "b".repeat(10)
        val trimmed = MessageFormatter.trimText(text, limit = 12)
        assertFalse(trimmed.dropLast(1).last().isHighSurrogate())
    }

    @Test
    fun longBankSmsIsDeliveredCompleteInParts() {
        // Realistic long bank SMS: card, amount, balance, tracking, footer.
        val line = "برداشت از کارت 6037-99**-****-1234 مبلغ 12,500,000 ریال " +
            "موجودی 84,320,000 ریال شماره پیگیری 9988776655\n"
        val body = "بانک ملت\n" + line.repeat(60) + "پایان پیام بانکی"
        val ev = smsEvent.copy(text = body, otp = null)
        val parts = MessageFormatter.balePlainParts(ev)
        assertTrue("expected multiple parts", parts.size > 1)
        parts.forEach { assertTrue(it.length <= MessageFormatter.MAX_TEXT) }
        // Reassemble bodies: strip header from part 1 and markers from all.
        val bodies = parts.mapIndexed { i, part ->
            var b = part.removeSuffix("\n(بخش ${i + 1} از ${parts.size})")
            if (i == 0) b = b.substringAfter("\n\n")
            b
        }
        assertEquals(body, bodies.joinToString(""))
        assertTrue(parts.last().contains("پایان پیام بانکی"))
    }

    @Test
    fun shortSmsIsSinglePartUnchanged() {
        val parts = MessageFormatter.balePlainParts(smsEvent)
        assertEquals(1, parts.size)
        assertTrue(parts[0].contains("کد تایید شما: 123456"))
    }

    @Test
    fun oldTimestampShowsDate() {
        val day = 24 * 60 * 60 * 1000L
        val label = MessageFormatter.timeLabel(1_700_000_000_000L, 1_700_000_000_000L + 3 * day)
        assertTrue(label.contains("/"))
    }
}
