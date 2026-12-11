package com.bubu.agentworkspace.ui.office

import com.bubu.agentworkspace.ui.settings.AppLanguage
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bubu.agentworkspace.data.local.dao.AgentDao
import com.bubu.agentworkspace.data.local.dao.PollDao
import com.bubu.agentworkspace.data.local.entity.PollEntity
import com.bubu.agentworkspace.data.local.entity.PollVoteEntity
import com.bubu.agentworkspace.domain.model.Agent
import com.bubu.agentworkspace.domain.model.AgentStatus
import com.bubu.agentworkspace.domain.model.Provider
import com.bubu.agentworkspace.domain.usecase.PollUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Polls tab (v1.2, Group B item 11). Owns the poll list for the
 * selected room, human votes, "ask agent to vote", and closing.
 * Vote counting is done by the UI from [votesForPoll]; no tally is
 * ever invented — a poll with no votes shows 0 everywhere.
 */
@HiltViewModel
class PollViewModel @Inject constructor(
    private val pollUseCase: PollUseCase,
    private val pollDao: PollDao,
    agentDao: AgentDao,
) : ViewModel() {

    val agents: StateFlow<List<Agent>> = agentDao.allAgents()
        .map { entities ->
            entities.map { entity ->
                Agent(
                    id = entity.id,
                    name = entity.name,
                    emailOrId = entity.emailOrId,
                    provider = runCatching { Provider.valueOf(entity.provider) }.getOrDefault(Provider.CUSTOM),
                    status = runCatching { AgentStatus.valueOf(entity.status) }.getOrDefault(AgentStatus.OFFLINE),
                    quotaLimit = entity.quotaLimit,
                    quotaUsed = entity.quotaUsed,
                    quotaResetsAtMillis = entity.quotaResetsAtMillis,
                    lastSeenAtMillis = entity.lastSeenAtMillis,
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _roomId = MutableStateFlow<String?>(null)
    val roomId: StateFlow<String?> = _roomId.asStateFlow()

    private val _currentUserId = MutableStateFlow("")
    val currentUserId: StateFlow<String> = _currentUserId.asStateFlow()

    private val _polls = MutableStateFlow<List<PollEntity>>(emptyList())
    val polls: StateFlow<List<PollEntity>> = _polls.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    fun load(roomId: String?, currentUserId: String) {
        _roomId.value = roomId
        _currentUserId.value = currentUserId
        _error.value = null
        if (roomId == null) {
            _polls.value = emptyList()
            return
        }
        viewModelScope.launch {
            pollDao.pollsForRoom(roomId).collect { _polls.value = it }
        }
    }

    /** Live votes for one poll (tally is derived from these rows). */
    fun votesForPoll(pollId: String): Flow<List<PollVoteEntity>> = pollDao.votesForPoll(pollId)

    fun createPoll(question: String, options: List<String>, closesInHours: String) {
        val roomId = _roomId.value
        if (roomId == null) {
            _error.value = AppLanguage.t("Belum ada channel dipilih", "No channel selected")
            return
        }
        val closesAt = closesInHours.trim().toLongOrNull()
            ?.takeIf { it > 0 }
            ?.let { System.currentTimeMillis() + it * 3_600_000L }
        viewModelScope.launch {
            val (id, reason) = pollUseCase.createPoll(roomId, question, options, _currentUserId.value, closesAt)
            if (id == null) {
                _error.value = reason ?: AppLanguage.t("Tidak bisa membuat polling", "Could not create poll")
            } else {
                _error.value = null
                _notice.value = AppLanguage.t("Polling dibuat", "Poll created")
            }
        }
    }

    fun vote(poll: PollEntity, optionIndex: Int) {
        viewModelScope.launch {
            when (val outcome = pollUseCase.vote(poll, _currentUserId.value, optionIndex)) {
                is PollUseCase.VoteOutcome.Voted -> {
                    _error.value = null
                    _notice.value = AppLanguage.t("Suara tercatat", "Vote recorded")
                }
                is PollUseCase.VoteOutcome.Rejected -> {
                    _error.value = if (outcome.reason == "poll_closed") AppLanguage.t("Polling ini sudah ditutup", "This poll is closed") else AppLanguage.t("Suara tidak valid", "Invalid vote")
                }
            }
        }
    }

    fun askAgentToVote(poll: PollEntity, agentId: String) {
        val agent = agents.value.firstOrNull { it.id == agentId } ?: run {
            _error.value = AppLanguage.t("Pilih agen dulu", "Pick an agent first")
            return
        }
        viewModelScope.launch {
            when (val result = pollUseCase.askAgentToVote(poll, agent)) {
                is PollUseCase.AgentVoteResult.Voted -> {
                    _error.value = null
                    _notice.value = "${agent.name} voted for option ${result.optionIndex + 1}"
                }
                is PollUseCase.AgentVoteResult.NoAdapter -> {
                    _error.value = null
                    _notice.value = "${agent.name} has no working adapter — no vote recorded"
                }
                is PollUseCase.AgentVoteResult.Unparseable -> {
                    _error.value = null
                    _notice.value = "${agent.name} did not reply with a valid VOTE:<number> — no vote recorded"
                }
                is PollUseCase.AgentVoteResult.Failed -> {
                    _error.value = AppLanguage.t("Tidak bisa meminta ${agent.name}: ${result.error}", "Could not ask ${agent.name}: ${result.error}")
                }
            }
        }
    }

    fun closePoll(poll: PollEntity) {
        viewModelScope.launch {
            pollUseCase.closePoll(poll, _currentUserId.value)
            _notice.value = AppLanguage.t("Polling ditutup", "Poll closed")
        }
    }

    fun clearMessages() {
        _error.value = null
        _notice.value = null
    }
}
