package com.bubu.agentworkspace.ui.office

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bubu.agentworkspace.data.local.entity.RoomApproverEntity
import com.bubu.agentworkspace.data.local.entity.TicketApproverEntity
import com.bubu.agentworkspace.data.local.entity.TicketEntity
import com.bubu.agentworkspace.domain.model.Agent
import com.bubu.agentworkspace.domain.model.Role
import com.bubu.agentworkspace.domain.model.TicketState
import com.bubu.agentworkspace.domain.model.workflowLabel

/**
 * Task Board (docs/04 §1.6): Kanban columns = ticket states.
 * In MVP the move is a button (next legal state); a drag gesture in the
 * full app calls the same [onMoveTicket], which goes through
 * TicketState.canTransition in the ViewModel — there is no UI path
 * that bypasses the state-machine guard.
 *
 * v1.2 (docs/13): each column header shows the KontenHub workflow
 * label (Draft / Pending Approval / Queued / Posted / Stamped) mapped
 * onto the ticket machine — Queued is a flag, never a state.
 * REVIEW tickets get Approve / Reject buttons (gated by role /
 * delegation + 4-eyes in the ViewModel, with a note field, decision
 * audited) and an Approvers button (Admin/Moderator grant/revoke).
 */
@Composable
fun TaskBoardScreen(
    tickets: List<TicketEntity>,
    onMoveTicket: (TicketEntity, TicketState) -> Unit,
    onOpenAgent: (String) -> Unit,
    onApproveTicket: (TicketEntity, String) -> Unit = { _, _ -> },
    onRejectTicket: (TicketEntity, String) -> Unit = { _, _ -> },
    onQueueTicket: (TicketEntity) -> Unit = {},
    canApproveTicket: (TicketEntity) -> Boolean = { false },
    canManageApprovers: Boolean = false,
    agents: List<Agent> = emptyList(),
    ticketApprovers: List<TicketApproverEntity> = emptyList(),
    roomApprovers: List<RoomApproverEntity> = emptyList(),
    onLoadApprovers: (TicketEntity) -> Unit = {},
    onGrantApprover: (TicketEntity, String) -> Unit = { _, _ -> },
    onRevokeApprover: (TicketEntity, String) -> Unit = { _, _ -> },
    onGrantRoomApprover: (String, String) -> Unit = { _, _ -> },
    onRevokeRoomApprover: (String, String) -> Unit = { _, _ -> },
    currentRole: Role = Role.MEMBER,
    modifier: Modifier = Modifier,
) {
    LazyRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(TicketState.entries, key = { it.name }) { state ->
            val columnTickets = tickets.filter { it.state == state.name }
            Column(Modifier.fillMaxWidth(0.85f)) {
                Text(
                    "${state.workflowLabel()} (${columnTickets.size})",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(bottom = 2.dp),
                )
                Text(
                    state.name,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(columnTickets, key = { it.id }) { ticket ->
                        TaskCard(
                            ticket = ticket,
                            onMoveTicket = onMoveTicket,
                            onOpenAgent = onOpenAgent,
                            onApproveTicket = onApproveTicket,
                            onRejectTicket = onRejectTicket,
                            onQueueTicket = onQueueTicket,
                            canApprove = canApproveTicket(ticket),
                            canManageApprovers = canManageApprovers,
                            agents = agents,
                            ticketApprovers = ticketApprovers,
                            roomApprovers = roomApprovers,
                            onLoadApprovers = onLoadApprovers,
                            onGrantApprover = onGrantApprover,
                            onRevokeApprover = onRevokeApprover,
                            onGrantRoomApprover = onGrantRoomApprover,
                            onRevokeRoomApprover = onRevokeRoomApprover,
                            currentRole = currentRole,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun TaskCard(
    ticket: TicketEntity,
    onMoveTicket: (TicketEntity, TicketState) -> Unit,
    onOpenAgent: (String) -> Unit,
    onApproveTicket: (TicketEntity, String) -> Unit = { _, _ -> },
    onRejectTicket: (TicketEntity, String) -> Unit = { _, _ -> },
    onQueueTicket: (TicketEntity) -> Unit = {},
    canApprove: Boolean = false,
    canManageApprovers: Boolean = false,
    agents: List<Agent> = emptyList(),
    ticketApprovers: List<TicketApproverEntity> = emptyList(),
    roomApprovers: List<RoomApproverEntity> = emptyList(),
    onLoadApprovers: (TicketEntity) -> Unit = {},
    onGrantApprover: (TicketEntity, String) -> Unit = { _, _ -> },
    onRevokeApprover: (TicketEntity, String) -> Unit = { _, _ -> },
    onGrantRoomApprover: (String, String) -> Unit = { _, _ -> },
    onRevokeRoomApprover: (String, String) -> Unit = { _, _ -> },
    currentRole: Role = Role.MEMBER,
) {
    val from = runCatching { TicketState.valueOf(ticket.state) }.getOrNull() ?: return
    var note by remember { mutableStateOf("") }
    var showApprovers by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(10.dp)) {
            Text(ticket.title, style = MaterialTheme.typography.titleSmall)
            Text(from.workflowLabel(ticket.isQueued), style = MaterialTheme.typography.labelSmall)
            if (ticket.description.isNotBlank()) {
                Text(ticket.description.take(140), style = MaterialTheme.typography.bodySmall)
            }
            if (ticket.isQueued) Text("Queued", style = MaterialTheme.typography.labelSmall)
            ticket.assigneeId?.let { assignee ->
                Row {
                    Text("Assignee: $assignee", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    Button(onClick = { onOpenAgent(assignee) }) { Text("Agent") }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TicketState.ALLOWED[from].orEmpty().forEach { next ->
                    Button(onClick = { onMoveTicket(ticket, next) }) { Text("→ ${next.name}") }
                }
            }
            // Queue (v1.2 item 2): REVIEW / IN_PROGRESS only, approval-gated in the ViewModel.
            if ((from == TicketState.REVIEW || from == TicketState.IN_PROGRESS) && !ticket.isQueued) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedButton(onClick = { onQueueTicket(ticket) }) { Text("Queue") }
                }
            }
            // Approve / Reject (v1.2 item 6): REVIEW only, gated + audited in the ViewModel.
            if (from == TicketState.REVIEW && canApprove) {
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Decision note (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Button(onClick = { onApproveTicket(ticket, note) }) { Text("Approve") }
                    OutlinedButton(onClick = { onRejectTicket(ticket, note) }) { Text("Reject") }
                }
            }
            // Approver delegation (v1.2 item 2): Admin/Moderator only.
            if (canManageApprovers) {
                OutlinedButton(onClick = { onLoadApprovers(ticket); showApprovers = true }) {
                    Text("Approvers")
                }
            }
        }
    }

    if (showApprovers) {
        ApproversDialog(
            ticket = ticket,
            agents = agents,
            ticketApprovers = ticketApprovers,
            roomApprovers = roomApprovers,
            onGrantApprover = { agentId -> onGrantApprover(ticket, agentId) },
            onRevokeApprover = { agentId -> onRevokeApprover(ticket, agentId) },
            onGrantRoomApprover = { agentId -> onGrantRoomApprover(ticket.roomId, agentId) },
            onRevokeRoomApprover = { agentId -> onRevokeRoomApprover(ticket.roomId, agentId) },
            onDismiss = { showApprovers = false },
        )
    }
}

@Composable
private fun ApproversDialog(
    ticket: TicketEntity,
    agents: List<Agent>,
    ticketApprovers: List<TicketApproverEntity>,
    roomApprovers: List<RoomApproverEntity>,
    onGrantApprover: (String) -> Unit,
    onRevokeApprover: (String) -> Unit,
    onGrantRoomApprover: (String) -> Unit,
    onRevokeRoomApprover: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val ticketApproverIds = ticketApprovers.map { it.approverId }.toSet()
    val roomApproverIds = roomApprovers.map { it.userOrAgentId }.toSet()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Approvers — ${ticket.title}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Ticket approvers", style = MaterialTheme.typography.titleSmall)
                if (agents.isEmpty()) {
                    Text("No agents yet.", style = MaterialTheme.typography.bodySmall)
                }
                agents.forEach { agent ->
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(agent.name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        if (ticketApproverIds.contains(agent.id)) {
                            OutlinedButton(onClick = { onRevokeApprover(agent.id) }) { Text("Revoke") }
                        } else {
                            Button(onClick = { onGrantApprover(agent.id) }) { Text("Grant") }
                        }
                    }
                }
                Text("Room approvers (this channel)", style = MaterialTheme.typography.titleSmall)
                agents.forEach { agent ->
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Text(agent.name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                        if (roomApproverIds.contains(agent.id)) {
                            OutlinedButton(onClick = { onRevokeRoomApprover(agent.id) }) { Text("Revoke") }
                        } else {
                            Button(onClick = { onGrantRoomApprover(agent.id) }) { Text("Grant") }
                        }
                    }
                }
                Text(
                    "Grants are audited. Revoking does not invalidate approvals already given.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
