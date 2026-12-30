package com.zzonotif.util

import android.content.Context

/**
 * Caches application display labels in memory so PackageManager isn't hit per
 * notification. Bounded LRU: the filter picker resolves every launcher app, and
 * an unbounded cache would retain all of them (plus every package that ever
 * posted a notification) for the process lifetime. Failed lookups are not
 * cached, so a transient PackageManager error does not pin the package name
 * as the label forever.
 */
object AppLabelCache {

    private const val MAX_ENTRIES = 256

    private val cache = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean {
            return size > MAX_ENTRIES
        }
    }

    fun label(context: Context, packageName: String): String {
        synchronized(cache) {
            cache[packageName]?.let { return it }
        }
        val resolved = try {
            val pm = context.applicationContext.packageManager
            val info = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(info).toString().ifBlank { packageName }
        } catch (_: Exception) {
            return packageName
        }
        synchronized(cache) {
            cache[packageName] = resolved
        }
        return resolved
    }
}
