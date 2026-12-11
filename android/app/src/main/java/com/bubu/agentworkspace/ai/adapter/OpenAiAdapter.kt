package com.bubu.agentworkspace.ai.adapter

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

/**
 * OpenAI chat-completions adapter (audit v1.1 fix #1).
 *
 * One instance per agent: its own OkHttpClient and its own API key — no
 * state is shared across agents. Only counts (tokens / calls / errors) are
 * reported via [UsageRecorder]; message bodies and the API key are never
 * logged, stored, or passed to the recorder.
 */
class OpenAiAdapter(
    override val agentId: String,
    private val apiKey: String,
    private val usageRecorder: UsageRecorder,
    private val model: String = DEFAULT_MODEL,
    private val client: OkHttpClient = defaultClient(),
) : AgentAdapter {

    companion object {
        const val DEFAULT_MODEL = "gpt-4o-mini"
        private const val BASE_URL = "https://api.openai.com/v1"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .build()
    }

    override suspend fun sendMessage(text: String): AdapterResult {
        val started = System.currentTimeMillis()
        return try {
            val body = JSONObject()
                .put("model", model)
                .put(
                    "messages",
                    JSONArray().put(JSONObject().put("role", "user").put("content", text)),
                )
                .put("max_tokens", 1024)
                .toString()
            val request = Request.Builder()
                .url("$BASE_URL/chat/completions")
                .addHeader("Authorization", "Bearer $apiKey")
                .addHeader("Content-Type", "application/json")
                .post(body.toRequestBody(JSON_MEDIA_TYPE))
                .build()
            val (code, responseBody) = withContext(Dispatchers.IO) {
                client.newCall(request).execute().use { response ->
                    response.code to (response.body?.string().orEmpty())
                }
            }
            val elapsed = System.currentTimeMillis() - started
            if (code != 200) {
                usageRecorder.record(agentId, AgentUsageDelta(apiCalls = 1, errors = 1, responseMillis = elapsed))
                return AdapterResult(ok = false, responseMillis = elapsed, error = httpError(code))
            }
            val usage = runCatching { JSONObject(responseBody).optJSONObject("usage") }.getOrNull()
            val tokensIn = usage?.optLong("prompt_tokens", 0) ?: 0
            val tokensOut = usage?.optLong("completion_tokens", 0) ?: 0
            // The reply text is returned to the caller (chat / queue) — it is
            // never logged and never passed to the usage recorder.
            val replyText = runCatching {
                JSONObject(responseBody)
                    .optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    ?.takeIf { it.isNotBlank() }
            }.getOrNull()
            usageRecorder.record(
                agentId,
                AgentUsageDelta(
                    messagesSent = 1,
                    messagesReceived = 1,
                    tokensIn = tokensIn,
                    tokensOut = tokensOut,
                    apiCalls = 1,
                    responseMillis = elapsed,
                ),
            )
            AdapterResult(ok = true, tokensIn = tokensIn, tokensOut = tokensOut, responseMillis = elapsed, text = replyText)
        } catch (_: SocketTimeoutException) {
            AdapterResult(ok = false, responseMillis = System.currentTimeMillis() - started, error = "timeout")
        } catch (_: IOException) {
            AdapterResult(ok = false, responseMillis = System.currentTimeMillis() - started, error = "network")
        } catch (_: Exception) {
            // JSON parse or anything else: short code only, never the body.
            AdapterResult(ok = false, responseMillis = System.currentTimeMillis() - started, error = "adapter_error")
        }
    }

    /**
     * Lightweight liveness ping. Lists models — no chat message is sent.
     * A 200 means the key is accepted; anything else (incl. 401) is false.
     */
    override suspend fun ping(): Boolean {
        return try {
            val request = Request.Builder()
                .url("$BASE_URL/models")
                .addHeader("Authorization", "Bearer $apiKey")
                .get()
                .build()
            withContext(Dispatchers.IO) {
                client.newCall(request).execute().use { response -> response.code == 200 }
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun httpError(code: Int): String = when {
        code == 401 || code == 403 -> "http_401"
        code == 429 -> "http_429"
        code in 400..499 -> "http_4xx"
        code >= 500 -> "http_5xx"
        else -> "http_error"
    }
}
