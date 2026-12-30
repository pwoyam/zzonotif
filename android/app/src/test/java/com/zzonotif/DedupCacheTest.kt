package com.zzonotif

import com.zzonotif.core.DedupCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DedupCacheTest {

    @Test
    fun sameKeyWithinWindowIsDuplicate() {
        val cache = DedupCache(maxSize = 8, windowMs = 5000)
        assertFalse(cache.isDuplicate("k1", 1000))
        assertTrue(cache.isDuplicate("k1", 2000))
        assertTrue(cache.isDuplicate("k1", 6000))
    }

    @Test
    fun sameKeyAfterWindowIsAllowed() {
        val cache = DedupCache(maxSize = 8, windowMs = 5000)
        assertFalse(cache.isDuplicate("k1", 1000))
        assertFalse(cache.isDuplicate("k1", 7000))
    }

    @Test
    fun differentKeysAreIndependent() {
        val cache = DedupCache(maxSize = 8, windowMs = 5000)
        assertFalse(cache.isDuplicate("k1", 1000))
        assertFalse(cache.isDuplicate("k2", 1000))
    }

    @Test
    fun cacheIsBoundedByMaxSize() {
        val cache = DedupCache(maxSize = 2, windowMs = 5000)
        assertFalse(cache.isDuplicate("a", 0))
        assertFalse(cache.isDuplicate("b", 1))
        assertFalse(cache.isDuplicate("c", 2)) // evicts "a" (LRU)
        assertFalse(cache.isDuplicate("a", 3)) // "a" was evicted → not duplicate
        assertTrue(cache.isDuplicate("c", 4))
    }

    @Test
    fun windowSlidesOnDuplicates() {
        val cache = DedupCache(maxSize = 8, windowMs = 5000)
        assertFalse(cache.isDuplicate("k1", 0))
        assertTrue(cache.isDuplicate("k1", 4000))
        // 8s after the first, but only 4s after the last duplicate: still dup.
        assertTrue(cache.isDuplicate("k1", 8000))
        assertFalse(cache.isDuplicate("k1", 14000))
    }

    @Test
    fun zeroMaxSizeDoesNotCrash() {
        val cache = DedupCache(maxSize = 0, windowMs = 5000)
        assertFalse(cache.isDuplicate("k1", 0))
    }

    @Test
    fun sha256MatchesKnownVector() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            DedupCache.sha256Hex("abc")
        )
    }
}
