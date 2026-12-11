package com.bubu.agentworkspace.ui.office

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bubu.agentworkspace.data.local.dao.AgentDao
import com.bubu.agentworkspace.data.local.dao.JobQueueDao
import com.bubu.agentworkspace.data.local.dao.KnowledgeDao
import com.bubu.agentworkspace.data.local.dao.MessageDao
import com.bubu.agentworkspace.data.local.dao.RoomDao
import com.bubu.agentworkspace.data.local.dao.TicketApproverDao
import com.bubu.agentworkspace.data.local.dao.TicketDao
import com.bubu.agentworkspace.data.local.entity.JobQueueEntity
import com.bubu.agentworkspace.data.local.entity.MessageEntity
import com.bubu.agentworkspace.data.local.entity.RoomApproverEntity
import com.bubu.agentworkspace.data.local.entity.TicketApproverEntity
import com.bubu.agentworkspace.data.local.entity.TicketEntity
import com.bubu.agentworkspace.domain.model.Agent
import com.bubu.agentworkspace.domain.model.ApprovalPolicy
import com.bubu.agentworkspace.domain.model.ChannelType
import com.bubu.agentworkspace.domain.model.ChatMessage
import com.bubu.agentworkspace.domain.model.AttachmentKind
import com.bubu.agentworkspace.domain.model.ComposerAttachment
import com.bubu.agentworkspace.domain.model.MentionKind
import com.bubu.agentworkspace.domain.model.OfficeChannel
import com.bubu.agentworkspace.domain.model.Role
import com.bubu.agentworkspace.domain.model.Ticket
import com.bubu.agentworkspace.domain.model.TicketState
import com.bubu.agentworkspace.domain.usecase.AgentDispatch
import com.bubu.agentworkspace.domain.usecase.AuditLogger
import com.bubu.agentworkspace.domain.usecase.MentionParser
import com.bubu.agentworkspace.domain.usecase.SmartSwitchUseCase
import com.bubu.agentworkspace.domain.usecase.TicketQueueUseCase
import com.bubu.agentworkspace.domain.usecase.WorkingTracker
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Office ViewModel (docs/04 §1). Owns channel selection, chat, and the
 * Task Board. It does NOT own Broadcast/Monitor/Keep-Alive state.
 *
 * Guards enforced here (not just in the UI):
 * - + Channel: Admin/Moderator only.
 * - Quoted reply must be in the same room (MessageDao.byIdInRoom).
 * - @all / Broadcast are disabled in DM rooms (MentionParser + caller).
 * - Ticket state changes go through TicketState.canTransition only.
 * - Attachments: files max 20 MB, stored by reference, never base64 inline.
 * - Approve/Reject (v1.2): role/delegated-approver gate + 4-eyes rule
 *   (Ticket.canApprove); every decision is written to the audit log.
 * - @mention dispatch (v1.2): @name/@ai route ONLY to that agent's
 *   adapter; no adapter -> a visible "no_adapter" system message,
 *   never a pretended delivery.
 */
data class OfficeUiState(
    val channels: List<OfficeChannel> = emptyList(),
    val selectedChannelId: String? = null,
    val messages: List<ChatMessage> = emptyList(),
    val tickets: List<TicketEntity> = emptyList(),
    val agents: List<Agent> = emptyList(),
    val queueItems: List<JobQueueEntity> = emptyList(),
    /** Agents @-mentioned that have not replied yet ("Waiting: <name>"). */
    val waitingAgentNames: List<String> = emptyList(),
    val ticketApprovers: List<TicketApproverEntity> = emptyList(),
    val roomApprovers: List<RoomApproverEntity> = emptyList(),
    val replyToId: String? = null,
    val error: String? = null,
    val notice: String? = null,
    /** Smart Switch pick (v1.2 item 6): agent NAME to @-mention in the
     *  composer, so the next message goes to the agent with the most
     *  remaining quota. Null when no pick was made. */
    val smartSwitchMention: String? = null,
    val currentRole: Role = Role.MEMBER,
    val currentUserId: String = "",
)

