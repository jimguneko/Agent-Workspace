package com.bubu.agentworkspace.ui.office

import com.bubu.agentworkspace.ui.settings.AppLanguage
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bubu.agentworkspace.data.local.dao.AgentDao
import com.bubu.agentworkspace.data.local.dao.CollaborationDao
import com.bubu.agentworkspace.data.local.entity.CollaborationRunEntity
import com.bubu.agentworkspace.data.local.entity.CollaborationStepEntity
import com.bubu.agentworkspace.domain.model.Agent
import com.bubu.agentworkspace.domain.model.AgentStatus
import com.bubu.agentworkspace.domain.model.Provider
import com.bubu.agentworkspace.domain.usecase.CollaborationUseCase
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
 * Collaborate tab (v1.2, Group B item 5): the four group-chat
 * collaboration modes. The ViewModel only resolves agent ids to
 * [Agent] objects and validates the selection; the actual run is
 * executed by [CollaborationUseCase], which dispatches every step
 * through the agents' real adapters (a step with no adapter fails
 * visibly with "no_adapter", never invents a reply).
 */
@HiltViewModel
class CollaborationViewModel @Inject constructor(
    private val collaborationUseCase: CollaborationUseCase,
    private val collaborationDao: CollaborationDao,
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

    private val _runs = MutableStateFlow<List<CollaborationRunEntity>>(emptyList())
    val runs: StateFlow<List<CollaborationRunEntity>> = _runs.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    fun load(roomId: String?) {
        _roomId.value = roomId
        _error.value = null
        if (roomId == null) {
            _runs.value = emptyList()
            return
        }
        viewModelScope.launch {
            collaborationDao.runsForRoom(roomId).collect { _runs.value = it }
        }
    }

    /** Steps of one run, in creation order (the chain). Collected per run card. */
    fun stepsForRun(runId: String): Flow<List<CollaborationStepEntity>> =
        collaborationDao.stepsForRun(runId)

    private fun agentById(id: String): Agent? = agents.value.firstOrNull { it.id == id }

    fun startCommander(commanderId: String, delegateIds: List<String>, task: String, rounds: Int) {
        val commander = agentById(commanderId)
        val delegates = delegateIds.mapNotNull { agentById(it) }.filter { it.id != commanderId }
        when {
            task.isBlank() -> _error.value = AppLanguage.t("Tugas kosong", "Task is empty")
            commander == null -> _error.value = AppLanguage.t("Pilih agen commander", "Pick a commander agent")
            delegates.isEmpty() -> _error.value = AppLanguage.t("Pilih minimal satu delegasi (bukan commander)", "Pick at least one delegate (not the commander)")
            else -> runInScope(AppLanguage.t("Run commander dimulai", "Commander run started")) {
                collaborationUseCase.runCommander(_roomId.value ?: return@runInScope, commander, delegates, task.trim(), rounds)
            }
        }
    }

    fun startRelay(agentIdsInOrder: List<String>, task: String) {
        val ordered = agentIdsInOrder.mapNotNull { agentById(it) }
        when {
            task.isBlank() -> _error.value = AppLanguage.t("Tugas kosong", "Task is empty")
            ordered.size < 2 -> _error.value = AppLanguage.t("Relay butuh minimal 2 agen, berurutan", "Relay needs at least 2 agents, in order")
            else -> runInScope(AppLanguage.t("Relay dimulai", "Relay started")) {
                collaborationUseCase.runRelay(_roomId.value ?: return@runInScope, ordered, task.trim())
            }
        }
    }

    fun startParallel(agentIds: List<String>, question: String) {
        val picked = agentIds.mapNotNull { agentById(it) }
        when {
            question.isBlank() -> _error.value = AppLanguage.t("Pertanyaan kosong", "Question is empty")
            picked.isEmpty() -> _error.value = AppLanguage.t("Pilih minimal satu agen", "Pick at least one agent")
            else -> runInScope(AppLanguage.t("Diskusi paralel dimulai", "Parallel discussion started")) {
                collaborationUseCase.runParallel(_roomId.value ?: return@runInScope, picked, question.trim())
            }
        }
    }

    fun startReview(authorId: String, reviewerId: String, task: String, ticketId: String?) {
        val author = agentById(authorId)
        val reviewer = agentById(reviewerId)
        when {
            task.isBlank() -> _error.value = AppLanguage.t("Tugas kosong", "Task is empty")
            author == null -> _error.value = AppLanguage.t("Pilih agen penulis", "Pick an author agent")
            reviewer == null -> _error.value = AppLanguage.t("Pilih agen reviewer", "Pick a reviewer agent")
            else -> runInScope(AppLanguage.t("Review dimulai", "Review started")) {
                collaborationUseCase.runReview(
                    _roomId.value ?: return@runInScope, author, reviewer, task.trim(),
                    ticketId?.trim()?.takeIf { it.isNotEmpty() },
                )
            }
        }
    }

    private fun runInScope(startedNotice: String, block: suspend () -> Unit) {
        val roomId = _roomId.value
        if (roomId == null) {
            _error.value = AppLanguage.t("Belum ada channel dipilih", "No channel selected")
            return
        }
        if (_busy.value) {
            _error.value = AppLanguage.t("Run kolaborasi sedang berjalan", "A collaboration run is already in progress")
            return
        }
        _error.value = null
        _busy.value = true
        _notice.value = startedNotice
        viewModelScope.launch {
            try {
                block()
                _notice.value = AppLanguage.t("Run selesai — lihat kartu run di bawah", "Run finished — see the run card below")
            } catch (e: IllegalArgumentException) {
                _error.value = e.message ?: AppLanguage.t("Pengaturan kolaborasi tidak valid", "Invalid collaboration setup")
            } catch (_: Exception) {
                _error.value = AppLanguage.t("Run kolaborasi gagal (error)", "Collaboration run failed (error)")
            } finally {
                _busy.value = false
            }
        }
    }

    fun clearMessages() {
        _error.value = null
        _notice.value = null
    }
}
