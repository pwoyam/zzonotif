package com.zzonotif.core

/**
 * Pure Kotlin OTP extraction. Normalizes Persian (۰-۹) and Arabic-Indic (٠-٩) digits,
 * finds 4–8 digit codes near OTP keywords and rejects dates, phone numbers, amounts
 * and card-number groups.
 */
object OtpExtractor {

    private val KEYWORD_REGEX = Regex(
        "(?i)(?:\\b(?:code|otp|pin|passcode|verification|verify)\\b|کد|رمز|تایید|تأیید|ورود|اعتبارسنجی)"
    )
    private val NUMBER_REGEX = Regex("(?<!\\d)(\\d{4,8})(?!\\d)")
    private val GROUPED_BEFORE_REGEX = Regex("\\d{4}[ -]$")
    private val GROUPED_AFTER_REGEX = Regex("^[ -]\\d{4}")

    private const val KEYWORD_WINDOW = 48
    private const val BEFORE_WINDOW = 14
    private const val AFTER_WINDOW = 8

    private val BEFORE_REJECT_WORDS = listOf(
        "مبلغ", "کارت", "پیگیری", "سفارش", "تاریخ", "سال",
        "amount", "balance", "card", "tracking", "order", "date", "year"
    )
    private val AFTER_REJECT_WORDS = listOf(
        "تومان", "ریال", "toman", "rial", "irr", "irt"
    )

    /** Converts Persian and Arabic-Indic digits to Latin digits. */
    fun normalizeDigits(input: String): String {
        if (input.isEmpty()) return input
        val sb = StringBuilder(input.length)
        for (ch in input) {
            val mapped = when (ch) {
                in '\u06F0'..'\u06F9' -> ('0' + (ch - '\u06F0'))
                in '\u0660'..'\u0669' -> ('0' + (ch - '\u0660'))
                else -> ch
            }
            sb.append(mapped)
        }
        return sb.toString()
    }

    /** Returns the most likely OTP code (Latin digits), or null. */
    fun extract(text: String): String? {
        if (text.isBlank()) return null
        val norm = normalizeDigits(text)

        val keywords = KEYWORD_REGEX.findAll(norm).map { it.range }.toList()
        if (keywords.isEmpty()) return null

        var best: String? = null
        var bestScore = Int.MAX_VALUE

        for (m in NUMBER_REGEX.findAll(norm)) {
            val value = m.groupValues[1]
            val start = m.range.first
            val end = m.range.last + 1

            if (isDateLike(value)) continue

            val kwDist = keywords.minOf { kr -> distance(kr.first, kr.last + 1, start, end) }
            if (kwDist > KEYWORD_WINDOW) continue

            if (isRejected(norm, value, start, end)) continue

            val lengthPenalty = when (value.length) {
                5, 6 -> 0
                4 -> 1
                else -> 2
            }
            val score = kwDist * 10 + lengthPenalty
            if (score < bestScore) {
                bestScore = score
                best = value
            }
        }
        return best
    }

    private fun distance(aStart: Int, aEnd: Int, bStart: Int, bEnd: Int): Int {
        return when {
            bStart >= aEnd -> bStart - aEnd
            aStart >= bEnd -> aStart - bEnd
            else -> 0
        }
    }

    private fun isDateLike(value: String): Boolean {
        if (value.length == 4) {
            val n = value.toInt()
            return n in 1300..1500 || n in 1900..2100
        }
        if (value.length == 8) {
            val y = value.substring(0, 4).toInt()
            val mo = value.substring(4, 6).toInt()
            val d = value.substring(6, 8).toInt()
            return (y in 1300..1500 || y in 1900..2100) && mo in 1..12 && d in 1..31
        }
        return false
    }

    private fun isRejected(norm: String, value: String, start: Int, end: Int): Boolean {
        val before = norm.substring(maxOf(0, start - BEFORE_WINDOW), start).lowercase()
        val after = norm.substring(end, minOf(norm.length, end + AFTER_WINDOW)).lowercase()

        if (BEFORE_REJECT_WORDS.any { before.contains(it) }) return true
        if (AFTER_REJECT_WORDS.any { after.contains(it) }) return true

        // Part of a grouped card number like "6104 3377 1234 5678".
        if (value.length == 4) {
            val beforeChunk = norm.substring(maxOf(0, start - 5), start)
            val afterChunk = norm.substring(end, minOf(norm.length, end + 5))
            if (GROUPED_BEFORE_REGEX.containsMatchIn(beforeChunk) ||
                GROUPED_AFTER_REGEX.containsMatchIn(afterChunk)
            ) {
                return true
            }
        }
        return false
    }
}
