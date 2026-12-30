package com.zzonotif.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.zzonotif.core.DedupCache
import com.zzonotif.core.OtpExtractor
import com.zzonotif.core.RelayEvent
import com.zzonotif.core.RelaySigner
import com.zzonotif.data.Prefs
import com.zzonotif.relay.RelayPipeline
import com.zzonotif.util.AppLabelCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Receives posted notifications, applies fast filters (own package, ongoing/silent/group
 * summary, app allow/block list, 5s dedup) and hands them to the relay pipeline.
 */
class NotificationRelayService : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        try {
            handle(sbn)
        } catch (_: Throwable) {
            // Never crash the listener, never log message contents.
        }
    }

    private fun handle(sbn: StatusBarNotification) {
        val pkg = sbn.packageName ?: return
        if (pkg == packageName) return

        val settings = Prefs.load(applicationContext)
        if (settings.smsOnly) return

        val n = sbn.notification ?: return
        val extras = n.extras ?: return
        val flags = n.flags

        if (settings.ignoreOngoingSilent) {
            if ((flags and Notification.FLAG_ONGOING_EVENT) != 0) return
            if ((flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
            // Progress notifications (downloads, uploads, timers).
            if (extras.containsKey(Notification.EXTRA_PROGRESS_MAX)) return
            // Low-importance silent notifications (no sound, no vibration).
            val noSound = n.sound == null
            val noVibrate = n.vibrate == null || n.vibrate!!.isEmpty()
            if (noSound && noVibrate && n.priority <= Notification.PRIORITY_LOW) return
        }

        // App filter (O(1) set lookup).
        val inList = settings.filterApps.contains(pkg)
        if (settings.allowlistMode) {
            if (!inList) return
        } else {
            if (inList) return
        }

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim()
        val normalText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim()
        val text = (if (!bigText.isNullOrEmpty()) bigText else normalText).orEmpty()
        if (title.isEmpty() && text.isEmpty()) return

        // Bounded dedup: SHA-256(pkg|title|text) within 5 seconds.
        val key = RelaySigner.sha256Hex("$pkg|$title|$text")
        if (dedup.isDuplicate(key)) return

        val appName = AppLabelCache.label(applicationContext, pkg)
        val otp = OtpExtractor.extract("$title\n$text")
        val event = RelayEvent(
            source = "notification",
            appName = appName,
            title = title,
            text = text,
            otp = otp,
            timestamp = sbn.postTime
        )
        scope.launch {
            RelayPipeline.process(applicationContext, event)
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private val dedup = DedupCache(maxSize = 128, windowMs = 5000L)
    }
}
