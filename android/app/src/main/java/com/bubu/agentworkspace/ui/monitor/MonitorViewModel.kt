package com.bubu.agentworkspace.ui.monitor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bubu.agentworkspace.data.local.dao.AgentDao
import com.bubu.agentworkspace.data.local.dao.TicketDao
import com.bubu.agentworkspace.domain.model.Agent
import com.bubu.agentworkspace.domain.model.AgentStatus
import com.bubu.agentworkspace.domain.model.MonitorSummary
import com.bubu.agentworkspace.domain.model.Provider
import com.bubu.agentworkspace.domain.model.RoomMonitor
import com.bubu.agentworkspace.domain.model.UsageRange
import com.bubu.agentworkspace.domain.usecase.MonitorUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface MonitorUiState {
    data object Loading : MonitorUiState
    data class Ready(val monitor: RoomMonitor) : MonitorUiState
    data class Error(val message: String) : MonitorUiState
}

/**
 * Monitor screen ViewModel (doc 03 §2). Solo mode aggregates Room rows;
 * Remote mode (MonitorApi) is a follow-up — the remote source seam is
 * kept out of this constructor so Hilt can build it today.
 */
@HiltViewModel
class MonitorViewModel @Inject constructor(
    private val monitorUseCase: MonitorUseCase,
    private val agentDao: AgentDao,
    private val ticketDao: TicketDao,
) : ViewModel() {

    private val _state = MutableStateFlow<MonitorUiState>(MonitorUiState.Loading)
    val state: StateFlow<MonitorUiState> = _state.asStateFlow()

    private val _range = MutableStateFlow(UsageRange.LAST_7_DAYS)
    val range: StateFlow<UsageRange> = _range.asStateFlow()

    fun load(roomId: String) {
        viewModelScope.launch {
            _state.value = MonitorUiState.Loading
            try {
                val monitor = run {
                    val usageByAgent = monitorUseCase.usageForAll(_range.value)
                    val agents = agentDao.allAgentsOnce().map { it.toDomainAgent() }
                    RoomMonitor(
                        roomId = roomId, range = _range.value,
                        agents = agents.map { agent ->
                            val usage = usageByAgent[agent.id]
                                ?: com.bubu.agentworkspace.domain.model.AgentUsage(agentId = agent.id, day = "")
                            MonitorSummary(
                                agentId = agent.id, agentName = agent.name,
                                provider = agent.provider, status = agent.status,
                                usage = usage, quotaLimit = agent.quotaLimit,
                                quotaUsed = agent.quotaUsed,
                                quotaResetsAtMillis = agent.quotaResetsAtMillis,
                                // v1.2 item 7: real ticket stats, "—" when no data.
                                ticketsCompleted = ticketDao.completedCountForAssignee(agent.id),
                                avgOpenToDoneMillis = ticketDao.avgOpenToDoneMillis(agent.id),
                            )
                        }.sortedByDescending { it.usage.totalTokens },
                    )
                }
                _state.value = MonitorUiState.Ready(monitor)
            } catch (e: Exception) {
                _state.value = MonitorUiState.Error(e.message ?: "Failed to load monitor")
            }
        }
    }

    fun setRange(range: UsageRange, roomId: String) {
        _range.value = range
        load(roomId)
    }

    private fun com.bubu.agentworkspace.data.local.entity.AgentEntity.toDomainAgent(): Agent =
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
