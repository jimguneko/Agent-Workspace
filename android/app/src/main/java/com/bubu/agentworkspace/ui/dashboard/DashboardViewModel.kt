package com.bubu.agentworkspace.ui.dashboard

import com.bubu.agentworkspace.ui.settings.AppLanguage
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bubu.agentworkspace.ai.adapter.AdapterFactory
import com.bubu.agentworkspace.ai.adapter.UsageRecorder
import com.bubu.agentworkspace.data.local.SeedDataInitializer
import com.bubu.agentworkspace.data.local.dao.AgentDao
import com.bubu.agentworkspace.data.local.dao.AuditLogDao
import com.bubu.agentworkspace.data.local.dao.TicketDao
import com.bubu.agentworkspace.data.local.entity.AgentEntity
import com.bubu.agentworkspace.data.local.entity.AuditLogEntity
import com.bubu.agentworkspace.di.AdapterRegistry
import com.bubu.agentworkspace.domain.model.Agent
import com.bubu.agentworkspace.domain.model.AgentStatus
import com.bubu.agentworkspace.domain.model.BroadcastDeliveryReport
import com.bubu.agentworkspace.domain.model.Provider
import com.bubu.agentworkspace.domain.model.Role
import com.bubu.agentworkspace.domain.usecase.BroadcastUseCase
import com.bubu.agentworkspace.domain.usecase.SmartSwitchUseCase
import com.bubu.agentworkspace.domain.usecase.WorkingTracker
import com.bubu.agentworkspace.security.ApiKeyStore
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Agent Management Dashboard (spec §4A). Max 20 agent slots (v1.2.1, Master 11 Des 2026). */
@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val agentDao: AgentDao,
    private val ticketDao: TicketDao,
    private val auditLogDao: AuditLogDao,
    private val apiKeyStore: ApiKeyStore,
    private val adapterRegistry: AdapterRegistry,
    private val usageRecorder: UsageRecorder,
    workingTracker: WorkingTracker,
    private val adapterFactory: AdapterFactory,
    private val broadcastUseCase: BroadcastUseCase,
    private val seedDataInitializer: SeedDataInitializer,
) : ViewModel() {

    companion object {
        const val MAX_AGENTS = 20
    }

    /** Agents from Room, mapped to the domain model (with live Keystore key presence). */
    val agents: StateFlow<List<Agent>> = agentDao.allAgents()
        .map { entities -> entities.map { it.toDomainAgent(apiKeyStore.hasApiKey(it.id)) } }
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
                    AppLanguage.t("Smart Switch: ${pick.agent.name} (kuota tak terbatas)", "Smart Switch: ${pick.agent.name} (unlimited quota)")
                } else {
                    AppLanguage.t("Smart Switch: ${pick.agent.name} (sisa kuota ${pick.remaining})", "Smart Switch: ${pick.agent.name} (${pick.remaining} quota left)")
                }
            }
            is SmartSwitchUseCase.Pick.NoQuotaData -> {
                _smartPickId.value = null
                _message.value = AppLanguage.t("Smart Switch: tidak ada agen dengan data kuota — tidak bisa memilih", "Smart Switch: no agent has quota data — cannot pick")
            }
        }
    }

    private val _broadcastReport = MutableStateFlow<BroadcastDeliveryReport?>(null)
    val broadcastReport: StateFlow<BroadcastDeliveryReport?> = _broadcastReport.asStateFlow()

    init {
        viewModelScope.launch {
            seedDataInitializer.ensureSeededOnce()
            adapterFactory.restoreAll()
            _pendingCount.value = ticketDao.pendingCount()
        }
    }

    /** Global refresh: re-read pending tasks and re-sync adapters. */
    fun refresh() {
        viewModelScope.launch {
            adapterFactory.restoreAll()
            _pendingCount.value = ticketDao.pendingCount()
            _message.value = AppLanguage.t("Disegarkan", "Refreshed")
        }
    }

    fun clearMessage() {
        _message.value = null
    }

    fun clearBroadcastReport() {
        _broadcastReport.value = null
    }

    fun defaultModelFor(provider: Provider): String = adapterFactory.defaultModelFor(provider)

    /** Register a new AI agent across any of the 5 providers. */
    fun addAgent(
        name: String,
        emailOrId: String,
        provider: Provider,
        apiKey: String = "",
        rolePrompt: String = "",
        modelName: String = "",
        proxyUrl: String = "",
        webhookUrl: String = "",
        isModerator: Boolean = false,
        canSelfApprove: Boolean = false,
    ) {
        val trimmedName = name.trim()
        val trimmedId = emailOrId.trim()
        if (trimmedName.isEmpty() || trimmedId.isEmpty()) {
            _message.value = AppLanguage.t("Nama dan email / ID wajib diisi", "Name and email / ID are required")
            return
        }
        viewModelScope.launch {
            if (agentDao.allAgentsOnce().size >= MAX_AGENTS) {
                _message.value = AppLanguage.t("Batas agen tercapai ($MAX_AGENTS/$MAX_AGENTS) — edit atau hapus agen yang ada", "Agent limit reached ($MAX_AGENTS/$MAX_AGENTS) — edit or delete an existing agent")
                return@launch
            }
            val agentId = UUID.randomUUID().toString()
            val cleanKey = apiKey.trim()
            val hasValidKey = cleanKey.isNotEmpty() && apiKeyStore.saveApiKey(agentId, cleanKey)
            val entity = AgentEntity(
                id = agentId,
                name = trimmedName,
                emailOrId = trimmedId,
                provider = provider.name,
                status = if (hasValidKey) AgentStatus.IDLE.name else AgentStatus.OFFLINE.name,
                lastSeenAtMillis = if (hasValidKey) System.currentTimeMillis() else null,
                canSelfApprove = canSelfApprove,
                webhookUrl = webhookUrl.trim().ifEmpty { null },
                rolePrompt = rolePrompt.trim(),
                modelName = modelName.trim(),
                proxyUrl = proxyUrl.trim().ifEmpty { null },
                isModerator = isModerator,
            )
            agentDao.insert(entity)
            if (hasValidKey) {
                adapterFactory.registerForEntity(entity, cleanKey)
            }
            recordAudit(agentId, trimmedName, "agent.added", "Agen $trimmedName ($provider) ditambahkan${if (hasValidKey) " + API key aktif" else ""}")
            _message.value = when {
                cleanKey.isEmpty() -> AppLanguage.t("Agen $trimmedName ditambahkan (API key belum diisi — isi lewat tombol Edit)", "Agent $trimmedName added (no API key yet — add it via Edit)")
                hasValidKey -> AppLanguage.t("Agen $trimmedName siap digunakan ($provider adapter aktif)", "Agent $trimmedName is ready ($provider adapter active)")
                else -> AppLanguage.t("Agen $trimmedName ditambahkan, tetapi API key gagal disimpan ke Keystore", "Agent $trimmedName added, but the API key could not be saved to the Keystore")
            }
        }
    }

    /** Update an existing agent's config and optionally set/replace its Keystore API key. */
    fun updateAgent(
        existingId: String,
        name: String,
        emailOrId: String,
        provider: Provider,
        newApiKey: String,
        rolePrompt: String,
        modelName: String,
        proxyUrl: String,
        webhookUrl: String,
        isModerator: Boolean,
        canSelfApprove: Boolean,
    ) {
        val trimmedName = name.trim()
        val trimmedId = emailOrId.trim()
        if (trimmedName.isEmpty() || trimmedId.isEmpty()) {
            _message.value = AppLanguage.t("Nama dan email / ID wajib diisi", "Name and email / ID are required")
            return
        }
        viewModelScope.launch {
            val old = agentDao.byId(existingId) ?: return@launch
            val cleanNewKey = newApiKey.trim()
            if (cleanNewKey.isNotEmpty()) {
                apiKeyStore.saveApiKey(existingId, cleanNewKey)
            }
            val effectiveKey = apiKeyStore.loadApiKey(existingId)
            val updated = old.copy(
                name = trimmedName,
                emailOrId = trimmedId,
                provider = provider.name,
                status = if (effectiveKey != null) AgentStatus.IDLE.name else AgentStatus.OFFLINE.name,
                lastSeenAtMillis = if (effectiveKey != null) System.currentTimeMillis() else old.lastSeenAtMillis,
                rolePrompt = rolePrompt.trim(),
                modelName = modelName.trim(),
                proxyUrl = proxyUrl.trim().ifEmpty { null },
                webhookUrl = webhookUrl.trim().ifEmpty { null },
                isModerator = isModerator,
                canSelfApprove = canSelfApprove,
            )
            agentDao.insert(updated)
            if (effectiveKey != null) {
                adapterFactory.registerForEntity(updated, effectiveKey)
            } else {
                adapterRegistry.unregister(existingId)
            }
            recordAudit(existingId, trimmedName, "agent.updated", "Konfigurasi agen $trimmedName ($provider) diperbarui")
            _message.value = if (effectiveKey != null) {
                AppLanguage.t("Agen $trimmedName diperbarui ($provider adapter aktif)", "Agent $trimmedName updated ($provider adapter active)")
            } else {
                AppLanguage.t("Agen $trimmedName diperbarui (API key belum diisi)", "Agent $trimmedName updated (no API key yet)")
            }
        }
    }

    /** Lightweight API key + network liveness check without consuming chat tokens. */
    fun pingAgent(agent: Agent) {
        viewModelScope.launch {
            val adapter = adapterFactory.ensureAdapter(agent.id)
            if (adapter == null) {
                _message.value = "${agent.name}: belum ada API key — tap Edit untuk mengisi"
                return@launch
            }
            _message.value = AppLanguage.t("Mengecek koneksi ${agent.name} (${agent.provider})…", "Checking connection ${agent.name} (${agent.provider})…")
            val ok = adapter.ping()
            val now = System.currentTimeMillis()
            if (ok) {
                agentDao.updateLastSeen(agent.id, now)
                agentDao.updateStatus(agent.id, AgentStatus.IDLE.name)
                recordAudit(agent.id, agent.name, "agent.ping_ok", "Ping koneksi ${agent.name} sukses")
                _message.value = "✅ ${agent.name} (${agent.provider}) online & API key valid"
            } else {
                agentDao.updateStatus(agent.id, AgentStatus.ERROR.name)
                recordAudit(agent.id, agent.name, "agent.ping_failed", "Ping koneksi ${agent.name} gagal")
                _message.value = "❌ ${agent.name}: koneksi gagal atau API key ditolak"
            }
        }
    }

    /** Logout session: clear in-memory adapter + delete Keystore API key, keep agent row. */
    fun logoutAgent(agent: Agent) {
        viewModelScope.launch {
            adapterRegistry.unregister(agent.id)
            apiKeyStore.deleteApiKey(agent.id)
            agentDao.updateStatus(agent.id, AgentStatus.OFFLINE.name)
            recordAudit(agent.id, agent.name, "agent.logout", "Sesi & API key ${agent.name} dihapus dari Keystore")
            _message.value = AppLanguage.t("Sesi ${agent.name} di-logout (API key dihapus dari Keystore)", "Session for ${agent.name} logged out (API key removed from Keystore)")
        }
    }

    /** Delete the agent row AND its live adapter + stored API key. */
    fun deleteAgent(agent: Agent) {
        viewModelScope.launch {
            adapterRegistry.unregister(agent.id)
            apiKeyStore.deleteApiKey(agent.id)
            agentDao.byId(agent.id)?.let { agentDao.delete(it) }
            recordAudit(agent.id, agent.name, "agent.deleted", "Agen ${agent.name} dihapus")
            _message.value = AppLanguage.t("Agen ${agent.name} dihapus", "Agent ${agent.name} deleted")
        }
    }

    fun sendBroadcast(body: String, recipientIds: List<String>) {
        viewModelScope.launch {
            try {
                _message.value = AppLanguage.t("Mengirim broadcast ke ${recipientIds.size} agen…", "Sending broadcast to ${recipientIds.size} agents…")
                val report = broadcastUseCase(
                    roomId = SeedDataInitializer.ROOM_GENERAL_ID,
                    senderId = SeedDataInitializer.OWNER_USER_ID,
                    senderRole = Role.ADMIN,
                    body = body,
                    recipientAgentIds = recipientIds,
                )
                _broadcastReport.value = report
                _message.value = AppLanguage.t("Broadcast selesai: ${report.sentCount}/${report.total} terkirim", "Broadcast done: ${report.sentCount}/${report.total} sent")
            } catch (e: Exception) {
                _message.value = e.message ?: AppLanguage.t("Broadcast gagal", "Broadcast failed")
            }
        }
    }

    private suspend fun recordAudit(agentId: String?, actorName: String, action: String, summary: String) {
        auditLogDao.insert(
            AuditLogEntity(
                id = UUID.randomUUID().toString(),
                action = action,
                actorId = agentId ?: actorName,
                targetId = agentId ?: "",
                targetType = "agent",
                detail = summary,
                createdAtMillis = System.currentTimeMillis(),
            ),
        )
    }

    private fun AgentEntity.toDomainAgent(hasKey: Boolean): Agent =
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
            modelName = modelName,
            proxyUrl = proxyUrl,
            isModerator = isModerator,
            canSelfApprove = canSelfApprove,
            webhookUrl = webhookUrl,
            hasApiKey = hasKey,
        )
}
