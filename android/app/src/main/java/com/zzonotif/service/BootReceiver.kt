package com.zzonotif.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.zzonotif.data.QueueStore
import com.zzonotif.relay.RelayWorker

/** Resumes queued retries after reboot or app update. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == "android.intent.action.QUICKBOOT_POWERON"
        ) {
            try {
                if (QueueStore.count(context) > 0) {
                    RelayWorker.runNow(context)
                }
            } catch (_: Throwable) {
            }
        }
    }
}
