package com.zzonotif.relay

import com.zzonotif.core.BaleOutcome
import com.zzonotif.core.BaleResponse
import com.zzonotif.core.FailureKind
import com.zzonotif.core.MessageFormatter
import com.zzonotif.core.RelayEvent
import com.zzonotif.data.AppSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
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
    val detail: String = "",
    val kind: FailureKind = if (ok) FailureKind.NONE else FailureKind.RETRYABLE,
    val retryAfterMs: Long = 0L
) {
    val delivered: Boolean get() = ok

    fun statusLabel(): String = when {
        !attempted -> "کانال فعال نیست"
        ok -> "بله ✅"
        detail == "dropped" -> "بله ❌ • حذف از صف"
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
                val outcome = sendBale(settings, event)
                DispatchResult(
                    attempted = true,
                    ok = outcome.ok,
                    detail = if (outcome.ok) "" else "bale:${outcome.kind.name.lowercase()}",
                    kind = outcome.kind,
                    retryAfterMs = outcome.retryAfterMs
                )
            } catch (e: CancellationException) {
                // Structured concurrency: a cancelled worker/service must stop,
                // not record a fake failure and keep looping.
                throw e
            } catch (e: Exception) {
                DispatchResult(
                    attempted = true,
                    ok = false,
                    detail = "bale:${e.javaClass.simpleName}",
                    kind = FailureKind.RETRYABLE
                )
            }
        }

    private suspend fun sendBale(settings: AppSettings, event: RelayEvent): BaleOutcome {
        // Long messages (e.g. bank SMS) go as sequential parts, complete and
        // in order; stop at the first failure so the queue retries the whole
        // event rather than delivering a partial message as success.
        var outcome: BaleOutcome? = null
        for (part in MessageFormatter.balePlainParts(event)) {
            outcome = sendBalePart(settings, part)
            if (!outcome.ok) return outcome
        }
        return outcome ?: BaleOutcome(FailureKind.NONE)
    }

    private suspend fun sendBalePart(settings: AppSettings, text: String): BaleOutcome {
        // Never log this URL: it contains the bot token.
        val url = "$BALE_API_BASE/bot${settings.baleToken}/sendMessage"
        val payload = JSONObject()
            .put("chat_id", settings.baleChatId)
            .put("text", text)
            .toString()
        val request = Request.Builder()
            .url(url)
            .post(payload.toRequestBody(JSON_MEDIA))
            .build()
        val call = client.newCall(request)
        // Blocking execute() ignores coroutine cancellation on its own; wire the
        // job to call.cancel() so a stopped worker/service does not keep the
        // socket (and radio) alive until the 10s call timeout.
        val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) {
            try {
                call.cancel()
            } catch (_: Exception) {
            }
            }
        }
        try {
            call.execute().use { resp ->
                // peekBody caps how much of an error body we pull into memory.
                val body = try {
                    resp.peekBody(4096).string()
                } catch (_: Exception) {
                    ""
                }
                var okFlag: Boolean? = null
                var errorCode = 0
                var retryAfterSec: Long? =
                    resp.header("Retry-After")?.toLongOrNull()
                try {
                    val json = JSONObject(body)
                    if (json.has("ok")) okFlag = json.optBoolean("ok")
                    errorCode = json.optInt("error_code", 0)
                    val params = json.optJSONObject("parameters")
                    if (params != null && params.has("retry_after")) {
                        retryAfterSec = params.optLong("retry_after")
                    }
                } catch (_: Exception) {
                    // Non-JSON body: classify on the HTTP status alone.
                }
                return BaleResponse.classify(resp.code, okFlag, errorCode, retryAfterSec)
            }
        } finally {
            cancelHandle?.dispose()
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
            val outcome = sendBale(settings, event)
            when (outcome.kind) {
                FailureKind.NONE -> Pair(true, "")
                FailureKind.RATE_LIMITED ->
                    Pair(false, "بله محدودیت نرخ داده است — کمی بعد دوباره تست کن")
                FailureKind.PERMANENT ->
                    Pair(false, "بله پاسخ خطا داد — توکن و Chat ID را بررسی کن")
                FailureKind.RETRYABLE ->
                    Pair(false, "بله موقتاً در دسترس نیست — اینترنت گوشی را بررسی کن")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Pair(false, "خطای شبکه: ${e.javaClass.simpleName}")
        }
    }
}
