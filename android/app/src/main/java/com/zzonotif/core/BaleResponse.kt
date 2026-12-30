package com.zzonotif.core

/** How a Bale Bot API attempt ended, from the queue's point of view. */
enum class FailureKind {
    NONE,
    /** Network error, timeout, 408 or 5xx: worth retrying with backoff. */
    RETRYABLE,
    /** 400/401/403/404 etc.: retrying unchanged will fail again (bad token/chat). */
    PERMANENT,
    /** HTTP 429: retry only after the server-provided delay. */
    RATE_LIMITED
}

data class BaleOutcome(
    val kind: FailureKind,
    val retryAfterMs: Long = 0L
) {
    val ok: Boolean get() = kind == FailureKind.NONE
}

/**
 * Pure classification of a Bale (Telegram-style) Bot API response so the queue
 * can tell "try again later" apart from "fix your token first" and honour
 * 429 `retry_after` instead of hammering the API.
 */
object BaleResponse {

    const val DEFAULT_RETRY_AFTER_MS = 30_000L
    const val MAX_RETRY_AFTER_MS = 300_000L

    /**
     * @param httpCode HTTP status code.
     * @param okFlag `ok` field of the JSON body, or null if the body was not JSON.
     * @param errorCode `error_code` field of the JSON body (0 if absent). Bale can
     *   return HTTP 200 with `{"ok":false,"error_code":401,...}`.
     * @param retryAfterSec `parameters.retry_after` / `Retry-After` header, seconds.
     */
    fun classify(
        httpCode: Int,
        okFlag: Boolean?,
        errorCode: Int = 0,
        retryAfterSec: Long? = null
    ): BaleOutcome {
        if (httpCode in 200..299 && okFlag != false) {
            return BaleOutcome(FailureKind.NONE)
        }
        val code = if (httpCode in 200..299 && errorCode > 0) errorCode else httpCode
        return when {
            code == 429 -> BaleOutcome(
                FailureKind.RATE_LIMITED,
                retryAfterMs = (retryAfterSec ?: 0L)
                    .times(1000L)
                    .coerceIn(1000L, MAX_RETRY_AFTER_MS)
                    .let { if (retryAfterSec == null) DEFAULT_RETRY_AFTER_MS else it }
            )
            code == 408 || code in 500..599 || code in 300..399 ->
                BaleOutcome(FailureKind.RETRYABLE)
            code in 400..499 -> BaleOutcome(FailureKind.PERMANENT)
            else -> BaleOutcome(FailureKind.RETRYABLE)
        }
    }
}
