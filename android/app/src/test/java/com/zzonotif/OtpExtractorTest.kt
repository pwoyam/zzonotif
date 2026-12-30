package com.zzonotif

import com.zzonotif.core.OtpExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OtpExtractorTest {

    @Test
    fun normalizesPersianDigits() {
        assertEquals("1234567890", OtpExtractor.normalizeDigits("۱۲۳۴۵۶۷۸۹۰"))
    }

    @Test
    fun normalizesArabicIndicDigits() {
        assertEquals("1234", OtpExtractor.normalizeDigits("١٢٣٤"))
    }

    @Test
    fun normalizesMixedDigits() {
        assertEquals("123456", OtpExtractor.normalizeDigits("12۳4٥6"))
    }

    @Test
    fun extractsPersianOtpNearKeyword() {
        val sms = "بانک ملت\nکد تایید شما: ۱۲۳۴۵۶\nمبلغ: ۵۰۰,۰۰۰ تومان"
        assertEquals("123456", OtpExtractor.extract(sms))
    }

    @Test
    fun extractsArabicIndicOtp() {
        assertEquals("1234", OtpExtractor.extract("رمز ورود شما ١٢٣٤ است"))
    }

    @Test
    fun extractsEnglishVerificationCode() {
        assertEquals("987654", OtpExtractor.extract("Your verification code is 987654"))
    }

    @Test
    fun extractsOtpKeyword() {
        assertEquals("4821", OtpExtractor.extract("OTP: 4821"))
    }

    @Test
    fun extractsPersianEntryCode() {
        assertEquals("5555", OtpExtractor.extract("کد ورود به حساب: ۵۵۵۵"))
    }

    @Test
    fun extractsValidationKeyword() {
        assertEquals("66666", OtpExtractor.extract("اعتبارسنجی: ۶۶۶۶۶"))
    }

    @Test
    fun extractsEightDigitCode() {
        assertEquals("12345678", OtpExtractor.extract("کد تایید: 12345678"))
    }

    @Test
    fun yearLikeCodeGluedToKeywordIsOtp() {
        // ~4% of random 4-digit OTPs fall in a year range; glued to the
        // keyword ("code: 2026") it is a code, not a date.
        assertEquals("2026", OtpExtractor.extract("Your code: 2026"))
        assertEquals("1403", OtpExtractor.extract("کد تایید: ۱۴۰۳"))
    }

    @Test
    fun rejectsYearAwayFromKeyword() {
        assertNull(OtpExtractor.extract("کد تایید شما در سال 2026 صادر شد"))
    }

    @Test
    fun rejectsDateButKeepsRealOtp() {
        val sms = "کد تایید شما تا تاریخ 1403/05/12 معتبر است 4821"
        assertEquals("4821", OtpExtractor.extract(sms))
    }

    @Test
    fun prefersOtpOverAmount() {
        assertEquals(
            "123456",
            OtpExtractor.extract("کد تایید: 123456 مبلغ 500000 تومان")
        )
    }

    @Test
    fun rejectsAmountOnlyMessage() {
        assertNull(OtpExtractor.extract("کد تایید برای خرید 500000 تومان"))
    }

    @Test
    fun rejectsPhoneNumber() {
        assertNull(OtpExtractor.extract("کد تایید به 09123456789 ارسال شد"))
    }

    @Test
    fun prefersOtpOverGroupedCardNumber() {
        val sms = "کد تایید: 1111 کارت 6104 3377 1234 5678"
        assertEquals("1111", OtpExtractor.extract(sms))
    }

    @Test
    fun prefersOtpOverTrackingNumber() {
        val sms = "کد تایید: 1111\nشماره پیگیری: 2222"
        assertEquals("1111", OtpExtractor.extract(sms))
    }

    @Test
    fun returnsNullWithoutKeyword() {
        assertNull(OtpExtractor.extract("123456"))
    }

    @Test
    fun returnsNullWithoutNumber() {
        assertNull(OtpExtractor.extract("کد تایید: —"))
    }

    @Test
    fun returnsNullForBlankInput() {
        assertNull(OtpExtractor.extract("   "))
    }

    @Test
    fun extractsGroupedCode() {
        assertEquals("123456", OtpExtractor.extract("کد تایید: 123 456"))
        assertEquals("1234", OtpExtractor.extract("کد ورود: 12-34"))
        assertEquals("12345678", OtpExtractor.extract("کد تایید: 1234 5678"))
    }

    @Test
    fun groupedCardNumberIsNotOtp() {
        assertNull(OtpExtractor.extract("کد کارت شما 6104 3377 1234 5678 است"))
    }

    @Test
    fun postalCodeIsNotOtp() {
        assertNull(OtpExtractor.extract("کد پستی: 1234567890"))
        assertNull(OtpExtractor.extract("کدپستی شما 12345 است"))
    }

    @Test
    fun arabicSpellingKeywordWorks() {
        // Senders that use Arabic ي/ك instead of Persian ی/ک.
        assertEquals("123456", OtpExtractor.extract("كد تاييد شما: 123456"))
    }

    @Test
    fun extractsCodeAfterLongPreamble() {
        val sms = "کد تایید شما برای ورود به سامانه بانکداری اینترنتی در این مرحله عبارت است از: 482916"
        assertEquals("482916", OtpExtractor.extract(sms))
    }

    @Test
    fun groupedAmountIsNotOtp() {
        assertNull(OtpExtractor.extract("کد تایید برای پرداخت 500 000 تومان صادر شد"))
    }
}
