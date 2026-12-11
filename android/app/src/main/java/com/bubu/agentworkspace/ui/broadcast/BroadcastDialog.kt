package com.bubu.agentworkspace.ui.broadcast

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bubu.agentworkspace.domain.model.Agent
import com.bubu.agentworkspace.domain.model.BroadcastDeliveryReport
import com.bubu.agentworkspace.domain.model.BroadcastLimits
import com.bubu.agentworkspace.ui.wallpaper.LocalDialogAlpha

/**
 * Broadcast dialog + delivery report (doc 03 §1).
 * Enforces the 2000-char limit live in the UI; the UseCase / server
 * re-enforce it (never trust the UI alone). Admin/Moderator only —
 * callers must hide this action for other roles.
 */
@Composable
fun BroadcastDialog(
    agents: List<Agent>,
    onSend: (body: String, recipientIds: List<String>) -> Unit,
    onDismiss: () -> Unit,
    isIndonesian: Boolean = true,
) {
    var body by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf(setOf<String>()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = LocalDialogAlpha.current),
        title = { Text(if (isIndonesian) "Broadcast ke agen" else "Broadcast to agents") },
        text = {
            Column {
                Text(
                    if (isIndonesian) "Mengirim pesan yang sama ke tiap agen terpilih. Satu agen gagal tidak menghentikan yang lain."
                    else "Sends the same message to each selected agent. One agent failing does not stop the others.",
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = body,
                    onValueChange = { if (it.length <= BroadcastLimits.MAX_CHARS) body = it },
                    label = { Text(if (isIndonesian) "Pesan" else "Message") },
                    supportingText = { Text("${body.length} / ${BroadcastLimits.MAX_CHARS}") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    if (isIndonesian) "Penerima (maks ${BroadcastLimits.MAX_RECIPIENTS}): ${selected.size} terpilih"
                    else "Recipients (max ${BroadcastLimits.MAX_RECIPIENTS}): ${selected.size} selected",
                )
                LazyColumn(Modifier.height(180.dp)) {
                    items(agents) { agent ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = agent.id in selected,
                                onCheckedChange = { checked ->
                                    selected = if (checked) {
                                        if (selected.size >= BroadcastLimits.MAX_RECIPIENTS) selected
                                        else selected + agent.id
                                    } else selected - agent.id
                                },
                            )
                            Text("${agent.name} (${agent.provider})")
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = body.isNotBlank() && selected.isNotEmpty(),
                onClick = { onSend(body.trim(), selected.toList()) },
            ) { Text(if (isIndonesian) "Kirim broadcast" else "Send broadcast") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (isIndonesian) "Batal" else "Cancel") } },
    )
}

@Composable
fun BroadcastDeliveryReportDialog(
    report: BroadcastDeliveryReport,
    agentNames: Map<String, String>,
    onDismiss: () -> Unit,
    isIndonesian: Boolean = true,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = LocalDialogAlpha.current),
        title = {
            Text(
                if (isIndonesian) "Broadcast terkirim: ${report.sentCount}/${report.total} terkirim"
                else "Broadcast delivered: ${report.sentCount}/${report.total} sent",
            )
        },
        text = {
            LazyColumn {
                items(report.results) { r ->
                    val name = agentNames[r.agentId] ?: r.agentId
                    Text("$name — ${r.status}" + (r.error?.let { " ($it)" } ?: ""))
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(if (isIndonesian) "Tutup" else "Close") } },
    )
}
