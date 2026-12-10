package com.bubu.agentworkspace.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bubu.agentworkspace.data.local.dao.AgentDao
import com.bubu.agentworkspace.data.local.dao.TicketDao
import com.bubu.agentworkspace.data.local.entity.AgentEntity
import com.bubu.agentworkspace.domain.model.Agent
import com.bubu.agentworkspace.domain.model.AgentStatus
import com.bubu.agentworkspace.domain.model.Provider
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
) : ViewModel() {

    companion object {
        const val MAX_AGENTS = 10
    }

    /** Agents from Room, mapped to the domain model. */
    val agents: StateFlow<List<Agent>> = agentDao.allAgents()
        .map { entities -> entities.map { it.toDomainAgent() } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _pendingCount = MutableStateFlow(0)
    val pendingCount: StateFlow<Int> = _pendingCount.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    init {
        refresh()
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

    /** Register a new AI agent (provider dropdown in the UI). API keys are NOT stored here — they go to Keystore when the adapter is built. */
    fun addAgent(name: String, emailOrId: String, provider: Provider) {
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
            agentDao.insert(
                AgentEntity(
                    id = UUID.randomUUID().toString(),
                    name = trimmedName,
                    emailOrId = trimmedId,
                    provider = provider.name,
                    status = AgentStatus.OFFLINE.name,
                ),
            )
            _message.value = "Agent $trimmedName added"
        }
    }

    fun deleteAgent(agent: Agent) {
        viewModelScope.launch {
            agentDao.byId(agent.id)?.let { agentDao.delete(it) }
            _message.value = "Agent ${agent.name} deleted"
        }
    }

    private fun AgentEntity.toDomainAgent(): Agent =
        Agent(
            id = id,
            name = name,
            emailOrId = emailOrId,
            provider = runCatching { Provider.valueOf(provider) }.getOrDefault(Provider.CUSTOM),
            status = runCatching { AgentStatus.valueOf(status) }.getOrDefault(AgentStatus.OFFLINE),
            quotaLimit = quotaLimit,
            quotaUsed = quotaUsed,
            quotaResetsAtMillis = quotaResetsAtMillis,
            lastSeenAtMillis = lastSeenAtMillis,
        )
}
