package com.zzonotif.relay

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.zzonotif.core.FailureKind
import com.zzonotif.data.ActivityLog
import com.zzonotif.data.Prefs
import com.zzonotif.data.QueueStore
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

/**
 * Retries queued events with exponential backoff; requires network connectivity.
 *
 * Battery/rate-limit guards: at most [BATCH] items per round and [MAX_ROUNDS]
 * rounds per run (WorkManager's ~10min limit), the batch stops early on
 * repeated network failures, on 429 (honouring retry_after) and on permanent
 * errors (bad token — every further item would fail the same way). Items that
 * exhaust [MAX_ATTEMPTS] are dropped with a history entry instead of retrying
 * until the 24h TTL; a forced flush (Save/boot) still tries parked items.
 */
class RelayWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val force = inputData.getBoolean(KEY_FORCE, false)
        val settings = Prefs.load(ctx)
        if (!RelayDispatcher.hasChannel(settings)) return Result.success()

        var retryableFailures = 0
        var rounds = 0
        // Items already attempted in this run: a failed item is due again
        // immediately (next_attempt = now) and must not be retried in a tight
        // loop within the same run — backoff happens between runs.
        val attemptedIds = HashSet<Long>()
        while (rounds < MAX_ROUNDS) {
            rounds++
            val items = QueueStore.all(ctx, limit = BATCH, force = force)
                .filter { it.id !in attemptedIds }
            if (items.isEmpty()) {
                if (retryableFailures > 0 && runAttemptCount < MAX_RUN_ATTEMPTS) {
                    return Result.retry()
                }
                // Nothing due; if items are parked briefly (429 retry_after),
                // wake when due. Long parks (permanent errors, 6h) must not
                // schedule wakeups — they flush on Save/boot (forced run).
                if (!force) {
                    QueueStore.earliestParkedDelayMs(ctx)?.let { delay ->
                        if (delay in 1..MAX_PARK_WAKEUP_MS) scheduleDelayed(ctx, delay)
                    }
                }
                return Result.success()
            }

            var progressed = false
            for (item in items) {
                attemptedIds.add(item.id)
                if (!force && item.attempts >= MAX_ATTEMPTS) {
                    QueueStore.remove(ctx, item.id)
                    recordSafely(
                        ctx, item.event,
                        DispatchResult(true, false, detail = "dropped", kind = FailureKind.PERMANENT),
                        settings
                    )
                    progressed = true
                    continue
                }

                val result = try {
                    RelayDispatcher.dispatch(settings, item.event)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    DispatchResult(
                        attempted = true, ok = false,
                        detail = e.javaClass.simpleName, kind = FailureKind.RETRYABLE
                    )
                }

                when {
                    result.delivered -> {
                        QueueStore.remove(ctx, item.id)
                        recordSafely(ctx, item.event, result, settings)
                        progressed = true
                    }
                    result.kind == FailureKind.RATE_LIMITED -> {
                        QueueStore.fail(ctx, item.id, result.retryAfterMs)
                        scheduleDelayed(ctx, result.retryAfterMs)
                        return Result.success()
                    }
                    result.kind == FailureKind.PERMANENT -> {
                        // Park this item. In a normal run stop here: the rest
                        // would fail identically (bad token/chat). In a forced
                        // flush keep going so one bad item cannot block the queue.
                        QueueStore.fail(ctx, item.id, PERMANENT_PARK_MS)
                        if (!force) return Result.success()
                        progressed = true
                    }
                    else -> {
                        QueueStore.fail(ctx, item.id)
                        retryableFailures++
                        if (retryableFailures >= MAX_CONSECUTIVE_FAILURES) {
                            return if (runAttemptCount < MAX_RUN_ATTEMPTS) {
                                Result.retry()
                            } else {
                                Result.success()
                            }
                        }
                    }
                }
            }
            // Loop to pick up items that arrived while this run was working
            // (their schedule() call is a no-op while unique work is running).
            if (!progressed) break
        }

        return if (retryableFailures > 0 && runAttemptCount < MAX_RUN_ATTEMPTS) {
            Result.retry()
        } else {
            Result.success()
        }
    }

    private fun recordSafely(
        context: Context,
        event: com.zzonotif.core.RelayEvent,
        result: DispatchResult,
        settings: com.zzonotif.data.AppSettings
    ) {
        try {
            ActivityLog.record(context, event, result, settings)
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val WORK_NAME = "zzonotif-queue-retry"
        private const val KEY_FORCE = "force"
        private const val BATCH = 20
        private const val MAX_ROUNDS = 5
        private const val MAX_ATTEMPTS = 12
        private const val MAX_RUN_ATTEMPTS = 10
        private const val MAX_CONSECUTIVE_FAILURES = 3
        private const val PERMANENT_PARK_MS = 6 * 60 * 60 * 1000L
        private const val SAFETY_DELAY_SEC = 30L
        private const val MAX_PARK_WAKEUP_MS = 10 * 60 * 1000L

        private fun constraints(): Constraints =
            Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

        private fun request(delayMs: Long = 0L, force: Boolean = false) =
            OneTimeWorkRequestBuilder<RelayWorker>()
                .setConstraints(constraints())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .setInputData(Data.Builder().putBoolean(KEY_FORCE, force).build())
                .apply {
                    if (delayMs > 0) setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                }
                .addTag(WORK_NAME)
                .build()

        private fun enqueue(context: Context, policy: ExistingWorkPolicy, delayMs: Long = 0L, force: Boolean = false) {
            try {
                WorkManager.getInstance(context.applicationContext)
                    .enqueueUniqueWork(WORK_NAME, policy, request(delayMs, force))
            } catch (_: Throwable) {
            }
        }

        /**
         * Delayed safety net scheduled at enqueue time (see RelayPipeline).
         * KEEP coalesces a burst of events into one wakeup.
         */
        fun scheduleSafety(context: Context) {
            enqueue(context, ExistingWorkPolicy.KEEP, delayMs = SAFETY_DELAY_SEC * 1000L)
        }

        /**
         * Schedules a retry with exponential backoff (30s, 60s, 120s, ...).
         * APPEND_OR_REPLACE (not KEEP) so a failure that happens while a worker
         * is already running still gets a follow-up run; the extra run finds an
         * empty/drained queue and exits immediately.
         */
        fun schedule(context: Context) {
            enqueue(context, ExistingWorkPolicy.APPEND_OR_REPLACE)
        }

        /** Schedules a retry after a server-provided delay (429 retry_after). */
        fun scheduleDelayed(context: Context, delayMs: Long) {
            enqueue(
                context, ExistingWorkPolicy.APPEND_OR_REPLACE,
                delayMs = delayMs.coerceIn(1000L, 6 * 60 * 60 * 1000L)
            )
        }

        /** Triggers an immediate forced flush (used after saving settings or boot). */
        fun runNow(context: Context) {
            enqueue(context, ExistingWorkPolicy.REPLACE, force = true)
        }
    }
}
