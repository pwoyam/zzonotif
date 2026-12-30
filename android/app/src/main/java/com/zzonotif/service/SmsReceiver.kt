package com.zzonotif.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.provider.Telephony
import com.zzonotif.core.DedupCache
import com.zzonotif.core.OtpExtractor
import com.zzonotif.core.RelayEvent
import com.zzonotif.data.Prefs
import com.zzonotif.relay.RelayPipeline
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Receives SMS_RECEIVED broadcasts, stitches multipart PDUs per sender and relays them.
 * The durable queue + safety worker in [RelayPipeline] cover the case where the
 * process is killed after goAsync() times out mid-send.
 */
class SmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (messages.isEmpty()) return

        // Stitch multipart SMS PDUs per sender, preserving order, and keep each
        // sender's own timestamp (a broadcast can carry several senders).
        val groups = LinkedHashMap<String, StringBuilder>()
        val timestamps = HashMap<String, Long>()
        for (m in messages) {
            val sender = (m.originatingAddress ?: m.displayOriginatingAddress ?: "ناشناس").trim()
            val part = m.displayMessageBody ?: m.messageBody ?: ""
            groups.getOrPut(sender) { StringBuilder() }.append(part)
            val ts = m.timestampMillis
            if (ts > (timestamps[sender] ?: 0L)) timestamps[sender] = ts
        }

        val pending = goAsync()
        val appContext = context.applicationContext

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val settings = Prefs.load(appContext)
                for ((sender, builder) in groups) {
                    // One sender failing must not drop the remaining senders.
                    try {
                        val body = builder.toString().trim()
                        if (body.isEmpty()) continue

                        // Dual-SIM / carrier re-delivery can broadcast the same
                        // SMS twice; notifications already dedup, SMS now does too.
                        val key = DedupCache.sha256Hex("sms|$sender|${body.length}|${body.take(512)}")
                        if (dedup.isDuplicate(key, SystemClock.elapsedRealtime())) continue

                        val otp = OtpExtractor.extract(body)
                        if (settings.otpOnlySms && otp == null) continue
                        val ts = timestamps[sender]?.takeIf { it > 0L }
                            ?: System.currentTimeMillis()
                        RelayPipeline.process(
                            appContext,
                            RelayEvent(
                                source = "sms",
                                appName = "پیامک",
                                title = sender,
                                text = body,
                                otp = otp,
                                timestamp = ts
                            )
                        )
                    } catch (_: Throwable) {
                        // Swallow per-sender: never leak SMS contents into logs.
                    }
                }
            } catch (_: Throwable) {
                // Swallow: never leak SMS contents into logs.
            } finally {
                try {
                    pending.finish()
                } catch (_: Throwable) {
                }
            }
        }
    }

    companion object {
        private val dedup = DedupCache(maxSize = 64, windowMs = 30_000L)
    }
}
