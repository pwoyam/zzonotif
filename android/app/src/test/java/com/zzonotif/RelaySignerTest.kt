package com.zzonotif

import com.zzonotif.core.RelaySigner
import org.junit.Assert.assertEquals
import org.junit.Test

class RelaySignerTest {

    @Test
    fun hmacMatchesKnownVector() {
        assertEquals(
            "f7bc83f430538424b13298e6aa6fb143ef4d59a14946175997479dbc2d1a3cd8",
            RelaySigner.hmacSha256Hex("key", "The quick brown fox jumps over the lazy dog")
        )
    }

    @Test
    fun hmacSignsTimestampDotBody() {
        // Same construction the Worker verifies: HMAC(secret, "${timestamp}.${rawBody}")
        val sig = RelaySigner.hmacSha256Hex("secret", "1700000000.{\"a\":1}")
        assertEquals(64, sig.length)
        assertEquals(sig.lowercase(), sig)
    }

    @Test
    fun sha256MatchesKnownVector() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            RelaySigner.sha256Hex("abc")
        )
    }
}
