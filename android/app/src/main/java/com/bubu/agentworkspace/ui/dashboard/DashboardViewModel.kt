package com.bubu.agentworkspace.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bubu.agentworkspace.ai.adapter.OpenAiAdapter
import com.bubu.agentworkspace.ai.adapter.UsageRecorder
import com.bubu.agentworkspace.data.local.dao.AgentDao
import com.bubu.agentworkspace.data.local.dao.TicketDao
import com.bubu.agentworkspace.data.local.entity.AgentEntity
import com.bubu.agentworkspace.di.AdapterRegistry
import com.bubu.agentworkspace.domain.model.Agent
import com.bubu.agentworkspace.domain.model.AgentStatus
import com.bubu.agentworkspace.domain.model.Provider
import com.bubu.agentworkspace.domain.usecase.SmartSwitchUseCase
import com.bubu.agentworkspace.domain.usecase.WorkingTracker
import com.bubu.agentworkspace.security.ApiKeyStore
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

/** Agent Management Dashboard (spec §4A). Max 10 agent slots in MVP. */
@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val agentDao: AgentDao,
    private val ticketDao: TicketDao,
    private val apiKeyStore: ApiKeyStore,
    private val adapterRegistry: AdapterRegistry,
    private val usageRecorder: UsageRecorder,
    workingTracker: WorkingTracker,
) : ViewModel() {

    companion object {
        const val MAX_AGENTS = 10
    }

    /** Agents from Room, mapped to the domain model. */
    val agents: StateFlow<List<Agent>> = agentDao.allAgents()
        .map { entities -> entities.map { it.toDomainAgent() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Agent ids currently inside an adapter call (v1.2 item 8: Working badge). */
    val workingAgentIds: StateFlow<Set<String>> = workingTracker.working

    private val _pendingCount = MutableStateFlow(0)
    val pendingCount: StateFlow<Int> = _pendingCount.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    /**
     * Smart Switch pick (v1.2 item 6): the agent id with the most
     * remaining quota, or null when no pick was made (yet). The card
     * of the picked agent shows a "Smart pick" badge. The pick is a
     * suggestion for the next task — it changes no quota or status.
     */
    private val _smartPickId = MutableStateFlow<String?>(null)
    val smartPickId: StateFlow<String?> = _smartPickId.asStateFlow()

    /**
     * Smart Switch: select the agent with the highest remaining quota
     * (SmartSwitchUseCase rule — unlimited beats finite, ties break by
     * most recent last seen). When no agent has any quota data, the
     * message says so instead of picking one at random.
     */
    fun smartSwitch() {
        when (val pick = SmartSwitchUseCase.pickBest(agents.value)) {
            is SmartSwitchUseCase.Pick.AgentPick -> {
                _smartPickId.value = pick.agent.id
                _message.value = if (pick.remaining == null) {
                    "Smart Switch: ${pick.agent.name} (unlimited quota)"
                } else {
                    "Smart Switch: ${pick.agent.name} (${pick.remaining} quota left)"
                }
            }
            is SmartSwitchUseCase.Pick.NoQuotaData -> {
                _smartPickId.value = null
                _message.value = "Smart Switch: no agent has quota data — cannot pick"
            }
        }
    }

    init {
        refresh()
        restoreAdapters()
    }

    /** Global refresh: re-read pending tasks (agents are a live Flow already). */
    fun refresh() {
        viewModelScope.launch {
            _pendingCount.value = ticketDao.pendingCount()
            _message.value = "Refreshed"
        }
    }

    fun clearMessage() {
        _message.value = null
    }

    /**
     * Register a new AI agent (provider dropdown in the UI).
     *
     * API keys are NOT stored in Room — they go to the Keystore and the
     * adapter is built + registered here. Only OpenAI has a working adapter
     * (audit v1.1 fix #1); other providers are added without an adapter and
     * the message says so plainly instead of failing silently.
     */
    fun addAgent(name: String, emailOrId: String, provider: Provider, apiKey: String = "") {
        val trimmedName = name.trim()
        val trimmedId = emailOrId.trim()
        if (trimmedName.isEmpty() || trimmedId.isEmpty()) {
            _message.value = "Name and email / ID are required"
            return
        }
        viewModelScope.launch {
            if (agentDao.allAgentsOnce().size >= MAX_AGENTS) {
                _message.value = "Agent limit reached ($MAX_AGENTS/$MAX_AGENTS)"
                return@launch
            }
            val agentId = UUID.randomUUID().toString()
            agentDao.insert(
                AgentEntity(
                    id = agentId,
                    name = trimmedName,
                    emailOrId = trimmedId,
                    provider = provider.name,
                    status = AgentStatus.OFFLINE.name,
                ),
            )
            _message.value = when {
                provider == Provider.OPENAI && apiKey.isBlank() ->
                    "Agent $trimmedName added — API key belum diisi, adapter belum aktif"
                provider == Provider.OPENAI -> {
                    if (apiKeyStore.saveApiKey(agentId, apiKey)) {
                        adapterRegistry.register(OpenAiAdapter(agentId, apiKey, usageRecorder))
                        "Agent $trimmedName added (OpenAI adapter ready)"
                    } else {
                        "Agent $trimmedName added — API key gagal disimpan, adapter belum aktif"
                    }
                }
                else -> "Agent $trimmedName added — adapter $provider belum tersedia"
            }
        }
    }

    /** Delete the agent row AND its live adapter + stored API key. */
    fun deleteAgent(agent: Agent) {
        viewModelScope.launch {
            adapterRegistry.unregister(agent.id)
            apiKeyStore.deleteApiKey(agent.id)
            agentDao.byId(agent.id)?.let { agentDao.delete(it) }
            _message.value = "Agent ${agent.name} deleted"
        }
    }

    /**
     * Cold start: rebuild OpenAI adapters for agents whose API key is still
     * in the Keystore. The registry is in-memory only, so without this the
     * adapters would vanish on every app restart.
     */
    private fun restoreAdapters() {
        viewModelScope.launch {
            agentDao.allAgentsOnce()
                .filter {
                    runCatching { Provider.valueOf(it.provider) }.getOrDefault(Provider.CUSTOM) == Provider.OPENAI
                }
                .forEach { entity ->
                    val key = apiKeyStore.loadApiKey(entity.id) ?: return@forEach
                    adapterRegistry.register(OpenAiAdapter(entity.id, key, usageRecorder))
                }
        }
    }

    private fun AgentEntity.toDomainAgent(): Agent =
        Agent(
            id = id,
            name = name,
            emailOrId = emailOrId,
            provider = runCatching { Provider.valueOf(provider) }.getOrDefault(Provider.CUSTOM),
            status = runCatching { AgentStatus.valueOf(status) }.getOrDefault(AgentStatus.OFFLINE),
            avatarUri = avatarUri,
            rolePrompt = rolePrompt,
            proxyHost = proxyHost,
            proxyPort = proxyPort,
            proxyUsername = proxyUsername,
            quotaLimit = quotaLimit,
            quotaUsed = quotaUsed,
            quotaResetsAtMillis = quotaResetsAtMillis,
            lastSeenAtMillis = lastSeenAtMillis,
        )
}
