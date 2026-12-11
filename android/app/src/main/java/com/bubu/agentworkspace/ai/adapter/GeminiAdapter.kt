package com.bubu.agentworkspace.ai.adapter

import java.io.IOException
import java.net.SocketTimeoutException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * Google Gemini generateContent adapter (`generativelanguage.googleapis.com`).
 * Passes the API key strictly in the `x-goog-api-key` header (never in query
 * URLs) so URLs cannot leak secrets.
 */
class GeminiAdapter(
    override val agentId: String,
    private val apiKey: String,
    private val usageRecorder: UsageRecorder,
    private val model: String = DEFAULT_MODEL,
    private val systemPrompt: String? = null,
    private val client: OkHttpClient = ProxyClientBuilder.build(),
) : AgentAdapter {

    companion object {
        const val DEFAULT_MODEL = "gemini-2.0-flash"
        private const val BASE_URL = "https://generativelanguage.googleapis.com/v1beta"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }

    private val cleanApiKey: String = apiKey.trim()
    private val effectiveModel: String = model.trim().removePrefix("models/").ifEmpty { DEFAULT_MODEL }

    override suspend fun sendMessage(text: String): AdapterResult {
        val started = System.currentTimeMillis()
        if (cleanApiKey.isEmpty()) return AdapterResult(ok = false, error = "missing_key")
        return try {
            val userParts = JSONArray().put(JSONObject().put("text", text))
            val contents = JSONArray().put(
                JSONObject().put("role", "user").put("parts", userParts),
            )
            val payload = JSONObject().put("contents", contents)
            systemPrompt?.trim()?.takeIf { it.isNotEmpty() }?.let { sys ->
                payload.put(
                    "systemInstruction",
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", sys))),
                )
            }

            val request = Request.Builder()
                .url("$BASE_URL/models/$effectiveModel:generateContent")
                .addHeader("x-goog-api-key", cleanApiKey)
                .addHeader("Content-Type", "application/json")
                .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()
            val (code, responseBody) = withContext(Dispatchers.IO) {
                client.newCall(request).execute().use { response ->
                    response.code to (response.body?.string().orEmpty())
                }
            }
            val elapsed = System.currentTimeMillis() - started
            if (code !in 200..299) {
                usageRecorder.record(agentId, AgentUsageDelta(apiCalls = 1, errors = 1, responseMillis = elapsed))
                return AdapterResult(ok = false, responseMillis = elapsed, error = ProxyClientBuilder.classifyHttpError(code))
            }
            val json = JSONObject(responseBody)
            val parts = json.optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
            val replyBuilder = StringBuilder()
            if (parts != null) {
                for (i in 0 until parts.length()) {
                    val partText = parts.optJSONObject(i)?.optString("text", "").orEmpty()
                    if (partText.isNotEmpty()) {
                        if (replyBuilder.isNotEmpty()) replyBuilder.append('\n')
                        replyBuilder.append(partText)
                    }
                }
            }
            val usage = json.optJSONObject("usageMetadata")
            val tokensIn = usage?.optLong("promptTokenCount", 0) ?: 0
            val tokensOut = usage?.optLong("candidatesTokenCount", 0) ?: 0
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
            AdapterResult(
                ok = true,
                replyText = replyBuilder.toString().trim().ifEmpty { "(Empty response)" },
                text = replyBuilder.toString().trim().ifEmpty { "(Empty response)" },
                tokensIn = tokensIn,
                tokensOut = tokensOut,
                responseMillis = elapsed,
            )
        } catch (_: SocketTimeoutException) {
            val elapsed = System.currentTimeMillis() - started
            usageRecorder.record(agentId, AgentUsageDelta(apiCalls = 1, errors = 1, responseMillis = elapsed))
            AdapterResult(ok = false, responseMillis = elapsed, error = "timeout")
        } catch (_: IOException) {
            val elapsed = System.currentTimeMillis() - started
            usageRecorder.record(agentId, AgentUsageDelta(apiCalls = 1, errors = 1, responseMillis = elapsed))
            AdapterResult(ok = false, responseMillis = elapsed, error = "network")
        } catch (_: Exception) {
            val elapsed = System.currentTimeMillis() - started
            usageRecorder.record(agentId, AgentUsageDelta(apiCalls = 1, errors = 1, responseMillis = elapsed))
            AdapterResult(ok = false, responseMillis = elapsed, error = "adapter_error")
        }
    }

    override suspend fun ping(): Boolean {
        if (cleanApiKey.isEmpty()) return false
        return try {
            val request = Request.Builder()
                .url("$BASE_URL/models?pageSize=1")
                .addHeader("x-goog-api-key", cleanApiKey)
                .get()
                .build()
            withContext(Dispatchers.IO) {
                client.newCall(request).execute().use { response -> response.code in 200..299 }
            }
        } catch (_: Exception) {
            false
        }
    }
}
