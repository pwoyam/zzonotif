package com.zzonotif.service

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.NotificationListenerService.RankingMap
import android.service.notification.StatusBarNotification
import com.zzonotif.core.DedupCache
import com.zzonotif.core.OtpExtractor
import com.zzonotif.core.RelayEvent
import com.zzonotif.data.Prefs
import com.zzonotif.relay.RelayDispatcher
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
 *
 * The callback runs on the main thread, so it only does cheap checks against the
 * cached settings; label resolution (PackageManager IPC), OTP extraction and the
 * pipeline run on a background dispatcher.
 */
class NotificationRelayService : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        handleSafely(sbn, null)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?, rankingMap: RankingMap?) {
        handleSafely(sbn, rankingMap)
    }

    private fun handleSafely(sbn: StatusBarNotification?, rankingMap: RankingMap?) {
        if (sbn == null) return
        try {
            handle(sbn, rankingMap)
        } catch (_: Throwable) {
            // Never crash the listener, never log message contents.
        }
    }

    private fun handle(sbn: StatusBarNotification, rankingMap: RankingMap?) {
        val pkg = sbn.packageName ?: return
        if (pkg == packageName) return

        val settings = Prefs.load(applicationContext)
        if (settings.smsOnly) return
        if (!RelayDispatcher.hasChannel(settings)) return

        val n = sbn.notification ?: return
        val extras = n.extras ?: return
        val flags = n.flags

        if (settings.ignoreOngoingSilent) {
            if ((flags and Notification.FLAG_ONGOING_EVENT) != 0) return
            if ((flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
            // In-progress notifications (downloads, uploads, timers). A finished
            // progress bar (progress >= max) is a real event, keep it.
            val progressMax = extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
            val progress = extras.getInt(Notification.EXTRA_PROGRESS, 0)
            val indeterminate = extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false)
            if (indeterminate || (progressMax > 0 && progress < progressMax)) return
            // Silent/low-importance: channel importance (via RankingMap) is the
            // truth on modern Android; n.priority is a legacy hint most apps
            // leave at default even for silent channels.
            val importance = rankingMap?.let { map ->
                val ranking = Ranking()
                if (map.getRanking(sbn.key, ranking)) ranking.importance else null
            }
            if (importance != null) {
                if (importance <= NotificationManager.IMPORTANCE_LOW) return
            } else {
                val noSound = n.sound == null
                val noVibrate = n.vibrate == null || n.vibrate!!.isEmpty()
                if (noSound && noVibrate && n.priority <= Notification.PRIORITY_LOW) return
            }
        }

        // App filter (O(1) set lookup).
        val inList = settings.filterApps.contains(pkg)
        if (settings.allowlistMode) {
            if (!inList) return
        } else {
            if (inList) return
        }

        val title = (
            extras.getCharSequence(Notification.EXTRA_TITLE)
                ?: extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)
            )?.toString()?.trim().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim()
        val normalText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim()
        // InboxStyle (e.g. Gmail) puts the lines in EXTRA_TEXT_LINES and only a
        // summary in EXTRA_TEXT; MessagingStyle summaries land in EXTRA_SUB_TEXT.
        val linesText = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.mapNotNull { it?.toString()?.trim()?.ifBlank { null } }
            ?.joinToString("\n")
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim()
        val text = listOf(bigText, linesText, normalText, subText)
            .firstOrNull { !it.isNullOrEmpty() }
            .orEmpty()
        if (title.isEmpty() && text.isEmpty()) return

        // Bounded dedup: SHA-256(pkg|title|text) within 5 seconds. Hash only a
        // prefix + length so a huge big-text is not copied/hashed in full, and
        // use the monotonic clock so wall-clock changes cannot break the window.
        val key = DedupCache.sha256Hex("$pkg|$title|${text.length}|${text.take(512)}")
        if (dedup.isDuplicate(key, SystemClock.elapsedRealtime())) return

        val postTime = sbn.postTime
        scope.launch {
            val appName = AppLabelCache.label(applicationContext, pkg)
            val otp = OtpExtractor.extract("$title\n$text")
            RelayPipeline.process(
                applicationContext,
                RelayEvent(
                    source = "notification",
                    appName = appName,
                    title = title,
                    text = text,
                    otp = otp,
                    timestamp = postTime
                )
            )
        }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        // OEMs sometimes drop the listener binding; ask the system to rebind
        // instead of silently forwarding nothing until the next reboot.
        try {
            requestRebind(ComponentName(this, NotificationRelayService::class.java))
        } catch (_: Exception) {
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
