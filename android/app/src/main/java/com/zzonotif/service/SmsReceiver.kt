package com.zzonotif.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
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
 */
class SmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (messages.isEmpty()) return

        // Stitch multipart SMS PDUs per sender, preserving order.
        val groups = LinkedHashMap<String, StringBuilder>()
        var timestamp = 0L
        for (m in messages) {
            val sender = (m.originatingAddress ?: m.displayOriginatingAddress ?: "ناشناس").trim()
            val part = m.displayMessageBody ?: m.messageBody ?: ""
            groups.getOrPut(sender) { StringBuilder() }.append(part)
            if (m.timestampMillis > timestamp) timestamp = m.timestampMillis
        }
        if (timestamp <= 0L) timestamp = System.currentTimeMillis()
        val finalTimestamp = timestamp

        val pending = goAsync()
        val appContext = context.applicationContext

        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val settings = Prefs.load(appContext)
                for ((sender, builder) in groups) {
                    val body = builder.toString().trim()
                    if (body.isEmpty()) continue
                    val otp = OtpExtractor.extract(body)
                    if (settings.otpOnlySms && otp == null) continue
                    val event = RelayEvent(
                        source = "sms",
                        appName = "پیامک",
                        title = sender,
                        text = body,
                        otp = otp,
                        timestamp = finalTimestamp
                    )
                    RelayPipeline.process(appContext, event)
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
}
