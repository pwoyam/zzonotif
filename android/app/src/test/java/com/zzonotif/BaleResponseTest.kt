package com.zzonotif

import com.zzonotif.core.BaleResponse
import com.zzonotif.core.FailureKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BaleResponseTest {

    @Test
    fun successOk() {
        assertTrue(BaleResponse.classify(200, okFlag = true).ok)
        assertTrue(BaleResponse.classify(200, okFlag = null).ok)
    }

    @Test
    fun http200WithOkFalseUsesErrorCode() {
        val outcome = BaleResponse.classify(200, okFlag = false, errorCode = 401)
        assertEquals(FailureKind.PERMANENT, outcome.kind)
    }

    @Test
    fun permanentClientErrors() {
        for (code in listOf(400, 401, 403, 404)) {
            assertEquals(
                "code $code",
                FailureKind.PERMANENT,
                BaleResponse.classify(code, okFlag = false).kind
            )
        }
    }

    @Test
    fun retryableServerErrors() {
        for (code in listOf(408, 500, 502, 503)) {
            assertEquals(
                "code $code",
                FailureKind.RETRYABLE,
                BaleResponse.classify(code, okFlag = false).kind
            )
        }
    }

    @Test
    fun rateLimitedHonoursRetryAfter() {
        val outcome = BaleResponse.classify(429, okFlag = false, retryAfterSec = 45)
        assertEquals(FailureKind.RATE_LIMITED, outcome.kind)
        assertEquals(45_000L, outcome.retryAfterMs)
    }

    @Test
    fun rateLimitedDefaultsAndCapsRetryAfter() {
        assertEquals(
            BaleResponse.DEFAULT_RETRY_AFTER_MS,
            BaleResponse.classify(429, okFlag = false).retryAfterMs
        )
        assertEquals(
            BaleResponse.MAX_RETRY_AFTER_MS,
            BaleResponse.classify(429, okFlag = false, retryAfterSec = 86_400).retryAfterMs
        )
    }
}
