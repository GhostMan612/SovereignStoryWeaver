package com.sovereign.storyweaver.network

import android.util.Log
import com.sovereign.storyweaver.domain.EntitlementTier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class EntitlementSnapshot(
    val tier: EntitlementTier,
    val trialDaysRemaining: Int,
    val narrationQuotaState: String,
    val qaQuotaState: String,
    val narrationSecondsUsedToday: Double,
    val qaTurnsUsedToday: Int
)

data class QaExcerpt(val text: String, val startOrder: Int, val endOrder: Int)

data class GroundedReply(val spokenText: String, val citedOrders: List<Int>)

sealed interface StreamOutcome {
    data class Success(val cacheHit: Boolean, val bytesReceived: Int) : StreamOutcome
    data object QuotaExceeded : StreamOutcome
    data class Failure(val reason: String) : StreamOutcome
}

interface NarrationStreamClient {
    suspend fun streamNarration(
        uid: String,
        text: String,
        voiceProfileId: String,
        style: String,
        sink: (ByteArray) -> Unit
    ): StreamOutcome
}

interface QaClient {
    suspend fun askQa(
        uid: String,
        question: String,
        excerpts: List<QaExcerpt>,
        cursorOrder: Int
    ): GroundedReply?
}

interface EntitlementClient {
    suspend fun fetchEntitlement(uid: String): EntitlementSnapshot?
}

/** Purchase-token verification (the proxy confirms with the Play API). */
interface BillingVerifyClient {
    suspend fun verifyPurchase(purchaseToken: String, productId: String): Boolean
}

/** Combined proxy API surface (single HTTP client implementation). */
interface ProxyApi : NarrationStreamClient, QaClient, EntitlementClient

/**
 * WO-006 thin-proxy client: HttpURLConnection only (zero extra deps),
 * 10 s per-read timeout, exponential backoff on pre-stream failures,
 * TLS-only endpoints (loopback http allowed for adb-reverse dev).
 * Never logs book text — lengths/counts only.
 */
