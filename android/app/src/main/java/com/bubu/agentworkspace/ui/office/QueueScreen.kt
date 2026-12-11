package com.bubu.agentworkspace.ui.office

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bubu.agentworkspace.data.local.entity.JobQueueEntity
import java.text.DateFormat
import java.util.Date

/**
 * Queue-status view (v1.2 item 2): every JobQueue item with attempts,
 * next retry time and last error. Queued is a flag on the ticket, never
 * a state — this screen shows the worker side of that flag.
 */
@Composable
fun QueueScreen(
    queueItems: List<JobQueueEntity>,
    modifier: Modifier = Modifier,
) {
    Column(modifier.padding(8.dp)) {
        Text("Queue", style = MaterialTheme.typography.titleMedium)
        Text(
            "FIFO worker: oldest due job first, max 3 attempts, back-off 1m / 5m / 15m. " +
                "After the last failure the ticket goes to BLOCKED.",
            style = MaterialTheme.typography.bodySmall,
        )
        if (queueItems.isEmpty()) {
            Text("No queued jobs.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 12.dp))
            return
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            items(queueItems, key = { it.id }) { job ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp)) {
                        Text("Ticket ${job.ticketId.take(8)}…", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Status: ${job.status} • Attempts: ${job.attempts}/${job.maxAttempts}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        job.nextRetryAtMillis?.let {
                            Text(
                                "Next retry: ${DateFormat.getDateTimeInstance().format(Date(it))}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        job.lastError?.let {
                            Text("Last error: $it", style = MaterialTheme.typography.bodySmall)
                        }
                        Text(
                            "Created: ${DateFormat.getDateTimeInstance().format(Date(job.createdAtMillis))}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
}
