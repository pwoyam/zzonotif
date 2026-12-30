package com.zzonotif.core

/**
 * Pure Kotlin OTP extraction. Normalizes Persian (۰-۹) and Arabic-Indic (٠-٩) digits
 * and Arabic ي/ك spellings, finds 4–8 digit codes (including grouped forms like
 * "123 456") near OTP keywords and rejects dates, phone numbers, amounts,
 * postal/national codes and card-number groups.
 */
object OtpExtractor {

    // کد پستی/ملی/اقتصادی/رهگیری and رمز عبور are not OTP keywords.
    private val KEYWORD_REGEX = Regex(
        "(?i)(?:\\b(?:code|otp|pin|passcode|verification|verify|password|authentication|one[- ]time)\\b" +
            "|کد(?!\\s*(?:پستی|ملی|اقتصادی|رهگیری|شناسایی|کاربری))" +
            "|رمز(?!\\s*عبور)|تایید|تأیید|ورود|اعتبارسنجی|یکبار\\s*مصرف|یک‌بار\\s*مصرف)"
    )
    private val NUMBER_REGEX = Regex("(?<!\\d)(\\d{4,8})(?!\\d)")
    // Grouped code: "123 456", "12-34", "1234 5678" (total 4–8 digits).
    private val GROUPED_CODE_REGEX = Regex("(?<!\\d)(\\d{2,4})[ \\-](\\d{2,4})(?!\\d)")
    private val GROUPED_BEFORE_REGEX = Regex("\\d{2,4}[ -]$")
    private val GROUPED_AFTER_REGEX = Regex("^[ -]\\d{2,4}")

    private const val KEYWORD_WINDOW = 64
    private const val BEFORE_WINDOW = 14
    private const val AFTER_WINDOW = 8
    private const val MAX_INPUT = 2000

    private val BEFORE_REJECT_WORDS = listOf(
        "مبلغ", "کارت", "پیگیری", "سفارش", "تاریخ", "سال", "پستی", "شناسه", "قبض",
        "amount", "balance", "card", "tracking", "order", "date", "year"
    )
    private val AFTER_REJECT_WORDS = listOf(
        "تومان", "ریال", "toman", "rial", "irr", "irt"
    )

    /** Converts Persian and Arabic-Indic digits to Latin digits. */
    fun normalizeDigits(input: String): String {
        if (input.isEmpty()) return input
        // Fast path: most messages are already Latin digits; avoid the copy.
        var needsWork = false
        for (ch in input) {
            if (ch in '۰'..'۹' || ch in '٠'..'٩') {
                needsWork = true
                break
            }
        }
        if (!needsWork) return input
        val sb = StringBuilder(input.length)
        for (ch in input) {
            val mapped = when (ch) {
                in '۰'..'۹' -> ('0' + (ch - '۰'))
                in '٠'..'٩' -> ('0' + (ch - '٠'))
                else -> ch
            }
            sb.append(mapped)
        }
        return sb.toString()
    }

    /** Arabic-script spellings some senders use (ي/ك/ى) → Persian ی/ک. */
    private fun normalizeLetters(input: String): String {
        if (input.none { it == 'ي' || it == 'ك' || it == 'ى' }) return input
        val sb = StringBuilder(input.length)
        for (ch in input) {
            sb.append(
                when (ch) {
                    'ي', 'ى' -> 'ی'
                    'ك' -> 'ک'
                    else -> ch
                }
            )
        }
        return sb.toString()
    }

    /** Returns the most likely OTP code (Latin digits), or null. */
    fun extract(text: String): String? {
        if (text.isBlank()) return null
        // Bound the work: OTPs live at the start of the message; a huge
        // notification body must not turn into an O(n·m) regex scan.
        val norm = normalizeLetters(normalizeDigits(text.take(MAX_INPUT)))

        val keywords = KEYWORD_REGEX.findAll(norm).map { it.range }.toList()
        if (keywords.isEmpty()) return null

        var best: String? = null
        var bestScore = Int.MAX_VALUE

        fun consider(value: String, start: Int, end: Int, grouped: Boolean) {
            val kwDist = keywords.minOf { kr -> distance(kr.first, kr.last + 1, start, end) }
            if (kwDist > KEYWORD_WINDOW) return
            // A year-like 4-digit value glued to the keyword ("کد: 1403",
            // "code: 2026") is a real OTP ~4% of the time; only reject
            // year/date shapes when they are not immediately after a keyword.
            if (kwDist > 4 && isDateLike(value)) return
            if (isRejected(norm, value, start, end, grouped)) return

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

        // Grouped codes first; plain matches inside a group are its halves,
        // not independent candidates (e.g. "1234 5678" must not yield "1234").
        val groupedRanges = ArrayList<IntRange>()
        for (m in GROUPED_CODE_REGEX.findAll(norm)) {
            val joined = m.groupValues[1] + m.groupValues[2]
            if (joined.length !in 4..8) continue
            groupedRanges.add(m.range)
            consider(joined, m.range.first, m.range.last + 1, grouped = true)
        }

        for (m in NUMBER_REGEX.findAll(norm)) {
            if (groupedRanges.any { m.range.first >= it.first && m.range.last <= it.last }) {
                continue
            }
            consider(m.groupValues[1], m.range.first, m.range.last + 1, grouped = false)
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

    private fun isRejected(norm: String, value: String, start: Int, end: Int, grouped: Boolean): Boolean {
        val before = norm.substring(maxOf(0, start - BEFORE_WINDOW), start).lowercase()
        val after = norm.substring(end, minOf(norm.length, end + AFTER_WINDOW)).lowercase()

        if (BEFORE_REJECT_WORDS.any { before.contains(it) }) return true
        if (AFTER_REJECT_WORDS.any { after.contains(it) }) return true

        // Part of a longer grouped number (card "6104 3377 1234 5678",
        // phone "0912 345 6789"): another digit group touches this one.
        if (!grouped && value.length != 4) return false
        val beforeChunk = norm.substring(maxOf(0, start - 5), start)
        val afterChunk = norm.substring(end, minOf(norm.length, end + 5))
        if (GROUPED_BEFORE_REGEX.containsMatchIn(beforeChunk) ||
            GROUPED_AFTER_REGEX.containsMatchIn(afterChunk)
        ) {
            return true
        }
        return false
    }
}
