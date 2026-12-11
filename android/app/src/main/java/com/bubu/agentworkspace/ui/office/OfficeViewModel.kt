package com.bubu.agentworkspace.ui.office

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bubu.agentworkspace.data.local.dao.KnowledgeDao
import com.bubu.agentworkspace.data.local.dao.MessageDao
import com.bubu.agentworkspace.data.local.dao.RoomDao
import com.bubu.agentworkspace.data.local.dao.TicketApproverDao
import com.bubu.agentworkspace.data.local.dao.TicketDao
import com.bubu.agentworkspace.data.local.entity.MessageEntity
import com.bubu.agentworkspace.data.local.entity.TicketEntity
import com.bubu.agentworkspace.domain.model.ChannelType
import com.bubu.agentworkspace.domain.model.ChatMessage
import com.bubu.agentworkspace.domain.model.AttachmentKind
import com.bubu.agentworkspace.domain.model.ComposerAttachment
import com.bubu.agentworkspace.domain.model.OfficeChannel
import com.bubu.agentworkspace.domain.model.Role
import com.bubu.agentworkspace.domain.model.TicketState
import com.bubu.agentworkspace.domain.usecase.MentionParser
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
 */
data class OfficeUiState(
    val channels: List<OfficeChannel> = emptyList(),
    val selectedChannelId: String? = null,
    val messages: List<ChatMessage> = emptyList(),
    val tickets: List<TicketEntity> = emptyList(),
    val replyToId: String? = null,
    val error: String? = null,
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
) : ViewModel() {

    private val _state = MutableStateFlow(OfficeUiState())
    val state: StateFlow<OfficeUiState> = _state.asStateFlow()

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
                _state.value = _state.value.copy(tickets = tickets)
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
     * unresolved mentions stay plain text (MentionParser).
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
        val resolution = MentionParser.parse(trimmed, members, coManagerAgentId, isDm)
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
     * illegal transitions are rejected here, never applied.
     */
    fun moveTicket(ticket: TicketEntity, to: TicketState) {
        val from = runCatching { TicketState.valueOf(ticket.state) }.getOrNull() ?: return
        if (!TicketState.canTransition(from, to)) {
            _state.value = _state.value.copy(error = "Cannot move ${ticket.title}: $from -> $to is not allowed")
            return
        }
        viewModelScope.launch {
            ticketDao.update(ticket.copy(state = to.name, updatedAtMillis = System.currentTimeMillis()))
            _state.value = _state.value.copy(error = null)
        }
    }

    suspend fun isDelegatedApprover(ticketId: String, userId: String): Boolean =
        approverDao.forTicket(ticketId).any { it.approverId == userId } ||
            approverDao.forRoom(_state.value.selectedChannelId ?: "").any { it.userOrAgentId == userId }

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
