package com.zzonotif.core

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
}
