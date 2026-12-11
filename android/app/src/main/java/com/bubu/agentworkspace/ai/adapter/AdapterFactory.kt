package com.bubu.agentworkspace.ai.adapter

import com.bubu.agentworkspace.data.local.dao.AgentDao
import com.bubu.agentworkspace.data.local.entity.AgentEntity
import com.bubu.agentworkspace.di.AdapterRegistry
import com.bubu.agentworkspace.domain.model.AgentStatus
import com.bubu.agentworkspace.domain.model.Provider
import com.bubu.agentworkspace.security.ApiKeyStore
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Builds and manages isolated per-agent [AgentAdapter] instances across all 5
 * supported providers ([Provider.OPENAI], [Provider.ANTHROPIC], [Provider.GEMINI],
 * [Provider.DEEPSEEK], [Provider.CUSTOM]).
 *
 * Lazily reconstructs adapters from [ApiKeyStore] + Room whenever needed (cold
 * start, background WorkManager jobs, or foreground service heartbeats).
 */
@Singleton
class AdapterFactory @Inject constructor(
    private val agentDao: AgentDao,
    private val apiKeyStore: ApiKeyStore,
    private val usageRecorder: UsageRecorder,
    private val registry: AdapterRegistry,
) {

    fun defaultModelFor(provider: Provider): String = when (provider) {
        Provider.OPENAI -> OpenAiAdapter.DEFAULT_MODEL
        Provider.ANTHROPIC -> AnthropicAdapter.DEFAULT_MODEL
        Provider.GEMINI -> GeminiAdapter.DEFAULT_MODEL
        Provider.DEEPSEEK -> OpenAiAdapter.DEEPSEEK_DEFAULT_MODEL
        Provider.CUSTOM -> OpenAiAdapter.DEFAULT_MODEL
    }

    fun createAdapter(entity: AgentEntity, apiKey: String): AgentAdapter? {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) return null
        val provider = runCatching { Provider.valueOf(entity.provider) }.getOrDefault(Provider.CUSTOM)
        val client = ProxyClientBuilder.build(entity.proxyUrl)
        val sysPrompt = buildSystemPrompt(entity)
        val model = entity.modelName.trim().ifEmpty { defaultModelFor(provider) }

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
            Provider.CUSTOM -> {
                val customBase = entity.webhookUrl
                    ?.trim()
                    ?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
                    ?: OpenAiAdapter.DEFAULT_BASE_URL
                OpenAiAdapter(
                    agentId = entity.id,
                    apiKey = cleanKey,
                    usageRecorder = usageRecorder,
                    model = model,
                    baseUrl = customBase,
                    systemPrompt = sysPrompt,
                    client = client,
                )
            }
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
        }
    }

    fun registerForEntity(entity: AgentEntity, apiKey: String): AgentAdapter? {
        val adapter = createAdapter(entity, apiKey) ?: return null
        registry.register(adapter)
        return adapter
    }

    /** Returns the active adapter, or rebuilds it from [ApiKeyStore] + Room on demand. */
    suspend fun ensureAdapter(agentId: String): AgentAdapter? {
        registry.adapters[agentId]?.let { return it }
        val key = apiKeyStore.loadApiKey(agentId) ?: return null
        val entity = agentDao.byId(agentId) ?: return null
        return registerForEntity(entity, key)
    }

    /** Cold-start restoration for every agent with a stored Keystore key. */
    suspend fun restoreAll() {
        val agents = agentDao.allAgentsOnce()
        for (entity in agents) {
            val key = apiKeyStore.loadApiKey(entity.id)
            if (key != null) {
                registerForEntity(entity, key)
                if (entity.status == AgentStatus.OFFLINE.name) {
                    agentDao.updateStatus(entity.id, AgentStatus.IDLE.name)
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
