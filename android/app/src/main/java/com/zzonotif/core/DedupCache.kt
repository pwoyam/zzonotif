package com.zzonotif.core

import java.security.MessageDigest

/**
 * Bounded LRU dedup cache: drops identical notifications arriving within [windowMs].
 */
class DedupCache(
    private val maxSize: Int = 128,
    private val windowMs: Long = 5000L
) {
    private val entries = object : LinkedHashMap<String, Long>(maxSize, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean {
            return size > maxSize
        }
    }

    @Synchronized
    fun isDuplicate(key: String, now: Long = System.currentTimeMillis()): Boolean {
        val prev = entries[key]
        if (prev != null && now - prev in 0..windowMs) return true
        entries[key] = now
        return false
    }

    @Synchronized
    fun clear() {
        entries.clear()
    }

    companion object {
        private const val HEX = "0123456789abcdef"

        /** SHA-256 hex digest: dedup keys never hold raw notification text. */
        fun sha256Hex(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(input.toByteArray(Charsets.UTF_8))
            val out = StringBuilder(digest.size * 2)
            for (b in digest) {
                val v = b.toInt() and 0xFF
                out.append(HEX[v ushr 4]).append(HEX[v and 0x0F])
            }
            return out.toString()
        }
    }
}
