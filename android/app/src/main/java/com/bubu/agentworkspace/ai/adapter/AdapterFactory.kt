package com.bubu.agentworkspace.ai.adapter

import android.content.Context
import com.bubu.agentworkspace.ai.webview.WebViewSessionManager
import com.bubu.agentworkspace.data.local.dao.AgentDao
import com.bubu.agentworkspace.data.local.entity.AgentEntity
import com.bubu.agentworkspace.di.AdapterRegistry
import com.bubu.agentworkspace.domain.model.AgentStatus
import com.bubu.agentworkspace.domain.model.Provider
import com.bubu.agentworkspace.domain.model.WebSessionStatus
import com.bubu.agentworkspace.security.ApiKeyStore
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Builds and manages isolated per-agent [AgentAdapter] instances across all
 * supported providers:
 * - Phase 1–2 Text LLMs ([Provider.OPENAI], [Provider.ANTHROPIC], [Provider.GEMINI],
 *   [Provider.DEEPSEEK], [Provider.CUSTOM])
 * - Phase 3 Multi-Account WebView Automation ([Provider.MUSE_WEB])
 * - Phase 4 Media AI Task-Polling Providers ([Provider.SUNO], [Provider.ELEVENLABS],
 *   [Provider.LEONARDO], [Provider.RUNWAY], [Provider.KLING], [Provider.LUMA], [Provider.HEYGEN])
 */
