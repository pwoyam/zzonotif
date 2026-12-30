package com.zzonotif.core

import java.security.MessageDigest

/**
 * Bounded LRU dedup cache: drops identical notifications arriving within [windowMs].
 * The window slides: every duplicate refreshes the timestamp, so a notification
 * reposted every few seconds (progress updates, sticky re-alerts) stays suppressed
 * instead of leaking through once per window.
 */
class DedupCache(
    maxSize: Int = 128,
    private val windowMs: Long = 5000L
) {
    private val maxSize: Int = maxSize.coerceAtLeast(1)

    private val entries = object : LinkedHashMap<String, Long>(this.maxSize, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean {
            return size > this@DedupCache.maxSize
        }
    }

    @Synchronized
    fun isDuplicate(key: String, now: Long = System.currentTimeMillis()): Boolean {
        val prev = entries[key]
        val duplicate = prev != null && now - prev in 0..windowMs
        // Always refresh: sliding window (also handles wall-clock jumps backwards,
        // where now - prev < 0 and the entry would otherwise stick forever).
        entries[key] = now
        return duplicate
    }

    @Synchronized
    fun clear() {
        entries.clear()
    }

    companion object {
        private const val HEX = "0123456789abcdef"

        // MessageDigest is not thread-safe; one per thread avoids getInstance()
        // provider lookups on every notification.
        private val digestLocal = object : ThreadLocal<MessageDigest>() {
            override fun initialValue(): MessageDigest = MessageDigest.getInstance("SHA-256")
        }

        /** SHA-256 hex digest: dedup keys never hold raw notification text. */
        fun sha256Hex(input: String): String {
            val digest = digestLocal.get()!!.digest(input.toByteArray(Charsets.UTF_8))
            val out = StringBuilder(digest.size * 2)
            for (b in digest) {
                val v = b.toInt() and 0xFF
                out.append(HEX[v ushr 4]).append(HEX[v and 0x0F])
            }
            return out.toString()
        }
    }
}
