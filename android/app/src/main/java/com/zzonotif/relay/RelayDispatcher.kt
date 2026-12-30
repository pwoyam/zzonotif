package com.zzonotif.relay

import android.content.Context
import com.zzonotif.core.MessageFormatter
import com.zzonotif.core.RelayEvent
import com.zzonotif.core.RelaySigner
import com.zzonotif.data.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class DispatchResult(
    val baleAttempted: Boolean,
    val baleOk: Boolean,
    val telegramAttempted: Boolean,
    val telegramOk: Boolean,
    val fallbackUsed: Boolean,
    val detail: String = ""
) {
    val delivered: Boolean get() = baleOk || telegramOk

    fun statusLabel(): String {
        val parts = ArrayList<String>(2)
        if (telegramAttempted) parts.add(if (telegramOk) "تلگرام ✅" else "تلگرام ❌")
        if (baleAttempted) {
            parts.add(
                when {
                    baleOk && fallbackUsed -> "بله ✅ (فال‌بک)"
                    baleOk -> "بله ✅"
                    else -> "بله ❌"
                }
            )
        }
        if (parts.isEmpty()) return "کانال فعال نیست"
        val base = parts.joinToString(" | ")
        return if (delivered) base else "$base • در صف ⏳"
    }
}

/**
 * Sends events to Bale (direct Bot API) and/or the Cloudflare Worker (Telegram)
 * concurrently, with HMAC signing, strict timeouts, and auto-fallback to Bale.
 */
object RelayDispatcher {

    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    // Strict timeouts: connect 5s, read 8s, overall call 10s.
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    fun canBale(s: AppSettings): Boolean =
        s.baleToken.isNotBlank() && s.baleChatId.isNotBlank()

    fun canWorker(s: AppSettings): Boolean =
        s.telegramEnabled &&
            s.workerUrl.trim().startsWith("https://") &&
            s.relaySecret.isNotBlank()

    fun hasAnyChannel(s: AppSettings): Boolean =
        (s.baleEnabled && canBale(s)) || canWorker(s)

    suspend fun dispatch(settings: AppSettings, event: RelayEvent): DispatchResult = coroutineScope {
        val balePrimary = settings.baleEnabled && canBale(settings)
        val worker = canWorker(settings)
        if (!balePrimary && !worker) {
            return@coroutineScope DispatchResult(false, false, false, false, false, "no_channel")
        }

        val baleDeferred = if (balePrimary) {
            async(Dispatchers.IO) { safeSendBale(settings, event) }
        } else null
        val workerDeferred = if (worker) {
            async(Dispatchers.IO) { safeSendWorker(settings, event) }
        } else null

        val baleRes = baleDeferred?.await()
        val workerRes = workerDeferred?.await()

        var baleAttempted = balePrimary
        var baleOk = baleRes?.first ?: false
        val telegramAttempted = worker
        val telegramOk = workerRes?.first ?: false
        var fallbackUsed = false

        val details = ArrayList<String>(3)
        baleRes?.second?.let { details.add(it) }
        workerRes?.second?.let { details.add(it) }

        // Auto-fallback: Telegram failed and Bale credentials exist, even if Bale
        // wasn't the primary channel.
        if (worker && !telegramOk && settings.fallbackToBale && canBale(settings) && !balePrimary) {
            baleAttempted = true
            val fb = safeSendBale(settings, event.copy(fallback = true))
            if (fb.first) {
                baleOk = true
                fallbackUsed = true
            } else {
                fb.second?.let { details.add(it) }
            }
        }

        DispatchResult(
            baleAttempted = baleAttempted,
            baleOk = baleOk,
            telegramAttempted = telegramAttempted,
            telegramOk = telegramOk,
            fallbackUsed = fallbackUsed,
            detail = details.joinToString(",")
        )
    }

    private fun safeSendBale(settings: AppSettings, event: RelayEvent): Pair<Boolean, String?> {
        return try {
            Pair(sendBale(settings, event), null)
        } catch (e: Exception) {
            Pair(false, "bale:${e.javaClass.simpleName}")
        }
    }

    private fun safeSendWorker(settings: AppSettings, event: RelayEvent): Pair<Boolean, String?> {
        return try {
            Pair(sendWorker(settings, event), null)
        } catch (e: Exception) {
            Pair(false, "worker:${e.javaClass.simpleName}")
        }
    }

    private fun sendBale(settings: AppSettings, event: RelayEvent): Boolean {
        // Never log this URL: it contains the bot token.
        val url = "https://tapi.bale.ai/bot${settings.baleToken}/sendMessage"
        val payload = JSONObject()
            .put("chat_id", settings.baleChatId)
            .put("text", MessageFormatter.balePlain(event))
            .toString()
        val request = Request.Builder()
            .url(url)
            .post(payload.toRequestBody(JSON_MEDIA))
            .build()
        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) return false
            val body = resp.body?.string().orEmpty()
            return try {
                JSONObject(body).optBoolean("ok", true)
            } catch (_: Exception) {
                true
            }
        }
    }

    private fun sendWorker(settings: AppSettings, event: RelayEvent): Boolean {
        val payload = JSONObject()
            .put("source", event.source)
            .put("appName", event.appName)
            .put("title", event.title)
            .put("text", MessageFormatter.trimText(event.text))
            .put("otp", event.otp ?: JSONObject.NULL)
            .put("timestamp", event.timestamp)
            .toString()
        val ts = (System.currentTimeMillis() / 1000L).toString()
        val signature = RelaySigner.hmacSha256Hex(settings.relaySecret, "$ts.$payload")
        val url = settings.workerUrl.trim().trimEnd('/') + "/relay"
        val request = Request.Builder()
            .url(url)
            .header("X-Timestamp", ts)
            .header("X-Signature", signature)
            .post(payload.toRequestBody(JSON_MEDIA))
            .build()
        client.newCall(request).execute().use { resp ->
            return resp.isSuccessful
        }
    }

    suspend fun testBale(settings: AppSettings): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        if (!canBale(settings)) {
            return@withContext Pair(false, "توکن یا Chat ID بله خالی است")
        }
        val event = RelayEvent(
            source = "notification",
            appName = "zzoNotif",
            title = "تست اتصال",
            text = "تست اتصال بله از zzoNotif ✅",
            otp = null,
            timestamp = System.currentTimeMillis()
        )
        try {
            if (sendBale(settings, event)) {
                Pair(true, "")
            } else {
                Pair(false, "بله پاسخ خطا داد — توکن و Chat ID را بررسی کن")
            }
        } catch (e: Exception) {
            Pair(false, "خطای شبکه: ${e.javaClass.simpleName}")
        }
    }

    suspend fun testTelegram(settings: AppSettings): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        if (!canWorker(settings)) {
            return@withContext Pair(false, "آدرس Worker (https) یا کلید مشترک خالی یا نامعتبر است")
        }
        val event = RelayEvent(
            source = "notification",
            appName = "zzoNotif",
            title = "تست اتصال",
            text = "تست اتصال تلگرام از zzoNotif ✅",
            otp = null,
            timestamp = System.currentTimeMillis()
        )
        try {
            if (sendWorker(settings, event)) {
                Pair(true, "")
            } else {
                Pair(false, "Worker پاسخ خطا داد — آدرس، کلید یا تنظیمات Worker را بررسی کن")
            }
        } catch (e: Exception) {
            Pair(false, "خطای شبکه: ${e.javaClass.simpleName}")
        }
    }
}