@Singleton
class AdapterFactory @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val agentDao: AgentDao,
    private val apiKeyStore: ApiKeyStore,
    private val usageRecorder: UsageRecorder,
    private val registry: AdapterRegistry,
    private val webViewSessionManager: WebViewSessionManager,
) {

    fun defaultModelFor(provider: Provider): String = when (provider) {
        Provider.OPENAI -> OpenAiAdapter.DEFAULT_MODEL
        Provider.ANTHROPIC -> AnthropicAdapter.DEFAULT_MODEL
        Provider.GEMINI -> GeminiAdapter.DEFAULT_MODEL
        Provider.DEEPSEEK -> OpenAiAdapter.DEEPSEEK_DEFAULT_MODEL
        Provider.CUSTOM -> OpenAiAdapter.DEFAULT_MODEL
        Provider.MUSE_WEB -> "muse-web"
        Provider.SUNO -> SunoMediaAdapter.DEFAULT_MODEL
        Provider.ELEVENLABS -> ElevenLabsMediaAdapter.DEFAULT_MODEL
        Provider.LEONARDO -> LeonardoMediaAdapter.DEFAULT_MODEL
        Provider.RUNWAY -> RunwayMediaAdapter.DEFAULT_MODEL
        Provider.KLING -> KlingMediaAdapter.DEFAULT_MODEL
        Provider.LUMA -> LumaMediaAdapter.DEFAULT_MODEL
        Provider.HEYGEN -> HeyGenMediaAdapter.DEFAULT_MODEL
    }

    fun createAdapter(entity: AgentEntity, apiKey: String = ""): AgentAdapter? {
        val provider = runCatching { Provider.valueOf(entity.provider) }.getOrDefault(Provider.CUSTOM)
        val sysPrompt = buildSystemPrompt(entity)

        if (provider == Provider.MUSE_WEB) {
            val webUrl = webViewSessionManager.normalizeUrl(entity.webhookUrl)
            return WebViewAgentAdapter(
                agentId = entity.id,
                chatUrl = webUrl,
                systemPrompt = sysPrompt,
                sessionManager = webViewSessionManager,
                usageRecorder = usageRecorder,
            )
        }

        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) return null
        val proxyPassword = apiKeyStore.loadSecret("proxypass_${entity.id}")
        val timeoutSec = if (provider.isMediaProvider) 180L else 120L
        val client = ProxyClientBuilder.build(
            proxyUrl = entity.proxyUrl,
            proxyUsername = entity.proxyUsername,
            proxyPassword = proxyPassword,
            readTimeoutSeconds = timeoutSec,
        )
        val model = entity.modelName.trim().ifEmpty { defaultModelFor(provider) }
        val customBase = entity.webhookUrl
            ?.trim()
            ?.takeIf { it.startsWith("https://") || it.startsWith("http://") }

        return when (provider) {
            Provider.OPENAI -> OpenAiAdapter(
                agentId = entity.id,
                apiKey = cleanKey,
                usageRecorder = usageRecorder,
                model = model,
                baseUrl = OpenAiAdapter.DEFAULT_BASE_URL,
                systemPrompt = sysPrompt,
                client = client,
            )
            Provider.DEEPSEEK -> OpenAiAdapter(
                agentId = entity.id,
                apiKey = cleanKey,
                usageRecorder = usageRecorder,
                model = model,
                baseUrl = OpenAiAdapter.DEEPSEEK_BASE_URL,
                systemPrompt = sysPrompt,
                client = client,
            )
            Provider.CUSTOM -> OpenAiAdapter(
                agentId = entity.id,
                apiKey = cleanKey,
                usageRecorder = usageRecorder,
                model = model,
                baseUrl = customBase ?: OpenAiAdapter.DEFAULT_BASE_URL,
                systemPrompt = sysPrompt,
                client = client,
            )
            Provider.ANTHROPIC -> AnthropicAdapter(
                agentId = entity.id,
                apiKey = cleanKey,
                usageRecorder = usageRecorder,
                model = model,
                systemPrompt = sysPrompt,
                client = client,
            )
            Provider.GEMINI -> GeminiAdapter(
                agentId = entity.id,
                apiKey = cleanKey,
                usageRecorder = usageRecorder,
                model = model,
                systemPrompt = sysPrompt,
                client = client,
            )
            Provider.MUSE_WEB -> null // Handled above
            Provider.SUNO -> SunoMediaAdapter(
                agentId = entity.id,
                apiKey = cleanKey,
                usageRecorder = usageRecorder,
                model = model,
                baseUrl = customBase ?: SunoMediaAdapter.DEFAULT_BASE_URL,
                client = client,
            )
            Provider.ELEVENLABS -> ElevenLabsMediaAdapter(
                agentId = entity.id,
                apiKey = cleanKey,
                usageRecorder = usageRecorder,
                model = model,
                baseUrl = customBase ?: ElevenLabsMediaAdapter.DEFAULT_BASE_URL,
                mediaOutputDir = File(appContext.filesDir, "media"),
                client = client,
            )
            Provider.LEONARDO -> LeonardoMediaAdapter(
                agentId = entity.id,
                apiKey = cleanKey,
                usageRecorder = usageRecorder,
                model = model,
                baseUrl = customBase ?: LeonardoMediaAdapter.DEFAULT_BASE_URL,
                client = client,
            )
            Provider.RUNWAY -> RunwayMediaAdapter(
                agentId = entity.id,
                apiKey = cleanKey,
                usageRecorder = usageRecorder,
                model = model,
                baseUrl = customBase ?: RunwayMediaAdapter.DEFAULT_BASE_URL,
                client = client,
            )
            Provider.KLING -> KlingMediaAdapter(
                agentId = entity.id,
                apiKey = cleanKey,
                usageRecorder = usageRecorder,
                model = model,
                baseUrl = customBase ?: KlingMediaAdapter.DEFAULT_BASE_URL,
                client = client,
            )
            Provider.LUMA -> LumaMediaAdapter(
                agentId = entity.id,
                apiKey = cleanKey,
                usageRecorder = usageRecorder,
                model = model,
                baseUrl = customBase ?: LumaMediaAdapter.DEFAULT_BASE_URL,
                client = client,
            )
            Provider.HEYGEN -> HeyGenMediaAdapter(
                agentId = entity.id,
                apiKey = cleanKey,
                usageRecorder = usageRecorder,
                model = model,
                baseUrl = customBase ?: HeyGenMediaAdapter.DEFAULT_BASE_URL,
                client = client,
            )
        }
    }

    fun registerForEntity(entity: AgentEntity, apiKey: String = ""): AgentAdapter? {
        val adapter = createAdapter(entity, apiKey) ?: return null
        registry.register(adapter)
        return adapter
    }

    /** Returns the active adapter, or rebuilds it from [ApiKeyStore] / [WebViewSessionManager] + Room on demand. */
    suspend fun ensureAdapter(agentId: String): AgentAdapter? {
        registry.adapters[agentId]?.let { return it }
        val entity = agentDao.byId(agentId) ?: return null
        val provider = runCatching { Provider.valueOf(entity.provider) }.getOrDefault(Provider.CUSTOM)
        if (provider == Provider.MUSE_WEB) {
            return registerForEntity(entity)
        }
        val key = apiKeyStore.loadApiKey(agentId) ?: return null
        return registerForEntity(entity, key)
    }

    /** Cold-start restoration for every agent with a stored Keystore key or active WebView session. */
    suspend fun restoreAll() {
        val agents = agentDao.allAgentsOnce()
        for (entity in agents) {
            val provider = runCatching { Provider.valueOf(entity.provider) }.getOrDefault(Provider.CUSTOM)
            if (provider == Provider.MUSE_WEB) {
                registerForEntity(entity)
                val session = webViewSessionManager.sessionFor(entity.id, entity.webhookUrl)
                if (session.status == WebSessionStatus.LOGGED_IN && entity.status == AgentStatus.OFFLINE.name) {
                    agentDao.updateStatus(entity.id, AgentStatus.IDLE.name)
                }
            } else {
                val key = apiKeyStore.loadApiKey(entity.id)
                if (key != null) {
                    registerForEntity(entity, key)
                    if (entity.status == AgentStatus.OFFLINE.name) {
                        agentDao.updateStatus(entity.id, AgentStatus.IDLE.name)
                    }
                }
            }
        }
    }

    private fun buildSystemPrompt(entity: AgentEntity): String {
        val role = entity.rolePrompt.trim()
        return if (role.isNotEmpty()) {
            "You are ${entity.name}, an AI team member in Agent Workspace. Role: $role. Reply concisely and helpfully."
        } else {
            "You are ${entity.name}, an AI team member in Agent Workspace. Reply concisely and helpfully."
        }
    }
}
