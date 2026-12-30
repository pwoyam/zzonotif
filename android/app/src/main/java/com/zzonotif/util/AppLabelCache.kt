package com.zzonotif.util

import android.content.Context
import java.util.concurrent.ConcurrentHashMap

/** Caches application display labels in memory so PackageManager isn't hit per notification. */
object AppLabelCache {

    private val cache = ConcurrentHashMap<String, String>()

    fun label(context: Context, packageName: String): String {
        cache[packageName]?.let { return it }
        val resolved = try {
            val pm = context.applicationContext.packageManager
            val info = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(info).toString().ifBlank { packageName }
        } catch (_: Exception) {
            packageName
        }
        cache[packageName] = resolved
        return resolved
    }
}
