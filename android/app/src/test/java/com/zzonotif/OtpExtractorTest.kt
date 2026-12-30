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
    fun rejectsYearLikeCode() {
        assertNull(OtpExtractor.extract("Your code: 2026"))
    }

    @Test
    fun rejectsPersianYear() {
        assertNull(OtpExtractor.extract("کد تایید: ۱۴۰۳"))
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
}
