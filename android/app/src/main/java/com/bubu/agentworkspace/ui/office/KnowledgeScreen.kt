package com.bubu.agentworkspace.ui.office

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bubu.agentworkspace.data.local.entity.KnowledgeEntryEntity

/**
 * Shared Knowledge / Brand Rules UI (v1.2 item 3; docs/04 §4).
 *
 * List entries (room + global), create, AI-guarded append, human
 * rewrite with confirmation + Undo (previousBodyMd), delete.
 * Injection order (room knowledge -> notebook -> role -> message) is
 * enforced when prompts are built (PromptBuilder), not here.
 */
@Composable
fun KnowledgeScreen(
    viewModel: KnowledgeViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsState()
    var showCreate by remember { mutableStateOf(false) }
    var appendTarget by remember { mutableStateOf<KnowledgeEntryEntity?>(null) }
    var rewriteTarget by remember { mutableStateOf<KnowledgeEntryEntity?>(null) }

    Column(modifier.padding(8.dp)) {
        Text("Shared Knowledge", style = MaterialTheme.typography.titleMedium)
        Text(
            "Room rules + Global Notebook. Injected into adapter prompts in order: " +
                "room knowledge → notebook → role → message. Audit logs entry IDs only, never the text.",
            style = MaterialTheme.typography.bodySmall,
        )
        state.error?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        state.notice?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        Row(Modifier.padding(top = 8.dp)) {
            Button(onClick = { showCreate = true }) { Text("New entry") }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            items(state.entries, key = { it.id }) { entry ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp)) {
                        Text(entry.title, style = MaterialTheme.typography.titleSmall)
                        Text(
                            (if (entry.isGlobal) "Global" else "Room") +
                                " • AI read: ${if (entry.allowAiRead) "yes" else "no"}" +
                                " • AI append: ${if (entry.allowAiAppend) "yes" else "no"}",
                            style = MaterialTheme.typography.labelSmall,
                        )
                        Text(entry.bodyMd.take(300), style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            OutlinedButton(onClick = { appendTarget = entry }) { Text("Append") }
                            OutlinedButton(onClick = { rewriteTarget = entry }) { Text("Rewrite") }
                            if (entry.previousBodyMd != null) {
                                OutlinedButton(onClick = { viewModel.undoRewrite(entry) }) { Text("Undo") }
                            }
                            OutlinedButton(onClick = { viewModel.delete(entry) }) { Text("Delete") }
                        }
                    }
                }
            }
            if (state.entries.isEmpty()) {
                item { Text("No knowledge entries yet.", style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }

    if (showCreate) {
        CreateKnowledgeDialog(
            onDismiss = { showCreate = false },
            onCreate = { title, body, isGlobal, allowAppend ->
                viewModel.create(title, body, isGlobal, allowAppend)
                showCreate = false
            },
        )
    }
    appendTarget?.let { entry ->
        TextInputDialog(
            title = "Append to ${entry.title}",
            label = "Text to append",
            confirmLabel = "Append",
            onDismiss = { appendTarget = null },
            onConfirm = { text ->
                viewModel.append(entry, text)
                appendTarget = null
            },
        )
    }
    rewriteTarget?.let { entry ->
        TextInputDialog(
            title = "Rewrite ${entry.title}",
            label = "New body (Markdown). The old body is kept for Undo.",
            initial = entry.bodyMd,
            confirmLabel = "Rewrite (confirmed)",
            onDismiss = { rewriteTarget = null },
            onConfirm = { text ->
                viewModel.rewrite(entry, text, confirmed = true)
                rewriteTarget = null
            },
        )
    }
}

@Composable
private fun CreateKnowledgeDialog(
    onDismiss: () -> Unit,
    onCreate: (String, String, Boolean, Boolean) -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var isGlobal by remember { mutableStateOf(false) }
    var allowAppend by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New knowledge entry") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text("Body (Markdown)") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = isGlobal, onCheckedChange = { isGlobal = it })
                    Text("Global entry (all rooms)")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = allowAppend, onCheckedChange = { allowAppend = it })
                    Text("Allow AI append")
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (title.isNotBlank() && body.isNotBlank()) onCreate(title, body, isGlobal, allowAppend) },
                enabled = title.isNotBlank() && body.isNotBlank(),
            ) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun TextInputDialog(
    title: String,
    label: String,
    initial: String = "",
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it }, label = { Text(label) },
                modifier = Modifier.fillMaxWidth(), minLines = 3,
            )
        },
        confirmButton = {
            TextButton(onClick = { if (text.isNotBlank()) onConfirm(text) }, enabled = text.isNotBlank()) {
                Text(confirmLabel)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