class ProxyClient(
    private val baseUrl: String,
    /** WO-010: Google ID token for the proxy; null when signed out. */
    private val tokenProvider: () -> String? = { null }
) : ProxyApi, BillingVerifyClient {

    init {
        require(isSecureOrLoopback(baseUrl)) {
            "Proxy base URL must be https (loopback http allowed for dev): $baseUrl"
        }
    }

    override suspend fun fetchEntitlement(uid: String): EntitlementSnapshot? =
        withContext(Dispatchers.IO) {
            runCatching {
                val conn = openConnection("$baseUrl/v1/entitlement?uid=${urlEncode(uid)}", method = "GET")
                val body = readBody(conn)
                if (conn.responseCode != 200) return@runCatching null
                val json = JSONObject(body)
                EntitlementSnapshot(
                    tier = runCatching {
                        EntitlementTier.valueOf(json.getString("tier"))
                    }.getOrDefault(EntitlementTier.FREE_READER),
                    trialDaysRemaining = json.optInt("trial_days_remaining", 0),
                    narrationQuotaState = json.optString("narration_quota_state", "OK"),
                    qaQuotaState = json.optString("qa_quota_state", "OK"),
                    narrationSecondsUsedToday = json.optDouble("narration_seconds_used_today", 0.0),
                    qaTurnsUsedToday = json.optInt("qa_turns_used_today", 0)
                )
            }.getOrNull()
        }

    override suspend fun streamNarration(
        uid: String,
        text: String,
        voiceProfileId: String,
        style: String,
        sink: (ByteArray) -> Unit
    ): StreamOutcome = withContext<StreamOutcome>(Dispatchers.IO) {
        val payload = JSONObject()
            .put("uid", uid)
            .put("text", text)
            .put("voice_profile_id", voiceProfileId)
            .put("style", style)
            .toString()
        var attempt = 0
        suspend fun runStream(): StreamOutcome {
        while (true) {
            attempt++
            var started = false
            var received = 0
            try {
                val conn = openConnection("$baseUrl/v1/narrate/stream", method = "POST")
                conn.setRequestProperty("Content-Type", "application/json")
                conn.doOutput = true
                conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                if (code == 429) return StreamOutcome.QuotaExceeded
                if (code != 200) {
                    if (code >= 500 && attempt <= MAX_RETRIES) {
                        delay(backoffMs(attempt))
                        continue
                    }
                    return StreamOutcome.Failure("http_$code")
                }
                val cacheHit = conn.getHeaderField("X-Cache-Hit") == "true"
                conn.inputStream.use { input ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        started = true
                        received += read
                        sink(buffer.copyOf(read))
                    }
                }
                Log.i(TAG, "narrate stream ok char_count=${text.length} bytes=$received cache_hit=$cacheHit")
                return StreamOutcome.Success(cacheHit, received)
            } catch (e: IOException) {
                if (!started && attempt <= MAX_RETRIES) {
                    delay(backoffMs(attempt))
                    continue
                }
                Log.w(TAG, "narrate stream failed char_count=${text.length} started=$started: ${e.message}")
                return StreamOutcome.Failure(e.message ?: "io_error")
            }
        }
        }
        runStream()
    }

    override suspend fun askQa(
        uid: String,
        question: String,
        excerpts: List<QaExcerpt>,
        cursorOrder: Int
    ): GroundedReply? = withContext(Dispatchers.IO) {
        runCatching {
            val excerptsJson = JSONArray()
            excerpts.forEach { excerpt ->
                excerptsJson.put(
                    JSONObject()
                        .put("text", excerpt.text)
                        .put("start_order", excerpt.startOrder)
                        .put("end_order", excerpt.endOrder)
                )
            }
            val payload = JSONObject()
                .put("uid", uid)
                .put("question", question)
                .put("cursor_order", cursorOrder)
                .put("excerpts", excerptsJson)
                .toString()
            val conn = openConnection("$baseUrl/v1/qa", method = "POST")
            conn.setRequestProperty("Content-Type", "application/json")
            conn.doOutput = true
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode != 200) return@runCatching null
            val json = JSONObject(readBody(conn))
            val cited = json.optJSONArray("cited_orders") ?: JSONArray()
            GroundedReply(
                spokenText = json.getString("spoken_text"),
                citedOrders = (0 until cited.length()).map { cited.getInt(it) }
            )
        }.getOrNull()
    }

    /**
     * Sends the Play purchase token to the proxy for server-side verification.
     * True only when the proxy confirms the subscription (200); the client
     * never grants entitlement itself.
     */
    override suspend fun verifyPurchase(purchaseToken: String, productId: String): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = JSONObject()
                    .put("purchase_token", purchaseToken)
                    .put("product_id", productId)
                    .toString()
                val conn = openConnection("$baseUrl/v1/billing/verify", method = "POST")
                conn.setRequestProperty("Content-Type", "application/json")
                conn.doOutput = true
                conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                readBody(conn)
                conn.responseCode == 200
            }.getOrDefault(false)
        }

    private fun openConnection(url: String, method: String): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = TIMEOUT_MS
        conn.readTimeout = TIMEOUT_MS
        conn.useCaches = false
        // The token is attached per request, never logged.
        tokenProvider()?.takeIf { it.isNotBlank() }?.let { token ->
            conn.setRequestProperty("Authorization", "Bearer $token")
        }
        return conn
    }

    private fun readBody(conn: HttpURLConnection): String {
        val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
        return stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
    }

    companion object {
        private const val TAG = "StoryWeaver"
        private const val TIMEOUT_MS = 10_000
        private const val MAX_RETRIES = 2

        private fun backoffMs(attempt: Int): Long = 250L * (1L shl (attempt - 1))

        private fun urlEncode(value: String): String =
            URLEncoder.encode(value, "UTF-8")

        fun isSecureOrLoopback(url: String): Boolean {
            val parsed = runCatching { URL(url) }.getOrNull() ?: return false
            if (parsed.protocol == "https") return true
            if (parsed.protocol != "http") return false
            return parsed.host in setOf("127.0.0.1", "localhost", "10.0.2.2")
        }
    }
}
