package com.zzonotif.relay

import android.content.Context
import com.zzonotif.core.RelayEvent
import com.zzonotif.data.ActivityLog
import com.zzonotif.data.Prefs
import com.zzonotif.data.QueueStore
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/**
 * Durable pipeline: enqueue → immediate dispatch → remove on success, otherwise
 * keep in the offline queue and schedule a WorkManager retry.
 */
object RelayPipeline {

    private const val DISPATCH_TIMEOUT_MS = 9000L

    suspend fun process(context: Context, event: RelayEvent) {
        val appContext = context.applicationContext
        val settings = Prefs.load(appContext)

        if (!RelayDispatcher.hasChannel(settings)) {
            // Nothing configured (or Bale disabled): don't accumulate a useless queue.
            return
        }

        val id = QueueStore.add(appContext, event)

        val result = try {
            withTimeout(DISPATCH_TIMEOUT_MS) {
                RelayDispatcher.dispatch(settings, event)
            }
        } catch (_: TimeoutCancellationException) {
            DispatchResult(attempted = true, ok = false, detail = "timeout")
        } catch (e: Exception) {
            DispatchResult(attempted = true, ok = false, detail = e.javaClass.simpleName)
        }

        if (result.delivered) {
            QueueStore.remove(appContext, id)
        } else {
            RelayWorker.schedule(appContext)
        }
        ActivityLog.record(appContext, event, result, settings)
    }
}
