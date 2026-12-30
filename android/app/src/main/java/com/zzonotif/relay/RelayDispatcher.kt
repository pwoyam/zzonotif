package com.zzonotif.relay

import com.zzonotif.core.MessageFormatter
import com.zzonotif.core.RelayEvent
import com.zzonotif.data.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class DispatchResult(
    val attempted: Boolean,
    val ok: Boolean,
    val detail: String = ""
) {
    val delivered: Boolean get() = ok

    fun statusLabel(): String = when {
        !attempted -> "کانال فعال نیست"
        ok -> "بله ✅"
        else -> "بله ❌ • در صف ⏳"
    }
}

/** Sends events directly to the Bale Bot API with strict timeouts. */
object RelayDispatcher {

    private const val BALE_API_BASE = "https://tapi.bale.ai"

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

    fun hasChannel(s: AppSettings): Boolean = s.baleEnabled && canBale(s)

    suspend fun dispatch(settings: AppSettings, event: RelayEvent): DispatchResult =
        withContext(Dispatchers.IO) {
            if (!hasChannel(settings)) {
                return@withContext DispatchResult(attempted = false, ok = false, detail = "no_channel")
            }
            try {
                if (sendBale(settings, event)) {
                    DispatchResult(attempted = true, ok = true)
                } else {
                    DispatchResult(attempted = true, ok = false, detail = "bale:rejected")
                }
            } catch (e: Exception) {
                DispatchResult(attempted = true, ok = false, detail = "bale:${e.javaClass.simpleName}")
            }
        }

    private fun sendBale(settings: AppSettings, event: RelayEvent): Boolean {
        // Never log this URL: it contains the bot token.
        val url = "$BALE_API_BASE/bot${settings.baleToken}/sendMessage"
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
}
