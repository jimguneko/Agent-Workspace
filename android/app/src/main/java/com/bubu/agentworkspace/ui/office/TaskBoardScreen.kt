package com.bubu.agentworkspace.ui.office

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bubu.agentworkspace.data.local.entity.TicketEntity
import com.bubu.agentworkspace.domain.model.TicketState

/**
 * Task Board (docs/04 §1.6): Kanban columns = ticket states.
 * In MVP the move is a button (next legal state); a drag gesture in the
 * full app calls the same [onMoveTicket], which goes through
 * TicketState.canTransition in the ViewModel — there is no UI path
 * that bypasses the state-machine guard.
 */
@Composable
fun TaskBoardScreen(
    tickets: List<TicketEntity>,
    onMoveTicket: (TicketEntity, TicketState) -> Unit,
    onOpenAgent: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(TicketState.entries, key = { it.name }) { state ->
            val columnTickets = tickets.filter { it.state == state.name }
            Column(Modifier.fillMaxWidth(0.85f)) {
                Text(
                    "${state.name} (${columnTickets.size})",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(columnTickets, key = { it.id }) { ticket ->
                        TaskCard(ticket, onMoveTicket, onOpenAgent)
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
) {
    val from = runCatching { TicketState.valueOf(ticket.state) }.getOrNull() ?: return
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(10.dp)) {
            Text(ticket.title, style = MaterialTheme.typography.titleSmall)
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
        }
    }
}
