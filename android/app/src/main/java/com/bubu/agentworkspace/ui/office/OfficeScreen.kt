package com.bubu.agentworkspace.ui.office

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.bubu.agentworkspace.domain.model.AttachmentKind
import com.bubu.agentworkspace.domain.model.ComposerAttachment
import com.bubu.agentworkspace.domain.model.Role
import com.bubu.agentworkspace.domain.usecase.MentionParser

/**
 * Office screen (docs/04 §1): sidebar + Chat / Tasks tabs.
 * The sidebar is hidden on narrow screens in the real app (the caller
 * decides); this composable lays out sidebar + content side by side.
 *
 * v1.1 (docs/11): [pendingAttachment] is a file picked by the caller
 * (SAF picker) or a ticket picked in the dialog below; it is handed
 * to the composer once. Ticket attach picks from tickets that exist —
 * when there are none, the caller's [onAttachTicket] (a "no tickets
 * yet" message) runs instead of faking a picker.
 */
@Composable
fun OfficeScreen(
    viewModel: OfficeViewModel,
    members: List<MentionParser.RoomMember>,
    onCreateChannel: () -> Unit,
    onAttachFile: () -> Unit,
    onAttachTicket: () -> Unit,
    onOpenAgentDetail: (String) -> Unit,
    pendingAttachment: ComposerAttachment? = null,
    onPendingAttachmentConsumed: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsState()
    var tab by remember { mutableIntStateOf(0) }
    var showTicketPicker by remember { mutableStateOf(false) }
    var ticketAttachment by remember { mutableStateOf<ComposerAttachment?>(null) }
    val selected = state.channels.firstOrNull { it.id == state.selectedChannelId }
    Row(modifier.fillMaxSize()) {
        ChannelSidebar(
            channels = state.channels,
            selectedChannelId = state.selectedChannelId,
            canCreateChannel = viewModel.canCreateChannel(),
            onSelectChannel = { viewModel.selectChannel(it) },
            onCreateChannel = onCreateChannel,
        )
        Column(Modifier.weight(1f).padding(8.dp)) {
            state.error?.let { Text(it) }
            state.notice?.let { Text(it) }
            // "Waiting:" — agents @-mentioned that have not replied yet (v1.2 item 8).
            if (state.waitingAgentNames.isNotEmpty()) {
                Text("Waiting: ${state.waitingAgentNames.joinToString(", ")}")
            }
            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Chat") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Tasks") })
                Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Queue") })
                Tab(selected = tab == 3, onClick = { tab = 3 }, text = { Text("Knowledge") })
                Tab(selected = tab == 4, onClick = { tab = 4 }, text = { Text("Collab") })
                Tab(selected = tab == 5, onClick = { tab = 5 }, text = { Text("Polls") })
            }
            when (tab) {
                0 -> Column(Modifier.weight(1f)) {
                    ChatMessageList(
                        messages = state.messages,
                        onReply = { viewModel.startReply(it) },
                        onJumpToQuoted = { /* scroll-to is handled by the caller in the full app */ },
                        onAck = { viewModel.ackMessage(it) },
                        modifier = Modifier.weight(1f),
                    )
                    StickyComposer(
                        replyingTo = state.replyToId,
                        onCancelReply = { viewModel.cancelReply() },
                        onSend = { body, attachments ->
                            viewModel.sendMessage(body, members, selected?.coManagerAgentId, attachments)
                        },
                        onAttachFile = onAttachFile,
                        onAttachTicket = {
                            if (state.tickets.isEmpty()) onAttachTicket()
                            else showTicketPicker = true
                        },
                        // Smart Switch (v1.2 item 6): @-mention the agent
                        // with the most remaining quota into the composer.
                        onSmartSwitch = { viewModel.smartSwitch() },
                        insertMention = state.smartSwitchMention,
                        onInsertMentionConsumed = { viewModel.clearSmartSwitchMention() },
                        pendingAttachment = pendingAttachment ?: ticketAttachment,
                        onPendingAttachmentConsumed = {
                            onPendingAttachmentConsumed()
                            ticketAttachment = null
                        },
                    )
                }
                1 -> TaskBoardScreen(
                    tickets = state.tickets,
                    onMoveTicket = { ticket, to -> viewModel.moveTicket(ticket, to) },
                    onOpenAgent = onOpenAgentDetail,
                    onApproveTicket = { ticket, note -> viewModel.approveTicket(ticket, note) },
                    onRejectTicket = { ticket, note -> viewModel.rejectTicket(ticket, note) },
                    onQueueTicket = { ticket -> viewModel.queueTicket(ticket) },
                    // Approve/Reject buttons show for role/delegated approvers
                    // on someone else's ticket (4-eyes strict default; the
                    // ViewModel re-checks the full policy on click).
                    canApproveTicket = { ticket ->
                        (state.currentRole == Role.ADMIN || state.currentRole == Role.MODERATOR ||
                            state.currentRole == Role.REVIEWER ||
                            state.ticketApprovers.any { it.ticketId == ticket.id } ||
                            state.roomApprovers.any { it.roomId == ticket.roomId }) &&
                            ticket.assigneeId != state.currentUserId
                    },
                    canManageApprovers = state.currentRole == Role.ADMIN || state.currentRole == Role.MODERATOR,
                    agents = state.agents,
                    ticketApprovers = state.ticketApprovers,
                    roomApprovers = state.roomApprovers,
                    onLoadApprovers = { ticket -> viewModel.loadApprovers(ticket.id, ticket.roomId) },
                    onGrantApprover = { ticket, agentId -> viewModel.grantApprover(ticket.id, agentId) },
                    onRevokeApprover = { ticket, agentId -> viewModel.revokeApprover(ticket.id, agentId) },
                    onGrantRoomApprover = { roomId, agentId -> viewModel.grantRoomApprover(roomId, agentId) },
                    onRevokeRoomApprover = { roomId, agentId -> viewModel.revokeRoomApprover(roomId, agentId) },
                    currentRole = state.currentRole,
                    modifier = Modifier.weight(1f),
                )
                2 -> QueueScreen(
                    queueItems = state.queueItems,
                    modifier = Modifier.weight(1f),
                )
                3 -> {
                    val knowledgeViewModel: KnowledgeViewModel = hiltViewModel()
                    LaunchedEffect(selected?.id) {
                        knowledgeViewModel.load(selected?.id, state.currentUserId)
                    }
                    KnowledgeScreen(viewModel = knowledgeViewModel, modifier = Modifier.weight(1f))
                }
                4 -> {
                    // v1.2 item 5 (Group B): group-chat collaboration modes.
                    val collaborationViewModel: CollaborationViewModel = hiltViewModel()
                    LaunchedEffect(selected?.id) {
                        collaborationViewModel.load(selected?.id)
                    }
                    CollaborationScreen(viewModel = collaborationViewModel, modifier = Modifier.weight(1f))
                }
                5 -> {
                    // v1.2 item 11 (Group B): polls.
                    val pollViewModel: PollViewModel = hiltViewModel()
                    LaunchedEffect(selected?.id) {
                        pollViewModel.load(selected?.id, state.currentUserId)
                    }
                    PollScreen(
                        viewModel = pollViewModel,
                        canClose = state.currentRole == Role.ADMIN || state.currentRole == Role.MODERATOR,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }

    if (showTicketPicker) {
        AlertDialog(
            onDismissRequest = { showTicketPicker = false },
            title = { Text("Attach ticket") },
            text = {
                LazyColumn {
                    items(state.tickets, key = { it.id }) { ticket ->
                        Column(
                            Modifier.fillMaxWidth().padding(vertical = 6.dp)
                                .clickable {
                                    ticketAttachment = ComposerAttachment(
                                        kind = AttachmentKind.TICKET,
                                        ref = ticket.id,
                                        displayName = ticket.title,
                                    )
                                    showTicketPicker = false
                                },
                        ) {
                            Text(ticket.title)
                            Text("${ticket.state} • ${ticket.id.take(8)}…", style = androidx.compose.material3.MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { showTicketPicker = false }) { Text("Cancel") } },
        )
    }
}
