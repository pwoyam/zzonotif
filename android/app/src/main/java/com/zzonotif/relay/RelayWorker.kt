package com.zzonotif.relay

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.zzonotif.data.ActivityLog
import com.zzonotif.data.Prefs
import com.zzonotif.data.QueueStore
import java.util.concurrent.TimeUnit

/** Retries queued events with exponential backoff; requires network connectivity. */
class RelayWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val settings = Prefs.load(ctx)
        if (!RelayDispatcher.hasChannel(settings)) return Result.success()

        val items = QueueStore.all(ctx)
        if (items.isEmpty()) return Result.success()

        var failed = 0
        for (item in items) {
            val result = try {
                RelayDispatcher.dispatch(settings, item.event)
            } catch (e: Exception) {
                DispatchResult(attempted = true, ok = false, detail = e.javaClass.simpleName)
            }
            if (result.delivered) {
                QueueStore.remove(ctx, item.id)
                ActivityLog.record(ctx, item.event, result, settings)
            } else {
                QueueStore.fail(ctx, item.id)
                failed++
            }
        }
        return if (failed > 0 && runAttemptCount < 6) Result.retry() else Result.success()
    }

    companion object {
        private const val WORK_NAME = "zzonotif-queue-retry"

        private fun constraints(): Constraints =
            Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

        /** Schedules a retry with exponential backoff (30s, 60s, 120s, ...). */
        fun schedule(context: Context) {
            try {
                val request = OneTimeWorkRequestBuilder<RelayWorker>()
                    .setConstraints(constraints())
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                    .addTag(WORK_NAME)
                    .build()
                WorkManager.getInstance(context.applicationContext)
                    .enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.KEEP, request)
            } catch (_: Throwable) {
            }
        }

        /** Triggers an immediate flush (used after saving settings or boot). */
        fun runNow(context: Context) {
            try {
                val request = OneTimeWorkRequestBuilder<RelayWorker>()
                    .setConstraints(constraints())
                    .addTag(WORK_NAME)
                    .build()
                WorkManager.getInstance(context.applicationContext)
                    .enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request)
            } catch (_: Throwable) {
            }
        }
    }
}
