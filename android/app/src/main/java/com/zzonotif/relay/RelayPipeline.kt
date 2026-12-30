package com.zzonotif.relay

import android.content.Context
import com.zzonotif.core.FailureKind
import com.zzonotif.core.RelayEvent
import com.zzonotif.data.ActivityLog
import com.zzonotif.data.Prefs
import com.zzonotif.data.QueueStore
import kotlinx.coroutines.CancellationException

/**
 * Durable pipeline: enqueue → immediate dispatch → remove on success, otherwise
 * keep in the offline queue and schedule a WorkManager retry.
 *
 * A delayed "safety" worker is scheduled right after enqueueing, before the
 * immediate attempt: if the process is killed mid-send (SMS goAsync timeout,
 * OEM RAM cleaner), the queued item still gets retried instead of sitting in
 * the queue until the next event/boot/save. The 30s delay matches the first
 * backoff step, so it doubles as the normal failure retry; on success it
 * wakes once, finds an empty queue and exits.
 */
object RelayPipeline {

    private const val MAX_BODY_CHARS = 4000
    private const val MAX_TITLE_CHARS = 300
    private const val PERMANENT_PARK_MS = 6 * 60 * 60 * 1000L

    suspend fun process(context: Context, event: RelayEvent) {
        val appContext = context.applicationContext
        val settings = Prefs.load(appContext)

        // Bound notification big-text, but NEVER truncate SMS: a bank SMS
        // must forward complete. Long SMS is split into sequential Bale
        // parts by MessageFormatter.balePlainParts instead of being cut.
        val bounded = event.copy(
            title = event.title.take(MAX_TITLE_CHARS),
            text = if (event.source == "sms") event.text else event.text.take(MAX_BODY_CHARS)
        )

        if (!RelayDispatcher.hasChannel(settings)) {
            // Nothing configured (or Bale disabled): don't accumulate a useless
            // queue. Record SMS drops so History explains the silence instead
            // of looking broken (notifications would flood the 30-entry log).
            if (bounded.source == "sms") {
                recordSafely(appContext, bounded, DispatchResult(false, false, "no_channel"), settings)
            }
            return
        }

        val id = try {
            QueueStore.add(appContext, bounded)
        } catch (_: Exception) {
            -1L // DB unavailable: still try the direct send below.
        }
        if (id > 0) RelayWorker.scheduleSafety(appContext)

        val result = try {
            // No withTimeout here: OkHttp's 10s callTimeout already bounds the
            // attempt, and a shorter coroutine timeout used to "fail" sends
            // that then actually delivered, causing duplicate retries.
            RelayDispatcher.dispatch(settings, bounded)
        } catch (e: CancellationException) {
            if (id > 0) RelayWorker.schedule(appContext)
            throw e
        } catch (e: Exception) {
            DispatchResult(
                attempted = true, ok = false,
                detail = e.javaClass.simpleName, kind = FailureKind.RETRYABLE
            )
        }

        if (result.delivered) {
            if (id > 0) QueueStore.remove(appContext, id)
        } else if (id > 0) {
            when (result.kind) {
                FailureKind.RATE_LIMITED -> {
                    QueueStore.fail(appContext, id, result.retryAfterMs)
                    RelayWorker.scheduleDelayed(appContext, result.retryAfterMs)
                }
                FailureKind.PERMANENT -> {
                    // Bad token/chat: park it. It flushes on the next Save/boot
                    // (forced run) once the user fixes the settings, instead of
                    // burning battery on guaranteed failures.
                    QueueStore.fail(appContext, id, PERMANENT_PARK_MS)
                }
                else -> {
                    QueueStore.fail(appContext, id)
                    RelayWorker.schedule(appContext)
                }
            }
        }
        recordSafely(appContext, bounded, result, settings)
    }

    private fun recordSafely(
        context: Context,
        event: RelayEvent,
        result: DispatchResult,
        settings: com.zzonotif.data.AppSettings
    ) {
        try {
            ActivityLog.record(context, event, result, settings)
        } catch (_: Exception) {
            // Diagnostics must never abort the relay (e.g. remaining SMS senders).
        }
    }
}