@HiltViewModel
class OfficeViewModel @Inject constructor(
    private val messageDao: MessageDao,
    private val ticketDao: TicketDao,
    private val approverDao: TicketApproverDao,
    @Suppress("unused") private val knowledgeDao: KnowledgeDao,
    private val roomDao: RoomDao,
    private val agentDao: AgentDao,
    private val jobQueueDao: JobQueueDao,
    private val agentDispatch: AgentDispatch,
    private val workingTracker: WorkingTracker,
    private val auditLogger: AuditLogger,
) : ViewModel() {

    private val _state = MutableStateFlow(OfficeUiState())
    val state: StateFlow<OfficeUiState> = _state.asStateFlow()

    private val queueUseCase = TicketQueueUseCase()

    init {
        // Channels are Rooms in Room (docs/04 §1.1) — load them, do not leave the sidebar empty.
        viewModelScope.launch {
            roomDao.allRooms().collect { rooms ->
                val channels = rooms.map {
                    OfficeChannel(
                        id = it.id,
                        name = it.name,
                        channelType = runCatching { ChannelType.valueOf(it.channelType) }
                            .getOrDefault(ChannelType.GENERAL),
                        isDm = it.isDm,
                        coManagerAgentId = it.coManagerAgentId,
                    )
                }
                _state.value = _state.value.copy(
                    channels = channels,
                    selectedChannelId = _state.value.selectedChannelId ?: channels.firstOrNull()?.id,
                )
                _state.value.selectedChannelId?.let { selectChannel(it) }
            }
        }
        // Agents (for @mention resolution, approver pickers, waiting names).
        viewModelScope.launch {
            agentDao.allAgents().collect { entities ->
                val agents = entities.map { entity ->
                    Agent(
                        id = entity.id,
                        name = entity.name,
                        emailOrId = entity.emailOrId,
                        provider = runCatching { com.bubu.agentworkspace.domain.model.Provider.valueOf(entity.provider) }
                            .getOrDefault(com.bubu.agentworkspace.domain.model.Provider.CUSTOM),
                        status = runCatching { com.bubu.agentworkspace.domain.model.AgentStatus.valueOf(entity.status) }
                            .getOrDefault(com.bubu.agentworkspace.domain.model.AgentStatus.OFFLINE),
                        quotaLimit = entity.quotaLimit,
                        quotaUsed = entity.quotaUsed,
                        quotaResetsAtMillis = entity.quotaResetsAtMillis,
                        lastSeenAtMillis = entity.lastSeenAtMillis,
                    )
                }
                _state.value = _state.value.copy(agents = agents)
                refreshWaitingNames()
            }
        }
        // Queue-status view (v1.2 item 2): live list of JobQueue items.
        viewModelScope.launch {
            jobQueueDao.allFlow().collect { jobs ->
                _state.value = _state.value.copy(queueItems = jobs)
            }
        }
        // "Waiting:" — agents @-mentioned that have not replied yet.
        viewModelScope.launch {
            workingTracker.waiting.collect {
                refreshWaitingNames()
            }
        }
    }

    private fun refreshWaitingNames() {
        val agents = _state.value.agents
        val names = workingTracker.waiting.value.keys.mapNotNull { id ->
            agents.firstOrNull { it.id == id }?.name ?: id.take(8)
        }
        _state.value = _state.value.copy(waitingAgentNames = names)
    }

    fun setIdentity(userId: String, role: Role) {
        _state.value = _state.value.copy(currentUserId = userId, currentRole = role)
    }

    fun setChannels(channels: List<OfficeChannel>) {
        _state.value = _state.value.copy(channels = channels)
    }

    fun selectChannel(channelId: String) {
        _state.value = _state.value.copy(selectedChannelId = channelId, replyToId = null, error = null)
        viewModelScope.launch {
            messageDao.messagesForRoom(channelId).collect { entities ->
                _state.value = _state.value.copy(messages = entities.map { it.toChatMessage() })
            }
        }
        viewModelScope.launch {
            ticketDao.ticketsForRoom(channelId).collect { tickets ->
                // Approvers for these tickets + the room, so the Task Board
                // can show Approve/Reject buttons for delegated approvers
                // without opening the Approvers dialog first.
                val ticketApprovers = tickets.flatMap { approverDao.forTicket(it.id) }
                val roomApprovers = approverDao.forRoom(channelId)
                _state.value = _state.value.copy(
                    tickets = tickets,
                    ticketApprovers = ticketApprovers,
                    roomApprovers = roomApprovers,
                )
            }
        }
    }

    /** + Channel — Admin/Moderator only. The caller persists the channel. */
    fun canCreateChannel(): Boolean =
        _state.value.currentRole == Role.ADMIN || _state.value.currentRole == Role.MODERATOR

    fun startReply(messageId: String) {
        _state.value = _state.value.copy(replyToId = messageId)
    }

    fun cancelReply() {
        _state.value = _state.value.copy(replyToId = null)
    }

    /**
     * Send a chat message. [members] is used only for @mention resolution;
     * unresolved mentions stay plain text (MentionParser). Registered
     * agents are always added to the member list, so @name works in Solo
     * even when the caller passes no members.
     *
     * After the message is stored, every resolved @name/@ai agent target
     * is dispatched to its adapter (only that agent). No adapter ->
     * a visible "no_adapter" system message, never a pretended delivery.
     */
    fun sendMessage(
        body: String,
        members: List<MentionParser.RoomMember>,
        coManagerAgentId: String?,
        attachments: List<ComposerAttachment> = emptyList(),
    ) {
        val channelId = _state.value.selectedChannelId ?: run {
            // Audit v1.1 fix #2: never fail silently — the user must see why.
            _state.value = _state.value.copy(error = "Belum ada channel — buat channel dulu")
            return
        }
        val channel = _state.value.channels.firstOrNull { it.id == channelId }
        val isDm = channel?.isDm == true
        val trimmed = body.trim()
        if (trimmed.isEmpty() && attachments.isEmpty()) return
        val oversized = attachments.firstOrNull {
            it.kind == AttachmentKind.FILE &&
                (it.sizeBytes ?: 0) > ComposerAttachment.MAX_FILE_BYTES
        }
        if (oversized != null) {
            _state.value = _state.value.copy(error = "File too large (max 20 MB): ${oversized.displayName}")
            return
        }
        // Solo members = caller members + every registered agent.
        val agentMembers = _state.value.agents.map {
            MentionParser.RoomMember(
                id = it.id, name = it.name, kind = MentionKind.AGENT,
                provider = it.provider.name.lowercase(),
            )
        }
        val allMembers = (members + agentMembers).distinctBy { it.id }
        val resolution = MentionParser.parse(trimmed, allMembers, coManagerAgentId, isDm)
        viewModelScope.launch {
            // Quoted reply must be in the same room.
            val replyTo = _state.value.replyToId?.let { messageDao.byIdInRoom(it, channelId) }
            if (_state.value.replyToId != null && replyTo == null) {
                _state.value = _state.value.copy(error = "Quoted message is not in this room", replyToId = null)
                return@launch
            }
            messageDao.insert(
                MessageEntity(
                    id = UUID.randomUUID().toString(),
                    roomId = channelId,
                    senderId = _state.value.currentUserId,
                    senderName = "You",
                    body = trimmed,
                    replyToId = replyTo?.id,
                    mentionTargetIds = resolution.targets.mapNotNull { it.targetId }.joinToString(","),
                    createdAtMillis = System.currentTimeMillis(),
                ),
            )
            _state.value = _state.value.copy(replyToId = null, error = null)
            // @mention dispatch (v1.2 item 5): only the mentioned agents.
            val recipientIds = MentionParser.expandRecipients(resolution, allMembers, _state.value.currentUserId)
            val agentTargets = recipientIds
                .mapNotNull { id -> _state.value.agents.firstOrNull { it.id == id } }
                .take(10) // same cap as Broadcast (docs/03 §1)
            for (agent in agentTargets) {
                workingTracker.markWaiting(agent.id)
            }
            refreshWaitingNames()
            for (agent in agentTargets) {
                val outcome = agentDispatch.dispatch(agent.id, channelId, "", trimmed)
                val injected = when (outcome) {
                    is AgentDispatch.Result.Delivered -> outcome.injectedEntryIds
                    is AgentDispatch.Result.NoAdapter -> outcome.injectedEntryIds
                    is AgentDispatch.Result.Failed -> outcome.injectedEntryIds
                }
                if (injected.isNotEmpty()) {
                    auditLogger.log("knowledge.injected", _state.value.currentUserId, agent.id, "agent", "entries=${injected.size}")
                }
                when (outcome) {
                    is AgentDispatch.Result.Delivered -> {
                        auditLogger.log("mention.dispatch", _state.value.currentUserId, agent.id, "agent", "delivered")
                        messageDao.insert(
                            MessageEntity(
                                id = UUID.randomUUID().toString(),
                                roomId = channelId,
                                senderId = agent.id,
                                senderName = agent.name,
                                senderType = "agent",
                                body = outcome.text ?: "(agent replied with no text)",
                                createdAtMillis = System.currentTimeMillis(),
                            ),
                        )
                    }
                    is AgentDispatch.Result.NoAdapter -> {
                        auditLogger.log("mention.dispatch", _state.value.currentUserId, agent.id, "agent", "no_adapter")
                        messageDao.insert(
                            MessageEntity(
                                id = UUID.randomUUID().toString(),
                                roomId = channelId,
                                senderId = "system",
                                senderName = "System",
                                senderType = "system",
                                body = "no_adapter — agent ${agent.name} has no working adapter",
                                createdAtMillis = System.currentTimeMillis(),
                            ),
                        )
                    }
                    is AgentDispatch.Result.Failed -> {
                        auditLogger.log("mention.dispatch", _state.value.currentUserId, agent.id, "agent", "failed:${outcome.error}")
                        messageDao.insert(
                            MessageEntity(
                                id = UUID.randomUUID().toString(),
                                roomId = channelId,
                                senderId = "system",
                                senderName = "System",
                                senderType = "system",
                                body = "agent ${agent.name} failed: ${outcome.error}",
                                createdAtMillis = System.currentTimeMillis(),
                            ),
                        )
                    }
                }
                workingTracker.clearWaiting(agent.id)
            }
            refreshWaitingNames()
        }
    }

    fun ackMessage(messageId: String) {
        viewModelScope.launch {
            messageDao.insertAck(
                com.bubu.agentworkspace.data.local.entity.MessageAckEntity(
                    messageId = messageId,
                    ackerId = _state.value.currentUserId,
                    ackedAtMillis = System.currentTimeMillis(),
                ),
            )
        }
    }

    /**
     * Task Board move (drag or button). The state machine is the guard:
     * illegal transitions are rejected here, never applied. Moving to
     * DONE stamps completedAtMillis (v1.2 item 7); every move is audited.
     */
    fun moveTicket(ticket: TicketEntity, to: TicketState) {
        val from = runCatching { TicketState.valueOf(ticket.state) }.getOrNull() ?: return
        if (!TicketState.canTransition(from, to)) {
            _state.value = _state.value.copy(error = "Cannot move ${ticket.title}: $from -> $to is not allowed")
            return
        }
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val updated = ticket.copy(
                state = to.name,
                completedAtMillis = if (to == TicketState.DONE) ticket.completedAtMillis ?: now else ticket.completedAtMillis,
                updatedAtMillis = now,
            )
            ticketDao.update(updated)
            auditLogger.log("ticket.transition", _state.value.currentUserId, ticket.id, "ticket", "$from->$to")
            _state.value = _state.value.copy(error = null)
        }
    }

    suspend fun isDelegatedApprover(ticketId: String, userId: String): Boolean =
        approverDao.forTicket(ticketId).any { it.approverId == userId } ||
            approverDao.forRoom(_state.value.selectedChannelId ?: "").any { it.userOrAgentId == userId }

    /** Approval policy for the current user (4-eyes, docs/04 §2.3). */
    private suspend fun approvalPolicy(): ApprovalPolicy {
        val room = _state.value.selectedChannelId?.let { roomDao.byId(it) }
        val self = agentDao.byId(_state.value.currentUserId)?.canSelfApprove ?: false
        return ApprovalPolicy(
            roomRequiresApproval = room?.requireApproval ?: true,
            roomAllowsSelfApprove = false,
            approverCanSelfApprove = self,
        )
    }

    /** May the current user approve tickets at all (role or delegation)? */
    private suspend fun mayApprove(ticketId: String): Boolean {
        val role = _state.value.currentRole
        if (role == Role.ADMIN || role == Role.MODERATOR || role == Role.REVIEWER) return true
        return isDelegatedApprover(ticketId, _state.value.currentUserId)
    }

    /**
     * Approve a REVIEW ticket -> DONE (v1.2 item 6). Gated by role /
     * delegation + the 4-eyes rule; the decision + note are audited and
     * the completion timestamp is stamped. Reject sends it back to
     * IN_PROGRESS for rework.
     */
    fun approveTicket(ticket: TicketEntity, note: String = "") {
        viewModelScope.launch {
            val from = runCatching { TicketState.valueOf(ticket.state) }.getOrNull()
            if (from != TicketState.REVIEW) {
                _state.value = _state.value.copy(error = "Only REVIEW tickets can be approved")
                return@launch
            }
            if (!mayApprove(ticket.id)) {
                _state.value = _state.value.copy(error = "You cannot approve this ticket")
                return@launch
            }
            if (!queueUseCase.canApproveTransition(ticket.toDomainTicket(), _state.value.currentUserId, approvalPolicy())) {
                _state.value = _state.value.copy(error = "4-eyes rule: cannot approve your own ticket (self-approve is off)")
                return@launch
            }
            val now = System.currentTimeMillis()
            ticketDao.update(
                ticket.copy(
                    state = TicketState.DONE.name,
                    completedAtMillis = ticket.completedAtMillis ?: now,
                    isQueued = false,
                    updatedAtMillis = now,
                ),
            )
            auditLogger.log("ticket.approved", _state.value.currentUserId, ticket.id, "ticket", note.take(140))
            _state.value = _state.value.copy(error = null, notice = "Ticket approved: ${ticket.title}")
        }
    }

    fun rejectTicket(ticket: TicketEntity, note: String = "") {
        viewModelScope.launch {
            val from = runCatching { TicketState.valueOf(ticket.state) }.getOrNull()
            if (from != TicketState.REVIEW) {
                _state.value = _state.value.copy(error = "Only REVIEW tickets can be rejected")
                return@launch
            }
            if (!mayApprove(ticket.id)) {
                _state.value = _state.value.copy(error = "You cannot reject this ticket")
                return@launch
            }
            val now = System.currentTimeMillis()
            ticketDao.update(ticket.copy(state = TicketState.IN_PROGRESS.name, updatedAtMillis = now))
            auditLogger.log("ticket.rejected", _state.value.currentUserId, ticket.id, "ticket", note.take(140))
            _state.value = _state.value.copy(error = null, notice = "Ticket sent back for rework: ${ticket.title}")
        }
    }

    /**
     * Queue a REVIEW / IN_PROGRESS ticket for the FIFO worker (v1.2
     * item 2). Approval-gated via TicketQueueUseCase.canQueue; Queued
     * is a flag on the ticket, never a new state.
     */
    fun queueTicket(ticket: TicketEntity) {
        viewModelScope.launch {
            val domain = ticket.toDomainTicket()
            val isApproved = domain.state == TicketState.REVIEW &&
                (mayApprove(ticket.id))
            val isDelegated = isDelegatedApprover(ticket.id, _state.value.currentUserId)
            val result = queueUseCase.canQueue(
                domain, approvalPolicy(), isApproved, isDelegated, System.currentTimeMillis(),
            )
            when (result) {
                is TicketQueueUseCase.QueueResult.Rejected -> {
                    _state.value = _state.value.copy(error = "Cannot queue: ${result.reason}")
                }
                is TicketQueueUseCase.QueueResult.Queued -> {
                    ticketDao.update(
                        ticket.copy(
                            isQueued = true,
                            queuedAtMillis = result.ticket.queuedAtMillis,
                            updatedAtMillis = System.currentTimeMillis(),
                        ),
                    )
                    jobQueueDao.insert(
                        JobQueueEntity(
                            id = result.job.id,
                            ticketId = result.job.ticketId,
                            attempts = result.job.attempts,
                            maxAttempts = result.job.maxAttempts,
                            status = result.job.status.name,
                            nextRetryAtMillis = result.job.nextRetryAtMillis,
                            lastError = result.job.lastError,
                            createdAtMillis = result.job.createdAtMillis,
                            updatedAtMillis = result.job.updatedAtMillis,
                        ),
                    )
                    auditLogger.log("ticket.queued", _state.value.currentUserId, ticket.id, "ticket", "job=${result.job.id}")
                    _state.value = _state.value.copy(error = null, notice = "Ticket queued: ${ticket.title}")
                }
            }
        }
    }

    /** Approver delegation (v1.2 item 2): Admin/Moderator only, audited. */
    fun loadApprovers(ticketId: String, roomId: String) {
        viewModelScope.launch {
            val freshTicket = approverDao.forTicket(ticketId)
            val freshRoom = approverDao.forRoom(roomId)
            // Merge, don't replace: the Task Board keeps approvers for
            // every ticket in the room (Approve-button visibility).
            val mergedTicket = (_state.value.ticketApprovers.filter { it.ticketId != ticketId } + freshTicket)
                .distinctBy { it.ticketId to it.approverId }
            _state.value = _state.value.copy(
                ticketApprovers = mergedTicket,
                roomApprovers = freshRoom,
            )
        }
    }

    fun grantApprover(ticketId: String, approverId: String) {
        if (_state.value.currentRole != Role.ADMIN && _state.value.currentRole != Role.MODERATOR) {
            _state.value = _state.value.copy(error = "Only Admin/Moderator can grant approvers")
            return
        }
        viewModelScope.launch {
            approverDao.grant(
                TicketApproverEntity(
                    ticketId = ticketId,
                    approverId = approverId,
                    grantedById = _state.value.currentUserId,
                    grantedAtMillis = System.currentTimeMillis(),
                ),
            )
            auditLogger.log("approver.granted", _state.value.currentUserId, ticketId, "ticket", "approver=$approverId")
            loadApprovers(ticketId, _state.value.selectedChannelId ?: "")
        }
    }

    fun revokeApprover(ticketId: String, approverId: String) {
        if (_state.value.currentRole != Role.ADMIN && _state.value.currentRole != Role.MODERATOR) {
            _state.value = _state.value.copy(error = "Only Admin/Moderator can revoke approvers")
            return
        }
        viewModelScope.launch {
            approverDao.revoke(ticketId, approverId)
            auditLogger.log("approver.revoked", _state.value.currentUserId, ticketId, "ticket", "approver=$approverId")
            loadApprovers(ticketId, _state.value.selectedChannelId ?: "")
        }
    }

    fun grantRoomApprover(roomId: String, userOrAgentId: String, scope: String = "ticket") {
        if (_state.value.currentRole != Role.ADMIN && _state.value.currentRole != Role.MODERATOR) {
            _state.value = _state.value.copy(error = "Only Admin/Moderator can grant approvers")
            return
        }
        viewModelScope.launch {
            approverDao.grantRoom(
                RoomApproverEntity(
                    roomId = roomId,
                    userOrAgentId = userOrAgentId,
                    scope = scope,
                    grantedById = _state.value.currentUserId,
                    grantedAtMillis = System.currentTimeMillis(),
                ),
            )
            auditLogger.log("approver.granted", _state.value.currentUserId, roomId, "room", "approver=$userOrAgentId scope=$scope")
            _state.value = _state.value.copy(roomApprovers = approverDao.forRoom(roomId))
        }
    }

    fun revokeRoomApprover(roomId: String, userOrAgentId: String) {
        if (_state.value.currentRole != Role.ADMIN && _state.value.currentRole != Role.MODERATOR) {
            _state.value = _state.value.copy(error = "Only Admin/Moderator can revoke approvers")
            return
        }
        viewModelScope.launch {
            approverDao.revokeRoom(roomId, userOrAgentId)
            auditLogger.log("approver.revoked", _state.value.currentUserId, roomId, "room", "approver=$userOrAgentId")
            _state.value = _state.value.copy(roomApprovers = approverDao.forRoom(roomId))
        }
    }

    fun clearNotice() {
        _state.value = _state.value.copy(notice = null)
    }

    /**
     * Smart Switch (v1.2 item 6): pick the agent with the most
     * remaining quota (SmartSwitchUseCase rule) and @-mention it in
     * the composer, so the next message is dispatched to that agent
     * via the normal @mention path. When no agent has quota data,
     * the notice says so instead of picking one at random.
     */
    fun smartSwitch() {
        when (val pick = SmartSwitchUseCase.pickBest(_state.value.agents)) {
            is SmartSwitchUseCase.Pick.AgentPick -> {
                val remaining = pick.remaining?.let { "$it quota left" } ?: "unlimited quota"
                _state.value = _state.value.copy(
                    smartSwitchMention = pick.agent.name,
                    notice = "Smart Switch: @${pick.agent.name} ($remaining)",
                )
            }
            is SmartSwitchUseCase.Pick.NoQuotaData -> {
                _state.value = _state.value.copy(
                    smartSwitchMention = null,
                    notice = "Smart Switch: no agent has quota data — cannot pick",
                )
            }
        }
    }

    fun clearSmartSwitchMention() {
        _state.value = _state.value.copy(smartSwitchMention = null)
    }

    private fun TicketEntity.toDomainTicket(): Ticket = Ticket(
        id = id,
        roomId = roomId,
        title = title,
        description = description,
        state = runCatching { TicketState.valueOf(state) }.getOrDefault(TicketState.OPEN),
        assigneeId = assigneeId,
        assigneeType = assigneeType,
        createdById = createdById,
        isQueued = isQueued,
        queuedAtMillis = queuedAtMillis,
        completedAtMillis = completedAtMillis,
        createdAtMillis = createdAtMillis,
        updatedAtMillis = updatedAtMillis,
    )

    private fun MessageEntity.toChatMessage(): ChatMessage = ChatMessage(
        id = id,
        roomId = roomId,
        senderId = senderId,
        senderName = senderName,
        senderType = senderType,
        body = body,
        createdAtMillis = createdAtMillis,
    )
}
